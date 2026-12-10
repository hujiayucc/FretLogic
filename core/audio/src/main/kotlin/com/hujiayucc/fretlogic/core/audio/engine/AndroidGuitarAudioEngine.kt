package com.hujiayucc.fretlogic.core.audio.engine

import android.app.ActivityManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Process
import com.hujiayucc.fretlogic.core.audio.model.AudioQualityMode
import com.hujiayucc.fretlogic.core.audio.model.ResolvedAudioConfig
import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset
import com.hujiayucc.fretlogic.core.audio.model.StrumMode
import com.hujiayucc.fretlogic.core.audio.playback.ScorePcmRenderer
import com.hujiayucc.fretlogic.core.audio.playback.RhythmSequencer
import com.hujiayucc.fretlogic.core.audio.playback.triggerPluck
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.model.ChordVoicing
import com.hujiayucc.fretlogic.core.theory.model.PlaybackTick
import com.hujiayucc.fretlogic.core.theory.model.RhythmPattern
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt
import kotlin.math.roundToLong

class AndroidGuitarAudioEngine(
    context: Context
) : GuitarAudioEngine {

    companion object {
        private const val FRAMES_PER_BUFFER = 1024
        private const val UNDERRUN_DOWNGRADE_THRESHOLD = 4
    }

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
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
    /** AudioTrack-reported starvation events from the most recent score playback. */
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
    private var activeScoreTrack: AudioTrack? = null
    private var activeScoreRenderer: ScorePcmRenderer? = null
    @Volatile private var scoreOutputVolume: Float = 1.0f
    private var latestScorePlayedFrames: Long = 0L
    private var workerThread: Thread? = null
    private var audioFocusRequest: AudioFocusRequest? = null

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                stop()
            }
        }
    }

    @Synchronized
    override fun playNote(midi: Int, velocity: Float) {
        if (released.get() || !requestAudioFocus() || !ensureAudioThreadStarted()) return
        synth.triggerNote(midi = midi, velocity = velocity, stringIndex = -1)
    }

    @Synchronized
    override fun playVoicing(voicing: ChordVoicing, strumMode: StrumMode, bpm: Int) {
        if (released.get() || !requestAudioFocus() || !ensureAudioThreadStarted()) return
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
        if (released.get() || voicings.isEmpty() || !requestAudioFocus() || !ensureAudioThreadStarted()) return
        synth.fadeOutAllActive()

        synchronized(timelineLock) {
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
        startScore(ScoreStart(startBarIndex, score.measureCount, startTickInBar)) { bank, rate ->
            ScorePcmRenderer.tablature(
                score, tuning, capo, bpm, bank, bank.brightness, loop, countIn, metronomeEnabled,
                startBarIndex, rate, startTickInBar
            )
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
        if (score.events.isEmpty() || tuning.stringCount != 6) return
        val secPerTick = 60.0 / (score.bpm.coerceIn(40, 240) * score.ticksPerBeat)
        val totalTicks = score.measureCount * score.measureTicks
        val targetTick = (startAtSec / secPerTick).roundToInt().coerceIn(0, (totalTicks - 1).coerceAtLeast(0))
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
            if (track != null && track.state == AudioTrack.STATE_INITIALIZED) {
                try { track.setVolume(clamped) } catch (_: Exception) {}
            }
        }
    }

    fun currentScoreTimeSec(): Double? {
        if (!running.get()) return null
        val clock = synchronized(trackLock) {
            val track = activeScoreTrack ?: return null
            val renderer = activeScoreRenderer ?: return null
            if (track.state != AudioTrack.STATE_INITIALIZED) return null
            val head = track.playbackHeadPosition.toLong() and 0xffffffffL
            val base = latestScorePlayedFrames
            val played = if (head > 0L && head >= (base and 0xffffffffL)) {
                (base and -0x100000000L) or head
            } else {
                base
            }
            renderer to played
        }
        return clock.first.scoreTimeSecAtPlayedFrames(clock.second)
    }

    @Synchronized
    fun startScoreProgression(voicings: List<ChordVoicing>, pattern: RhythmPattern, bpm: Int, loop: Boolean,
        startBarIndex: Int = 0, countIn: Boolean = countInEnabled, startTickInBar: Int = 0) {
        if (startBarIndex !in voicings.indices) return
        if (startTickInBar !in 0 until pattern.stepsPerBar) return
        if (voicings.first().tuning.stringCount != 6) {
            stop() // Discard the queued mono output as well when repositioning an alternate tuning.
            startProgressionAt(voicings, pattern, bpm, loop, startBarIndex, countIn, startTickInBar)
            return
        }
        startScore(ScoreStart(startBarIndex, voicings.size, startTickInBar)) { bank, rate ->
            ScorePcmRenderer.chords(
                voicings, pattern, bpm, bank, bank.brightness, loop, countIn, metronomeEnabled,
                startBarIndex, rate, startTickInBar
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

    private data class TimedTick(val frame: Long, val position: PlaybackTick)

    private fun startScore(
        initial: ScoreStart,
        acquireFocus: Boolean = true,
        renderer: (SoundBankPreset, Int) -> ScorePcmRenderer
    ) {
        if (released.get()) return
        stop()
        if (workerThread?.isAlive == true || (acquireFocus && !requestAudioFocus())) return
        lastScoreUnderruns = 0
        scoreStart = initial
        _playbackPosition.value = PlaybackTick(initial.barIndex, initial.tickInBar, emptySet())
        running.set(true)
        _isPlaying.value = true
        val worker = Thread({
            var track: AudioTrack? = null
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
                val requestedRate = qualityMode.config?.sampleRateHz ?: ScorePcmRenderer.SAMPLE_RATE
                var output = openOutput(requestedRate, stereo = true) ?: return@Thread
                try { output.setVolume(scoreOutputVolume) } catch (_: Exception) {}
                var score = renderer(soundBank, output.sampleRate)
                if (!registerActiveTrack(output, score)) {
                    releaseAudioTrack(output)
                    return@Thread
                }
                track = output
                val pcm = ShortArray(framesPerBlock(output.sampleRate) * 2)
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
                    output = openOutput(requestedRate, stereo = true) ?: return@Thread
                    try { output.setVolume(scoreOutputVolume) } catch (_: Exception) {}
                    if (score.sampleRate != output.sampleRate) {
                        score = renderer(soundBank, output.sampleRate)
                    }
                    if (!registerActiveTrack(output, score)) {
                        releaseAudioTrack(output)
                        return@Thread
                    }
                    track = output
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } finally {
                lastScoreUnderruns = track?.underrunCount ?: 0
                releaseTrackedOutput(track)
                running.set(false)
                scoreStart = null
                _isPlaying.value = false
            }
        }, "FretLogicScoreAudio")
        workerThread = worker
        worker.start()
    }

    private fun streamScore(
        output: AudioTrack,
        score: ScorePcmRenderer,
        pcm: ShortArray,
        position: ScoreStart
    ) {
        fun current() = running.get() && scoreStart === position
        val ticks = ArrayDeque<TimedTick>()
        var lastHead = 0L
        var played = 0L
        fun updatePosition() {
            val head = output.playbackHeadPosition.toLong() and 0xffffffffL
            played += (head - lastHead) and 0xffffffffL
            lastHead = head
            synchronized(trackLock) {
                if (activeScoreTrack === output && activeScoreRenderer === score) {
                    latestScorePlayedFrames = played
                }
            }
            synchronized(timelineLock) {
                if (current()) {
                    while (ticks.isNotEmpty() && ticks.first().frame <= played) emitTick(ticks.removeFirst().position)
                }
            }
        }
        // Start before a blocking write could overfill a stopped track.
        val blockFrames = pcm.size / 2
        val prefill = minOf(12 * blockFrames, output.bufferSizeInFrames / blockFrames * blockFrames)
            .coerceAtLeast(1)
        var totalFrames = 0L
        var started = false
        while (current() && !score.finished) {
            score.selectInstrument(soundBank)
            val frames = score.renderTimed(pcm) { frame, tick -> ticks.addLast(TimedTick(frame, tick)) }
            var copied = 0
            while (current() && copied < frames * 2) {
                val n = output.write(pcm, copied, frames * 2 - copied)
                if (n <= 0) return
                copied += n
            }
            totalFrames += frames
            // Prime the device buffer before starting the audio clock.
            if (!started && (totalFrames >= prefill || score.finished)) {
                output.play()
                started = true
            }
            if (started) updatePosition()
        }
        // A streaming track keeps requesting samples until it is stopped. Queue a short
        // silent guard after the musical tail so draining the last frame is not an underrun.
        if (current() && score.finished) {
            pcm.fill(0)
            repeat(2) {
                var offset = 0
                while (current() && offset < pcm.size) {
                    val n = output.write(pcm, offset, pcm.size - offset)
                    if (n <= 0) return
                    offset += n
                }
            }
        }
        while (current() && played < totalFrames) {
            Thread.sleep(8)
            updatePosition()
        }
    }

    @Synchronized
    override fun stop() {
        running.set(false)
        stopActiveTrack()
        synchronized(timelineLock) {
            activeTimeline = null
            scoreStart = null
            _isPlaying.value = false
        }
        queuedStrum.set(null)
        workerThread?.interrupt()
        workerThread?.join(250)
        abandonAudioFocus()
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
            stop()
        }
    }

    private fun resolveConfig(): ResolvedAudioConfig = qualityMode.config ?: if (isLowRamOrLegacy || autoDowngradedToLowPower) {
        ResolvedAudioConfig.LOW_POWER_22K_6V
    } else {
        ResolvedAudioConfig.HIGH_44K_12V
    }

    private fun ensureAudioThreadStarted(): Boolean {
        if (scoreStart != null) {
            stop()
            if (!requestAudioFocus()) return false
        }
        if (running.get()) return true
        if (workerThread?.isAlive == true) return false
        reconfigureRequested.set(false)
        val requested = resolveConfig()
        // For the optional 96 kHz mode, negotiate before the first pluck enters the synth.
        val negotiated = if (requested == ResolvedAudioConfig.ULTRA_96K_12V) {
            openOutput(requested.sampleRateHz) ?: return false
        } else null
        activeConfig = if (negotiated != null) requested.copy(sampleRateHz = negotiated.sampleRate) else requested
        synth.reconfigure(activeConfig.sampleRateHz, activeConfig.maxVoices)
        running.set(true)
        workerThread = Thread({ audioLoop(negotiated) }, "FretLogicAudioThread").apply {
            isDaemon = true
            start()
        }
        return true
    }

    private fun audioLoop(negotiated: AudioTrack?) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)

        // Pre-allocated buffers — zero GC inside loop
        val floatBuf = FloatArray(FRAMES_PER_BUFFER)
        val pcmBuf = ShortArray(FRAMES_PER_BUFFER)

        var track: AudioTrack? = null
        try {
            val initial = negotiated ?: createAudioTrack(activeConfig.sampleRateHz) ?: return
            if (!registerActiveTrack(initial)) {
                releaseAudioTrack(initial)
                return
            }
            track = initial
            initial.play()
            renderAudio(initial, floatBuf, pcmBuf) { replacement ->
                track = replacement
            }
        } finally {
            releaseTrackedOutput(track)
            synth.reset()
            running.set(false)
            _isPlaying.value = false
        }
    }

    private fun renderAudio(
        initialTrack: AudioTrack,
        floatBuf: FloatArray,
        pcmBuf: ShortArray,
        onTrackChanged: (AudioTrack?) -> Unit
    ) {
        var track = initialTrack
        var strum: List<RhythmSequencer.StringPluckPlan> = emptyList()
        var strumIndex = 0
        var strumFrame = 0L
        var lastUnderrunCount = track.underrunCount
        var underrunStreak = 0
        var framesSinceUnderrunCheck = 0

        while (running.get()) {
            if (reconfigureRequested.compareAndSet(true, false)) {
                val newCfg = resolveConfig()
                if (newCfg != activeConfig) {
                    val next = openOutput(newCfg.sampleRateHz) ?: continue
                    strumFrame = (strumFrame * (next.sampleRate.toDouble() / activeConfig.sampleRateHz)).roundToLong()
                    activeConfig = newCfg.copy(sampleRateHz = next.sampleRate)
                    synth.reconfigure(next.sampleRate, newCfg.maxVoices)
                    if (!registerActiveTrack(next)) {
                        releaseAudioTrack(next)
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
                        _isPlaying.value = false
                    }
                }
            }

            for (i in 0 until FRAMES_PER_BUFFER) {
                pcmBuf[i] = (floatBuf[i].coerceIn(-0.9999f, 0.9999f) * 32767f).roundToInt().toShort()
            }

            if (!running.get()) break
            if (track.state == AudioTrack.STATE_INITIALIZED) {
                var written = 0
                while (running.get() && written < FRAMES_PER_BUFFER) {
                    val count = track.write(pcmBuf, written, FRAMES_PER_BUFFER - written)
                    if (count <= 0) return
                    written += count
                }
                framesSinceUnderrunCheck += FRAMES_PER_BUFFER
                if (qualityMode == AudioQualityMode.AUTO &&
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
            } else return
        }
    }

    private fun framesPerBlock(rate: Int) = if (rate >= 96000) 2 * FRAMES_PER_BUFFER else FRAMES_PER_BUFFER

    private fun openOutput(requestedRate: Int, stereo: Boolean = false): AudioTrack? =
        createAudioTrack(requestedRate, stereo) ?: if (requestedRate == 96000) {
            createAudioTrack(ScorePcmRenderer.SAMPLE_RATE, stereo)
        } else null

    private fun createAudioTrack(sampleRate: Int, stereo: Boolean = false): AudioTrack? {
        val channels = if (stereo) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
        val minBufBytes = AudioTrack.getMinBufferSize(
            sampleRate,
            channels,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBufBytes <= 0) return null

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(sampleRate)
            .setChannelMask(channels)
            .build()

        val bufferBytes = if (stereo) 16 * framesPerBlock(sampleRate) * 4 else framesPerBlock(sampleRate) * 4
        val builder = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(format)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(maxOf(minBufBytes, bufferBytes))
            .setPerformanceMode(if (stereo) AudioTrack.PERFORMANCE_MODE_NONE else AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)

        return try {
            builder.build()
        } catch (_: UnsupportedOperationException) {
            null
        }
    }

    private fun registerActiveTrack(track: AudioTrack, scoreRenderer: ScorePcmRenderer? = null): Boolean = synchronized(trackLock) {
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
                if (track.state == AudioTrack.STATE_INITIALIZED) {
                    track.pause()
                    track.flush()
                }
            } catch (_: IllegalStateException) {
            }
        }
    }

    private fun releaseTrackedOutput(track: AudioTrack?) {
        if (track == null) return
        synchronized(trackLock) {
            if (activeScoreTrack === track) {
                activeScoreTrack = null
                activeScoreRenderer = null
                latestScorePlayedFrames = 0L
            }
            releaseAudioTrack(track)
        }
    }

    private fun releaseAudioTrack(t: AudioTrack?) {
        if (t != null) {
            try {
                if (t.state == AudioTrack.STATE_INITIALIZED) {
                    t.pause()
                    t.flush()
                }
                t.release()
            } catch (_: IllegalStateException) {
            }
        }
    }

    private fun requestAudioFocus(): Boolean {
        if (audioFocusRequest == null) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            audioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener(focusChangeListener)
                .build()
        }
        return audioFocusRequest?.let { audioManager.requestAudioFocus(it) } == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonAudioFocus() {
        audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
    }
}
