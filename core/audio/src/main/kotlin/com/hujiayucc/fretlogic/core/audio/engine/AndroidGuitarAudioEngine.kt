package com.hujiayucc.fretlogic.core.audio.engine

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import com.hujiayucc.fretlogic.core.audio.hifi.HiFiOutput
import com.hujiayucc.fretlogic.core.audio.model.AudioBitDepth
import com.hujiayucc.fretlogic.core.audio.model.AudioProblem
import com.hujiayucc.fretlogic.core.audio.model.DsdMode
import android.os.Build
import android.os.Process
import com.hujiayucc.fretlogic.core.audio.model.AudioQualityMode
import com.hujiayucc.fretlogic.core.audio.model.ResolvedAudioConfig
import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset
import com.hujiayucc.fretlogic.core.audio.model.StrumMode
import com.hujiayucc.fretlogic.core.audio.playback.RhythmSequencer
import com.hujiayucc.fretlogic.core.audio.playback.ScorePcmRenderer
import com.hujiayucc.fretlogic.core.audio.playback.triggerPluck
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.model.BeatActionType
import com.hujiayucc.fretlogic.core.theory.model.ChordVoicing
import com.hujiayucc.fretlogic.core.theory.model.InstrumentId
import com.hujiayucc.fretlogic.core.theory.model.PlaybackTick
import com.hujiayucc.fretlogic.core.theory.model.RhythmPattern
import com.hujiayucc.fretlogic.core.theory.model.RhythmStep
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToLong
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

class AndroidGuitarAudioEngine(
    context: Context
) : GuitarAudioEngine {

    companion object {
        private const val FRAMES_PER_BUFFER = 1024
        private const val UNDERRUN_DOWNGRADE_THRESHOLD = 4
    }

    private val appContext = context.applicationContext
    val hiFi = HiFiOutput(appContext, ::stop)
    private val focus = AndroidAudioFocus(appContext) {
        if (hiFi.exclusive) hiFi.disconnect(AudioProblem.DISCONNECTED) else stop()
    }
    @Volatile var bitDepth = AudioBitDepth.AUTO
        set(value) {
            if (field != value) {
                stop()
                field = value
            }
        }
    @Volatile var backgroundEligible = false
        private set
    @Volatile var currentFile: Uri? = null
        private set
    val filePlayback get() = currentFile != null

    private val gate = PlaybackGate()
    val transport = gate.transport
    @Volatile private var jumpInProgression: ((Int) -> Unit)? = null

    fun setPaused(id: Long, paused: Boolean) = gate.setPaused(id, paused)

    fun nextPracticeTempo(id: Long, bpm: Int): Boolean = synchronized(trackLock) {
        transport.value?.takeIf { it.id == id && it.source == PlaybackSource.PRACTICE } != null &&
            activeScoreRenderer?.nextPracticeTempo(bpm) == true
    }

    @Synchronized
    fun skipToBar(id: Long, index: Int): Boolean {
        val current = transport.value ?: return false
        if (current.id != id || !current.canSkip || index !in 0 until current.barCount) return false
        if (current.source == PlaybackSource.SCORE) return seekToScoreBar(index)
        val jump = jumpInProgression ?: return false
        jump(index)
        return true
    }

    @Synchronized fun playFile(uri: Uri, mode: DsdMode) {
        if (released.get()) return
        stop()
        if (workerThread?.isAlive == true || !focus.request()) return
        running.set(true)
        currentFile = uri
        gate.start(PlaybackSource.FILE, 0, 0, !hiFi.exclusive)
        backgroundEligible = true
        _playbackPosition.value = null
        _isPlaying.value = true
        workerThread = Thread({
            try {
                requireNotNull(appContext.contentResolver.openInputStream(uri)).use {
                    if (running.get()) hiFi.playFile(it, mode, gate)
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (_: Exception) {
                if (running.get()) hiFi.fail(AudioProblem.FILE)
            } finally {
                gate.finish()
                currentFile = null
                running.set(false)
                _isPlaying.value = false
                focus.abandon()
            }
        }, "LosslessAudio").apply { start() }
    }
    private val isLowRamOrLegacy: Boolean = run {
        val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        (am?.isLowRamDevice == true) || (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P)
    }

    private val _playbackTicks = MutableSharedFlow<PlaybackTick>(
        replay = 0,
        extraBufferCapacity = 32,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    override val playbackTicks: SharedFlow<PlaybackTick> = _playbackTicks.asSharedFlow()

    private val _isPlaying = MutableStateFlow(false)
    override val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    @Volatile
    override var soundBank: SoundBankPreset = SoundBankPreset.ACOUSTIC_STEEL
        set(value) {
            field = value
            synth.soundBank = value
            synth.brightness = value.brightness
        }

    @Volatile
    override var qualityMode: AudioQualityMode = AudioQualityMode.AUTO
        set(value) {
            if (field != value) {
                stop()
                field = value
                autoDowngradedToLowPower = false
                reconfigureRequested.set(true)
            }
        }

    override var metronomeEnabled: Boolean = false
    override var countInEnabled: Boolean = false

    @Volatile
    private var autoDowngradedToLowPower = false

    private val reconfigureRequested = AtomicBoolean(false)
    /** AudioOutput-reported starvation events from the most recent score playback. */
    @Volatile var lastScoreUnderruns = 0
        private set
    private val running = AtomicBoolean(false)
    private val released = AtomicBoolean(false)

    @Volatile
    private var activeConfig: ResolvedAudioConfig = resolveConfig()
    private val synth = KarplusStrongSynth(activeConfig.sampleRateHz, activeConfig.maxVoices)

    @Volatile
    private var activeTimeline: RhythmSequencer.PlaybackTimeline? = null

    private data class QueuedStrum(val voicing: ChordVoicing, val plucks: List<RhythmSequencer.StringPluckPlan>)
    private val queuedStrum = AtomicReference<QueuedStrum?>(null)
    private var strokeNumber = 0
    private val _playbackPosition = MutableStateFlow<PlaybackTick?>(null)
    val playbackPosition = _playbackPosition.asStateFlow()
    private val emitTick: (PlaybackTick) -> Unit = {
        _playbackPosition.value = it
        _playbackTicks.tryEmit(it)
    }

    private val timelineLock = Any()
    private val trackLock = Any()
    private class ScoreStart(val barIndex: Int, val barCount: Int, val tickInBar: Int = 0)
    @Volatile private var scoreStart: ScoreStart? = null
    private var activeScoreTrack: AudioOutput? = null
    private var activeScoreRenderer: ScorePcmRenderer? = null
    @Volatile private var scoreOutputVolume: Float = 1.0f
    private var latestScorePlayedFrames: Long = 0L
    private var workerThread: Thread? = null
    @Synchronized
    override fun playNote(midi: Int, velocity: Float) {
        if (released.get() || !focus.request() || !ensureAudioThreadStarted()) return
        synth.triggerNote(midi = midi, velocity = velocity, stringIndex = -1)
    }

    @Synchronized
    override fun playVoicing(voicing: ChordVoicing, strumMode: StrumMode, bpm: Int) {
        if (released.get() || !focus.request() || !ensureAudioThreadStarted()) return
        val plucks = RhythmSequencer.planVoicingStrum(voicing, strumMode, humanizeSeed = ++strokeNumber, bpm = bpm)
        queuedStrum.set(QueuedStrum(voicing, plucks))
    }

    @Synchronized
    override fun startProgression(
        voicings: List<ChordVoicing>,
        pattern: RhythmPattern,
        bpm: Int,
        loop: Boolean
    ) {
        startProgressionAt(voicings, pattern, bpm, loop, 0, countInEnabled)
    }

    private fun startProgressionAt(voicings: List<ChordVoicing>, pattern: RhythmPattern, bpm: Int,
        loop: Boolean, startBarIndex: Int, countIn: Boolean, startTickInBar: Int = 0) {
        if (released.get() || voicings.isEmpty() || !focus.request() || !ensureAudioThreadStarted()) return
        synth.fadeOutAllActive()

        synchronized(timelineLock) {
            backgroundEligible = true
            gate.start(PlaybackSource.PROGRESSION, voicings.size, pattern.stepsPerBar, !hiFi.exclusive)
            jumpInProgression = { index -> startProgressionAt(voicings, pattern, bpm, loop, index, false) }
            activeTimeline = RhythmSequencer.ProgressionTimeline(
                voicings = voicings,
                pattern = pattern,
                bpm = bpm,
                loop = loop,
                sampleRate = activeConfig.sampleRateHz,
                countInEnabled = countIn,
                metronomeEnabled = metronomeEnabled,
                startBarIndex = startBarIndex,
                startTickInBar = startTickInBar
            )
            _playbackPosition.value = PlaybackTick(startBarIndex, startTickInBar, emptySet())
            _isPlaying.value = true
        }
    }

    @Synchronized
    override fun startTablature(
        score: TablatureScore,
        tuning: Tuning,
        capo: Int,
        bpm: Int,
        loop: Boolean,
        startBarIndex: Int,
        countIn: Boolean,
        startTickInBar: Int
    ) {
        if (startBarIndex !in 0 until score.measureCount || startTickInBar !in 0 until score.measureTicks ||
            score.events.isEmpty() || tuning.stringCount != 6
        ) return
        startScore(ScoreStart(startBarIndex, score.measureCount, startTickInBar), allowBackground = true, steps = score.measureTicks) { bank, rate ->
            ScorePcmRenderer.tablature(
                score, tuning, capo, bpm, bank, bank.brightness, loop, countIn, metronomeEnabled,
                startBarIndex, rate, startTickInBar
            )
        }
    }

    /** Previews use the score buses without changing the live default, click or count-in settings. */
    @Synchronized
    fun auditionTablature(score: TablatureScore, tuning: Tuning, capo: Int) {
        if (tuning.stringCount != 6) return
        startScore(ScoreStart(0, score.measureCount)) { bank, rate ->
            ScorePcmRenderer.tablature(score, tuning, capo, score.bpm, bank, bank.brightness,
                loop = false, countIn = false, metronome = false, sampleRate = rate)
        }
    }

    @Synchronized
    fun auditionVoicing(voicing: ChordVoicing, bpm: Int, instruments: List<InstrumentId>) {
        val pattern = RhythmPattern("audition", beatsPerBar = 2, stepsPerBar = 1,
            steps = listOf(RhythmStep(0, BeatActionType.STRUM_DOWN)))
        startScore(ScoreStart(0, 1)) { bank, rate ->
            ScorePcmRenderer.chords(listOf(voicing), pattern, bpm, bank, bank.brightness,
                loop = false, countIn = false, metronome = false, sampleRate = rate, instruments = listOf(instruments))
        }
    }

    /** Starts tablature playback aligned to an arbitrary musical timestamp and playback speed for dual-track sync. */
    @Synchronized
    fun startTablatureAtTime(
        score: TablatureScore,
        tuning: Tuning,
        capo: Int,
        startAtSec: Double,
        playbackSpeed: Float,
        loop: Boolean = false
    ) {
        if (hiFi.exclusive || score.events.isEmpty() || tuning.stringCount != 6) return
        val secPerTick = 60.0 / (score.bpm.coerceIn(40, 240) * score.ticksPerBeat)
        val totalTicks = score.measureCount * score.measureTicks
        val targetTick = (startAtSec / secPerTick).toInt().coerceIn(0, (totalTicks - 1).coerceAtLeast(0))
        val barIdx = (targetTick / score.measureTicks).coerceIn(0, score.measureCount - 1)
        val tickInBar = (targetTick % score.measureTicks).coerceIn(0, score.measureTicks - 1)
        startScore(
            initial = ScoreStart(barIdx, score.measureCount, tickInBar),
            acquireFocus = false
        ) { bank, rate ->
            ScorePcmRenderer.tablature(
                score = score,
                tuning = tuning,
                capo = capo,
                bpm = score.bpm,
                bank = bank,
                brightness = bank.brightness,
                loop = loop,
                countIn = false,
                metronome = false,
                startBarIndex = barIdx,
                sampleRate = rate,
                startTickInBar = tickInBar,
                playbackSpeed = playbackSpeed,
                startAtSec = startAtSec
            )
        }
    }

    fun setScoreVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        scoreOutputVolume = clamped
        synchronized(trackLock) {
            val track = activeScoreTrack
            if (track != null) {
                try { track.setVolume(clamped) } catch (_: Exception) {}
            }
        }
    }

    fun currentScoreTimeSec(): Double? {
        if (!running.get()) return null
        val clock = synchronized(trackLock) {
            val track = activeScoreTrack ?: return null
            val renderer = activeScoreRenderer ?: return null
            val head = runCatching { track.playbackHeadPosition }.getOrNull()?.toLong() ?: return null
            val head32 = head and 0xffffffffL
            val base = latestScorePlayedFrames
            val played = if (head32 > 0L && head32 >= (base and 0xffffffffL)) {
                (base and -0x100000000L) or head32
            } else {
                base
            }
            renderer to played
        }
        return clock.first.scoreTimeSecAtPlayedFrames(clock.second)
    }

    @Synchronized
    fun startPractice(config: com.hujiayucc.fretlogic.core.audio.playback.PracticeConfig,
        score: TablatureScore?, tuning: Tuning, capo: Int, voicings: List<ChordVoicing>,
        pattern: RhythmPattern, instruments: List<List<InstrumentId>>) {
        val count = score?.measureCount ?: voicings.size
        if (config.last >= count || (score != null && tuning.stringCount != 6)) return
        startScore(ScoreStart(config.first, count, 0), practice = true, steps = score?.measureTicks ?: pattern.stepsPerBar) { bank, rate ->
            val renderer = if (score != null) ScorePcmRenderer.tablature(score, tuning, capo,
                config.initialBpm, bank, bank.brightness, true, config.countIn, metronomeEnabled,
                config.first, rate)
            else ScorePcmRenderer.chords(voicings, pattern, config.initialBpm, bank, bank.brightness,
                true, config.countIn, metronomeEnabled, config.first, rate, instruments = instruments)
            renderer.practice(config)
        }
    }

    @Synchronized
    fun startScoreProgression(voicings: List<ChordVoicing>, pattern: RhythmPattern, bpm: Int, loop: Boolean,
        startBarIndex: Int = 0, countIn: Boolean = countInEnabled, startTickInBar: Int = 0,
        instruments: List<List<InstrumentId>> = emptyList()) {
        if (startBarIndex !in voicings.indices) return
        if (startTickInBar !in 0 until pattern.stepsPerBar) return
        require(instruments.isEmpty() || instruments.size == voicings.size)
        startScore(ScoreStart(startBarIndex, voicings.size, startTickInBar), allowBackground = true, steps = pattern.stepsPerBar) { bank, rate ->
            ScorePcmRenderer.chords(
                voicings, pattern, bpm, bank, bank.brightness, loop, countIn, metronomeEnabled,
                startBarIndex, rate, startTickInBar, instruments
            )
        }
    }

    /** The score worker consumes the latest jump, including during count-in or reverb tail. */
    fun seekToScoreBar(index: Int): Boolean = synchronized(timelineLock) {
        val current = scoreStart ?: return false
        if (!running.get() || index !in 0 until current.barCount) return false
        val target = ScoreStart(index, current.barCount)
        scoreStart = target
        _playbackPosition.value = PlaybackTick(index, 0, emptySet())
        true
    }

    private fun startScore(
        initial: ScoreStart,
        acquireFocus: Boolean = true,
        allowBackground: Boolean = false,
        practice: Boolean = false,
        steps: Int = 0,
        renderer: (SoundBankPreset, Int) -> ScorePcmRenderer
    ) {
        if (released.get()) return
        stop()
        if (workerThread?.isAlive == true || (acquireFocus && !focus.request())) return
        lastScoreUnderruns = 0
        backgroundEligible = allowBackground
        if (allowBackground || practice) {
            gate.start(if (practice) PlaybackSource.PRACTICE else PlaybackSource.SCORE,
                initial.barCount, steps, !hiFi.exclusive)
        }
        scoreStart = initial
        _playbackPosition.value = PlaybackTick(initial.barIndex, initial.tickInBar, emptySet())
        running.set(true)
        _isPlaying.value = true
        val worker = Thread({
            var track: AudioOutput? = null
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
                val depth = if (acquireFocus) bitDepth else AudioBitDepth.AUTO
                val requestedRate = if (!acquireFocus) ScorePcmRenderer.SAMPLE_RATE else
                    qualityMode.config?.sampleRateHz ?: hiFi.resolveRate(ScorePcmRenderer.SAMPLE_RATE, depth)
                var output = hiFi.open(requestedRate, true, depth) ?: return@Thread
                try { output.setVolume(scoreOutputVolume) } catch (_: Exception) {}
                track = output
                var score = renderer(soundBank, output.sampleRate)
                if (!registerActiveTrack(output, score)) {
                    return@Thread
                }
                val pcm = DoubleArray(framesPerBlock(output.sampleRate) * 2)
                var position = initial
                while (running.get()) {
                    if (position !== initial) score.seekToBar(position.barIndex)
                    streamScore(output, score, pcm, position)
                    position = synchronized(timelineLock) {
                        val next = scoreStart
                        if (next == null || next === position) {
                            scoreStart = null
                            return@Thread
                        }
                        next
                    }
                    releaseTrackedOutput(output)
                    track = null
                    if (!running.get()) return@Thread
                    output = hiFi.open(requestedRate, true, depth) ?: return@Thread
                    try { output.setVolume(scoreOutputVolume) } catch (_: Exception) {}
                    track = output
                    if (score.sampleRate != output.sampleRate) {
                        score = renderer(soundBank, output.sampleRate)
                    }
                    if (!registerActiveTrack(output, score)) {
                        return@Thread
                    }
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (_: Exception) {
                if (running.get()) hiFi.fail(AudioProblem.STREAM)
            } finally {
                lastScoreUnderruns = track?.underrunCount ?: 0
                hiFi.reportUnderruns(lastScoreUnderruns)
                releaseTrackedOutput(track)
                running.set(false)
                scoreStart = null
                gate.finish()
                _isPlaying.value = false
            }
        }, "FretLogicScoreAudio")
        workerThread = worker
        worker.start()
    }

    private fun streamScore(output: AudioOutput, score: ScorePcmRenderer, pcm: DoubleArray, position: ScoreStart) {
        fun current() = running.get() && scoreStart === position
        streamScore(output, score, pcm, ::current, { soundBank }, { played ->
            synchronized(trackLock) {
                if (activeScoreTrack === output && activeScoreRenderer === score) latestScorePlayedFrames = played
            }
        }, { tick -> synchronized(timelineLock) { if (current()) emitTick(tick) } }, gate)
    }

    @Synchronized
    override fun stop() {
        running.set(false)
        gate.finish()
        jumpInProgression = null
        stopActiveTrack()
        synchronized(timelineLock) {
            activeTimeline = null
            scoreStart = null
            _isPlaying.value = false
        }
        queuedStrum.set(null)
        workerThread?.interrupt()
        workerThread?.join(250)
        focus.abandon()
    }

    /**
     * Call from host Activity onStop: stops audio only on real backgrounding,
     * keeping audio uninterrupted during locale/configuration recreation.
     */
    fun onHostStop(isChangingConfigurations: Boolean) {
        if (!isChangingConfigurations) {
            stop()
        }
    }

    override fun release() {
        if (released.compareAndSet(false, true)) {
            hiFi.disconnect()
        }
    }

    private fun resolveConfig(): ResolvedAudioConfig = qualityMode.config ?: if (hiFi.exclusive) {
        ResolvedAudioConfig(hiFi.resolveRate(48000, bitDepth), 12, false)
    } else if (isLowRamOrLegacy || autoDowngradedToLowPower) {
        ResolvedAudioConfig.LOW_POWER_22K_6V
    } else {
        ResolvedAudioConfig.HIGH_44K_12V
    }

    private fun ensureAudioThreadStarted(): Boolean {
        if (scoreStart != null || filePlayback || transport.value?.paused == true) {
            stop()
            if (!focus.request()) return false
        }
        if (running.get()) return true
        if (workerThread?.isAlive == true) return false
        reconfigureRequested.set(false)
        activeConfig = resolveConfig()
        synth.reconfigure(activeConfig.sampleRateHz, activeConfig.maxVoices)
        running.set(true)
        workerThread = Thread({ audioLoop() }, "FretLogicAudioThread").apply {
            isDaemon = true
            start()
        }
        return true
    }

    private fun audioLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)

        // Pre-allocated buffers — zero GC inside loop
        val floatBuf = FloatArray(FRAMES_PER_BUFFER)
        val pcmBuf = DoubleArray(FRAMES_PER_BUFFER)

        var track: AudioOutput? = null
        try {
            val initial = hiFi.open(activeConfig.sampleRateHz, false, bitDepth) ?: return
            if (!registerActiveTrack(initial)) {
                initial.close()
                return
            }
            track = initial
            initial.play()
            renderAudio(initial, floatBuf, pcmBuf) { replacement ->
                track = replacement
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (_: Exception) {
            if (running.get()) hiFi.fail(AudioProblem.STREAM)
        } finally {
            releaseTrackedOutput(track)
            synth.reset()
            gate.finish()
            jumpInProgression = null
            running.set(false)
            _isPlaying.value = false
        }
    }

    private fun renderAudio(
        initialTrack: AudioOutput,
        floatBuf: FloatArray,
        pcmBuf: DoubleArray,
        onTrackChanged: (AudioOutput?) -> Unit
    ) {
        var track = initialTrack
        var strum: List<RhythmSequencer.StringPluckPlan> = emptyList()
        var strumIndex = 0
        var strumFrame = 0L
        var lastUnderrunCount = track.underrunCount
        var underrunStreak = 0
        var framesSinceUnderrunCheck = 0

        while (running.get()) {
            gate.checkpoint(track, true)
            if (!running.get()) break
            if (reconfigureRequested.compareAndSet(true, false)) {
                val newCfg = resolveConfig()
                if (newCfg != activeConfig) {
                    val next = hiFi.open(newCfg.sampleRateHz, false, bitDepth) ?: continue
                    strumFrame = (strumFrame * (next.sampleRate.toDouble() / activeConfig.sampleRateHz)).roundToLong()
                    activeConfig = newCfg.copy(sampleRateHz = next.sampleRate)
                    synth.reconfigure(next.sampleRate, newCfg.maxVoices)
                    if (!registerActiveTrack(next)) {
                        next.close()
                        return
                    }
                    releaseTrackedOutput(track)
                    track = next
                    onTrackChanged(track)
                    track.play()
                    lastUnderrunCount = track.underrunCount
                    framesSinceUnderrunCheck = 0
                    underrunStreak = 0
                }
            }

            queuedStrum.getAndSet(null)?.let {
                strum = it.plucks
                strumIndex = 0
                strumFrame = 0L
                synth.dampForVoicing(it.voicing)
            }

            val timelineSnapshot = synchronized(timelineLock) { activeTimeline }
            val rate = activeConfig.sampleRateHz
            timelineSnapshot?.changeSampleRate(rate)
            var frame = 0
            while (frame < FRAMES_PER_BUFFER) {
                var end = FRAMES_PER_BUFFER
                while (strumIndex < strum.size) {
                    val pluck = strum[strumIndex]
                    val onset = (pluck.delayMs.toDouble() * rate / 1000).roundToLong() - strumFrame
                    if (onset > frame) {
                        end = minOf(onset.toInt(), end)
                        break
                    }
                    synth.triggerPluck(pluck)
                    strumIndex++
                }
                if (timelineSnapshot == null) {
                    synth.renderBuffer(floatBuf, frame, end - frame)
                } else {
                    timelineSnapshot.renderFrames(synth, floatBuf, frame, end - frame, emitTick)
                }
                frame = end
            }
            if (strumIndex < strum.size) strumFrame += FRAMES_PER_BUFFER
            if (timelineSnapshot?.finished == true) {
                synchronized(timelineLock) {
                    if (activeTimeline === timelineSnapshot) {
                        activeTimeline = null
                        jumpInProgression = null
                        gate.finish()
                        _isPlaying.value = false
                    }
                }
            }

            for (i in 0 until FRAMES_PER_BUFFER) {
                pcmBuf[i] = floatBuf[i].toDouble()
            }

            if (!running.get()) break
            track.write(pcmBuf, 0, FRAMES_PER_BUFFER)
            framesSinceUnderrunCheck += FRAMES_PER_BUFFER
            if (!hiFi.exclusive && qualityMode == AudioQualityMode.AUTO &&
                !activeConfig.isLowPower &&
                framesSinceUnderrunCheck >= activeConfig.sampleRateHz
            ) {
                framesSinceUnderrunCheck = 0
                val currentUnderruns = track.underrunCount
                if (currentUnderruns > lastUnderrunCount) {
                    underrunStreak += (currentUnderruns - lastUnderrunCount)
                    lastUnderrunCount = currentUnderruns
                    if (underrunStreak >= UNDERRUN_DOWNGRADE_THRESHOLD) {
                        autoDowngradedToLowPower = true
                        reconfigureRequested.set(true)
                    }
                }
            }
        }
    }

    private fun registerActiveTrack(track: AudioOutput, scoreRenderer: ScorePcmRenderer? = null): Boolean = synchronized(trackLock) {
        if (!running.get()) return false
        activeScoreTrack = track
        activeScoreRenderer = scoreRenderer
        latestScorePlayedFrames = 0L
        true
    }

    private fun stopActiveTrack() {
        synchronized(trackLock) {
            val track = activeScoreTrack ?: return
            try {
                track.pause()
            } catch (_: IllegalStateException) {
            }
        }
    }

    private fun releaseTrackedOutput(track: AudioOutput?) {
        if (track == null) return
        synchronized(trackLock) {
            if (activeScoreTrack === track) {
                activeScoreTrack = null
                activeScoreRenderer = null
                latestScorePlayedFrames = 0L
            }
        }
        try { track.close() } catch (_: IllegalStateException) { }
    }

}
