package com.hujiayucc.fretlogic.core.audio.playback

import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset
import com.hujiayucc.fretlogic.core.audio.model.writtenOffset
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureTechnique
import com.hujiayucc.fretlogic.core.theory.codec.noteConnections
import com.hujiayucc.fretlogic.core.theory.codec.performanceEvents
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.engine.VoicingGenerator
import com.hujiayucc.fretlogic.core.theory.model.BeatActionType
import com.hujiayucc.fretlogic.core.theory.model.ChordVoicing
import com.hujiayucc.fretlogic.core.theory.model.InstrumentId
import com.hujiayucc.fretlogic.core.theory.model.PlaybackTick
import com.hujiayucc.fretlogic.core.theory.model.RhythmPattern
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import kotlin.math.ceil
import kotlin.math.roundToLong

/** Sample clock and stereo PCM source shared by device playback and reference-WAV tests. */
class ScorePcmRenderer private constructor(
    private val createSynth: (SoundBankPreset, Float) -> ScoreSynth,
    val sampleRate: Int,
    private val initialBank: SoundBankPreset,
    private val initialBrightness: Float,
    private val bars: Int,
    startBarIndex: Int,
    startTickInBar: Int,
    private val ticksPerBar: Int,
    private val ticksPerBeat: Double,
    private val baseBpm: Int,
    playbackSpeed: Float,
    startAtSec: Double?,
    private val loop: Boolean,
    countIn: Boolean,
    private val metronome: Boolean,
    private val notes: Map<Int, List<Pluck>>,
    private val chucks: Map<Int, Double>,
    private val chordShapes: List<IntArray>,
    private val instruments: ScoreInstrumentPlan,
    private val stringCount: Int
) {
    private data class Pluck(val string: Int, val fret: Int, val art: ScoreSynth.Art, val velocity: Double,
        val duration: Double, val delay: Double = 0.0, val pickPosition: Double? = null, val auxFret: Int = -1,
        val gate: StringGate? = null, val ringUntil: Int = 0)
    private val clampedSpeed = playbackSpeed.coerceIn(0.25f, 2.0f)
    private var framesPerTick = sampleRate * 60.0 / (baseBpm * clampedSpeed.toDouble()) / ticksPerBeat
    private val initialFrames = framesPerTick
    private var practice: PracticeSession? = null
    private var roundStart = 0.0
    private var roundTicks = 0L

    fun practice(config: PracticeConfig): ScorePcmRenderer = apply {
        require(loop && config.last < bars && firstScoreTick == config.first.toLong() * ticksPerBar)
        require(baseBpm == config.initialBpm)
        practice = PracticeSession(config)
        roundTicks = (config.last - config.first + 1L) * ticksPerBar
    }

    internal fun nextPracticeTempo(bpm: Int) = practice?.nextTempo(bpm) == true

    private fun nextRound(session: PracticeSession) {
        roundStart += tick * framesPerTick
        tick = 0
        introTicks = 0
        session.wrap()
        framesPerTick = initialFrames * baseBpm / session.bpm
        resetConnections()
        for (layer in SoundBankPreset.entries) mixer.instrument(layer)?.dampUnused(0)
        resumeAtStart()
    }

    private val totalTicks = bars.toLong() * ticksPerBar
    private var bank = initialBank
    private var mixer = newMixer()
    private var pastPeak = 0.0
    private var pastFaults = 0
    internal val peakBeforePcm get() = maxOf(pastPeak, mixer.peakBeforePcm())
    internal val nonFiniteSamples get() = pastFaults + mixer.nonFiniteSamples()

    private fun newMixer() = ScoreMixer(sampleRate).also { output ->
        for (preset in instruments.explicit) {
            output.prepare(preset, createSynth(preset, preset.brightness))
        }
        if (instruments.followsDefault && output.instrument(bank) == null) {
            output.prepare(bank, createSynth(bank, if (bank == initialBank) initialBrightness else bank.brightness))
        }
    }

    /** Warm sample banks on the score worker before AudioTrack starts consuming buffers. */
    internal fun prepareLiveDefaults() {
        if (instruments.followsDefault) for (preset in SoundBankPreset.entries) {
            if (mixer.instrument(preset) == null) mixer.prepare(preset, createSynth(preset, preset.brightness))
        }
    }

    /** Only the fallback changes. Already sounding strings keep their original effect chain. */
    internal fun selectInstrument(selected: SoundBankPreset) {
        if (bank == selected) return
        bank = selected
        if (instruments.followsDefault && mixer.instrument(selected) == null) {
            mixer.prepare(selected, createSynth(selected, selected.brightness))
        }
    }

    private val origins = IntArray(stringCount + 1) { -1 }
    private val owners = Array(stringCount + 1) { emptyList<SoundBankPreset>() }
    private var pendingResume = true
    private var firstScoreTick: Long
    private var startLeadFrames: Long
    private var introTicks = if (countIn && startAtSec == null) ticksPerBar else 0
    private var tick = 0L
    private var cursor = 0L
    private var nextBoundary: Long
    private var lastClick = -sampleRate.toLong()
    private var accent = false
    private var tailStart: Long

    init {
        val secPerTickOriginal = 60.0 / (baseBpm.toDouble() * ticksPerBeat)
        val totalScoreSecOriginal = totalTicks * secPerTickOriginal
        if (startAtSec != null) {
            val clampedSec = startAtSec.coerceIn(0.0, totalScoreSecOriginal)
            val exactTick = clampedSec / secPerTickOriginal
            val targetTick = ceil(exactTick - 1e-6).toLong().coerceIn(0L, totalTicks)
            firstScoreTick = targetTick
            val leadOriginalSec = (targetTick * secPerTickOriginal - clampedSec).coerceAtLeast(0.0)
            startLeadFrames = ((leadOriginalSec / clampedSpeed) * sampleRate).roundToLong().coerceAtLeast(0L)
            nextBoundary = startLeadFrames
            val remainingOriginalSec = (totalScoreSecOriginal - clampedSec).coerceAtLeast(0.0)
            tailStart = ((remainingOriginalSec / clampedSpeed) * sampleRate).roundToLong().coerceAtLeast(0L)
        } else {
            firstScoreTick = startBarIndex.toLong() * ticksPerBar + startTickInBar
            startLeadFrames = 0L
            nextBoundary = 0L
            tailStart = ((introTicks + totalTicks - firstScoreTick) * framesPerTick).roundToLong()
        }
    }

    fun scoreTimeSecAtPlayedFrames(playedFrames: Long): Double {
        val introFrames = (introTicks * framesPerTick)
        val musicalPlayedSec = (playedFrames.toDouble() - introFrames) / sampleRate.toDouble()
        val secPerTickOriginal = 60.0 / (baseBpm.toDouble() * ticksPerBeat)
        val anchorSec = firstScoreTick * secPerTickOriginal - (startLeadFrames / sampleRate.toDouble()) * clampedSpeed
        return (anchorSec + musicalPlayedSec * clampedSpeed).coerceAtLeast(0.0)
    }

    /** Start a fresh audio clock with the existing note plan and no voices from before the jump. */
    internal fun seekToBar(index: Int) {
        require(index in 0 until bars)
        pastPeak = peakBeforePcm
        pastFaults = nonFiniteSamples
        mixer = newMixer()
        resetConnections()
        pendingResume = true
        firstScoreTick = index.toLong() * ticksPerBar
        startLeadFrames = 0L
        introTicks = 0
        tick = 0
        cursor = 0
        nextBoundary = 0
        lastClick = -sampleRate.toLong()
        accent = false
        tailStart = ((totalTicks - firstScoreTick) * framesPerTick).roundToLong()
    }

    private fun resetConnections() {
        origins.fill(-1)
        owners.fill(emptyList())
    }

    private fun pluck(p: Pluck, index: Int, layers: List<SoundBankPreset>, elapsed: Double = 0.0,
        layerCount: Int = layers.size) {
        val gate = p.gate
        val scale = framesPerTick / initialFrames
        val delay = (p.delay * scale - elapsed).coerceAtLeast(0.0)
        val age = (elapsed - p.delay * scale).coerceAtLeast(0.0)
        val secondsPerTick = framesPerTick / sampleRate
        val stop = gate?.stop?.let { (it - index) * secondsPerTick - elapsed - delay }
        val hold = if (gate == null) 0.0 else (gate.through - index) * secondsPerTick - elapsed - delay
        val art = if (p.art == ScoreSynth.Art.TIE) ScoreSynth.Art.PICK else p.art
        for (layer in layers) {
            val synth = mixer.attack(layer, layerCount)
            synth.pick(p.string, p.fret, p.duration * scale, art, delay, p.velocity, p.pickPosition ?: 0.0,
                p.auxFret, stop ?: Double.POSITIVE_INFINITY, hold, layer in owners[p.string])
            if (age > 0.0) synth.resumeGesture(p.string, age)
        }
        origins[p.string] = gate?.origin ?: index
        owners[p.string] = layers
    }

    /** A later pluck on the same written string can replace one layer while others still ring. */
    private fun resumeAtStart() {
        pendingResume = false
        if (firstScoreTick == 0L) return
        val start = firstScoreTick - startLeadFrames / framesPerTick
        val latest = Array(SoundBankPreset.entries.size) { IntArray(stringCount + 1) { -1 } }
        for ((index, group) in notes) {
            if (index > start) continue
            val layers = instruments.at(index / ticksPerBar, bank)
            for (p in group) {
                if (p.art == ScoreSynth.Art.TIE && p.gate?.origin != index) continue
                for (layer in layers) {
                    val at = latest[layer.ordinal]
                    at[p.string] = maxOf(at[p.string], index)
                }
            }
        }
        // Keep the original attack order for shared buses and resume only written sustain, never old room tails.
        val starts = sortedSetOf<Int>()
        for (strings in latest) for (index in strings) if (index >= 0 && index < start) starts.add(index)
        for (origin in starts) {
            val layers = instruments.at(origin / ticksPerBar, bank)
            for (p in notes.getValue(origin)) {
                if (p.art == ScoreSynth.Art.TIE && p.gate?.origin != origin) continue
                if (p.art == ScoreSynth.Art.DEAD_NOTE || p.art == ScoreSynth.Art.PERC_SLAP ||
                    p.art == ScoreSynth.Art.PERC_TAP) continue
                val gate = p.gate
                val last = gate?.through ?: origin
                val end = gate?.stop?.toDouble() ?: run {
                    val final = notes[last]?.firstOrNull { it.string == p.string } ?: p
                    // Inferred onset lengths cannot carry beyond the last bar of the tie.
                    val barEnd = (last / ticksPerBar + 1) * ticksPerBar
                    minOf(last + final.duration * sampleRate / initialFrames, barEnd.toDouble())
                }
                if (start + 1e-6 >= maxOf(end, p.ringUntil.toDouble())) continue
                val active = layers.filter { latest[it.ordinal][p.string] == origin }
                if (active.isNotEmpty()) {
                    pluck(p, origin, active, (start - origin) * framesPerTick / sampleRate, layers.size)
                }
            }
        }
    }

    private fun dispatch(index: Int, plucks: List<Pluck>) {
        val bar = index / ticksPerBar
        val layers = instruments.at(bar, bank)
        val chuck = chucks[index]
        val hasAttack = plucks.any { it.art != ScoreSynth.Art.TIE || origins[it.string] != it.gate?.origin }
        val used = if (hasAttack && chordShapes.isEmpty()) plucks.fold(0) { mask, p -> mask or (1 shl p.string) } else 0
        for (layer in layers) {
            val synth = mixer.instrument(layer)
            if (chuck != null) mixer.attack(layer, layers.size).chuck(chuck)
            if (chordShapes.isNotEmpty() && index % ticksPerBar == 0) synth.changeChord(chordShapes[bar])
            if (used != 0) synth.dampUnused(used)
        }
        for (p in plucks) {
            if (p.art == ScoreSynth.Art.TIE && origins[p.string] == p.gate?.origin) continue
            pluck(p, index, layers)
        }
    }

    val finished: Boolean get() = !loop && cursor >= tailStart + sampleRate

    fun render(pcm: ShortArray, onTick: (PlaybackTick) -> Unit): Int =
        renderTimed(pcm) { _, position -> onTick(position) }

    internal val remainingFrames: Long
        get() {
            require(!loop)
            return tailStart + sampleRate - cursor
        }

    internal fun renderTimed(pcm: ShortArray, onTick: (Long, PlaybackTick) -> Unit) =
        renderBlock(pcm, null, pcm.size / 2, onTick)

    internal fun renderTimed(mix: DoubleArray, onTick: (Long, PlaybackTick) -> Unit) =
        renderBlock(null, mix, mix.size / 2, onTick)

    private fun renderBlock(pcm: ShortArray?, mix: DoubleArray?, capacity: Int, onTick: (Long, PlaybackTick) -> Unit): Int {
        var written = 0
        while (written < capacity && !finished) {
            if (pendingResume && cursor >= (introTicks * framesPerTick).roundToLong()) resumeAtStart()
            val tail = !loop && cursor >= tailStart
            if (!tail && cursor == nextBoundary) {
                val session = practice
                if (session != null && tick - introTicks == roundTicks) nextRound(session)
                val countIn = tick < introTicks
                val index = if (countIn) tick.toInt() else ((firstScoreTick + tick - introTicks) % totalTicks).toInt()
                if (index == 0 && !countIn) resetConnections()
                val step = index % ticksPerBar
                val beat = (step / ticksPerBeat).roundToLong()
                if ((metronome || countIn) && (beat * ticksPerBeat).roundToLong().toInt() == step) {
                    lastClick = cursor
                    accent = step == 0
                }
                val plucks = if (countIn) emptyList() else notes[index].orEmpty()
                if (!countIn) dispatch(index, plucks)
                onTick(cursor, PlaybackTick(if (countIn) -1 else index / ticksPerBar, step,
                    plucks.mapTo(mutableSetOf()) { stringCount - it.string }, countIn,
                    session?.let { it.completed + 1 } ?: 0, session?.bpm ?: 0))
                tick++
                // Two independently rounded sub-tick lengths can otherwise wrap a frame early.
                nextBoundary = if (!loop && firstScoreTick + tick - introTicks == totalTicks) tailStart
                    else startLeadFrames + (roundStart + tick * framesPerTick).roundToLong()
            }
            val end = if (tail) tailStart + sampleRate else nextBoundary
            val n = minOf((capacity - written).toLong(), end - cursor).toInt()
            val clickAge = (cursor - lastClick).coerceAtMost(sampleRate.toLong()).toInt()
            val tailFrame = if (tail) (cursor - tailStart).toInt() else -1
            val clicking = clickAge < sampleRate / 25
            mixer.render(pcm, mix, written, n, tailFrame, clicking, clickAge, accent)
            cursor += n
            written += n
        }
        return written
    }

    companion object {
        const val SAMPLE_RATE = 48000
        private fun instrument(tuning: Tuning, capo: Int, bank: SoundBankPreset, brightness: Float, rate: Int): ScoreSynth {
            val offset = bank.writtenOffset(tuning)
            val open = IntArray(tuning.stringCount + 1) { if (it == 0) 0 else tuning.openMidiNotes[tuning.stringCount - it] + offset }
            val type = when (bank) {
                SoundBankPreset.ACOUSTIC_STEEL -> ScoreSynth.Instrument.STEEL_ACOUSTIC
                SoundBankPreset.NYLON_CLASSICAL -> ScoreSynth.Instrument.NYLON_CLASSICAL
                SoundBankPreset.ELECTRIC_CLEAN -> ScoreSynth.Instrument.ELECTRIC_CLEAN
                SoundBankPreset.ELECTRIC_OVERDRIVE -> ScoreSynth.Instrument.ELECTRIC_OVERDRIVE
                SoundBankPreset.FINGERSTYLE_BASS -> ScoreSynth.Instrument.FINGERSTYLE_BASS
            }
            return ScoreSynth(open, capo, type, (brightness - bank.brightness).toDouble(), rate)
        }

        @JvmOverloads
        fun tablature(score: TablatureScore, tuning: Tuning, capo: Int, bpm: Int, bank: SoundBankPreset,
            brightness: Float, loop: Boolean, countIn: Boolean, metronome: Boolean, startBarIndex: Int = 0,
            sampleRate: Int = SAMPLE_RATE, startTickInBar: Int = 0,
            playbackSpeed: Float = 1.0f, startAtSec: Double? = null): ScorePcmRenderer {
            require(tuning.stringCount == 6)
            require(startBarIndex in 0 until score.measureCount)
            require(startTickInBar in 0 until score.measureTicks)
            val tempo = bpm.coerceIn(40, 240)
            val clampedSpeed = playbackSpeed.coerceIn(0.25f, 2.0f)
            val voicingCache = HashMap<String, ChordVoicing?>()
            fun resolveVoicing(symbol: String): ChordVoicing? = voicingCache.getOrPut(symbol) {
                val chord = ChordParser.parse(symbol, score.playbackQualities) ?: return@getOrPut null
                VoicingGenerator.generateShapeOnCapo(chord, tuning, capo, limit = 1).firstOrNull()
            }
            val noteEvents = score.performanceEvents().mapNotNull { event ->
                if (event.notes.isEmpty()) return@mapNotNull null
                val resolvedNotes = event.notes.map { note ->
                    if (!note.chordReference) return@map note
                    val mark = score.effectiveChordMarkFor(event.measure, event.startTick)
                    val stringState = mark?.let { resolveVoicing(it.chordSymbol) }
                        ?.strings
                        ?.getOrNull(tuning.stringCount - note.stringNumber)
                    val fret = stringState?.absoluteFret?.minus(capo)
                    if (fret != null && fret in 0..24) {
                        note.copy(fret = fret, chordReference = false)
                    } else {
                        note.copy(fret = 0, art = "DEAD_NOTE", chordReference = false)
                    }
                }
                event.copy(notes = resolvedNotes)
            }
            val gates = score.stringGates(noteEvents)
            val frets = noteEvents.associateBy { (it.measure - 1) * score.measureTicks + it.startTick }
            val slideSources = score.noteConnections().filter { it.art.contains("SLIDE") }.associate { span ->
                val source = frets[span.start.absoluteTick(score.measureTicks)]
                    ?.notes?.firstOrNull { it.stringNumber == span.start.stringNumber }
                (span.end.absoluteTick(score.measureTicks) to span.end.stringNumber) to source?.fret
            }
            val rings = score.techniqueSpans.filter { it.art == "LET_RING" }
                .sortedBy { it.start.absoluteTick(score.measureTicks) }
            val noteMap = noteEvents.groupBy {
                (it.measure - 1) * score.measureTicks + it.startTick
            }.mapValues { (tick, events) ->
                events.flatMap { tabPlucks(it, tuning, capo, tempo, score.ticksPerBeat, tick, clampedSpeed) }.map { pluck ->
                    val key = tick to pluck.string
                    val ringUntil = if (pluck.art == ScoreSynth.Art.LET_RING && rings.isNotEmpty()) {
                        val i = rings.binarySearchBy(tick) { it.start.absoluteTick(score.measureTicks) }
                        rings.getOrNull(if (i < 0) -i - 2 else i)?.end?.absoluteTick(score.measureTicks)?.plus(1) ?: 0
                    } else 0
                    pluck.copy(auxFret = slideSources[key] ?: pluck.auxFret, gate = gates[key], ringUntil = ringUntil)
                }
            }
            return ScorePcmRenderer({ next, tone -> instrument(tuning, capo, next, tone, sampleRate) }, sampleRate, bank, brightness,
                score.measureCount, startBarIndex, startTickInBar, score.measureTicks,
                score.ticksPerBeat.toDouble(), tempo, clampedSpeed, startAtSec, loop, countIn, metronome, noteMap, emptyMap(), emptyList(),
                ScoreInstrumentPlan.tablature(score), tuning.stringCount)
        }

        private val strokes = setOf("STRUM_DOWN", "STRUM_UP", "ARP_ROLL", "ARP_DOWN")

        private fun tabPlucks(event: TablatureScoreEvent, tuning: Tuning, capo: Int, bpm: Int,
            ticksPerBeat: Int, tick: Int, playbackSpeed: Float = 1.0f): List<Pluck> {
            fun duration(note: TablatureNoteEvent) =
                (note.durationTicks ?: event.durationTicks) * 60.0 / (bpm * playbackSpeed) / ticksPerBeat
            return event.notes.groupBy { if (it.art == "PICK" && event.art in strokes) event.art else it.art }
                .flatMap { (art, notes) ->
                    if (art in strokes) {
                        val strings = notes.map {
                            val index = 6 - it.stringNumber
                            RhythmSequencer.StringPluckPlan(index, tuning.openMidiNotes[index] + capo + it.fret, 0f, it.velocity)
                        }
                        val fullChordDuration = notes.maxOf(::duration)
                        val brush = RhythmSequencer.brush(strings, art == "STRUM_DOWN" || art == "ARP_ROLL",
                            bpm, tick, rolled = art == "ARP_ROLL" || art == "ARP_DOWN")
                        val durationByString = notes.associate { it.stringNumber to duration(it) }
                        accompanimentPlucks(brush, tuning, capo, fullChordDuration).map { pluck ->
                            pluck.copy(duration = durationByString[pluck.string] ?: pluck.duration)
                        }
                    } else {
                        val technique = TablatureTechnique.fromWireId(art) ?: TablatureTechnique.PICK
                        // Written block chords keep their simultaneous attack, including on a re-struck string.
                        val position = if (art == "PICK" && event.notes.size > 1) 0.0 else null
                        notes.map {
                            Pluck(it.stringNumber, it.fret, technique.synthArt(), technique.dynamics(it.velocity).toDouble(),
                                duration(it), pickPosition = position, auxFret = it.harmonicNodeFret ?: -1)
                        }
                    }
                }
        }

        private fun accompanimentPlucks(plans: List<RhythmSequencer.StringPluckPlan>, tuning: Tuning, capo: Int,
            duration: Double): List<Pluck> {
            val secondsPerMs = RhythmSequencer.secondsPerDelayMs(plans, duration)
            return plans.map { plan ->
                val fret = plan.midiNote?.minus(tuning.openMidiNotes[plan.stringIndex] + capo)
                Pluck(tuning.stringCount - plan.stringIndex, fret ?: 0, if (fret == null) ScoreSynth.Art.DEAD_NOTE else ScoreSynth.Art.PICK,
                    plan.velocity.toDouble(), duration, plan.delayMs * secondsPerMs, plan.pickPositionOffset)
            }
        }

        @JvmOverloads
        fun chords(voicings: List<ChordVoicing>, pattern: RhythmPattern, bpm: Int, bank: SoundBankPreset,
            brightness: Float, loop: Boolean, countIn: Boolean, metronome: Boolean, startBarIndex: Int = 0,
            sampleRate: Int = SAMPLE_RATE, startTickInBar: Int = 0,
            instruments: List<List<InstrumentId>> = emptyList()): ScorePcmRenderer {
            require(startBarIndex in voicings.indices)
            require(startTickInBar in 0 until pattern.stepsPerBar)
            val first = voicings.first()
            require(voicings.all { it.strings.size == first.tuning.stringCount })
            val tempo = bpm.coerceIn(40, 200)
            val ticksPerBeat = pattern.stepsPerBar.toDouble() / pattern.beatsPerBar
            val duration = 60.0 / tempo / ticksPerBeat
            val noteMap = mutableMapOf<Int, List<Pluck>>()
            val chucks = mutableMapOf<Int, Double>()
            voicings.forEachIndexed { bar, voicing ->
                pattern.steps.forEach { step ->
                    val index = bar * pattern.stepsPerBar + step.stepIndex
                    if (step.action == BeatActionType.CHUCK_MUTE) chucks[index] = step.velocity.toDouble()
                    else noteMap[index] = accompanimentPlucks(
                        RhythmSequencer.planRhythmStep(step, voicing, index, tempo), voicing.tuning, voicing.capo, duration)
                }
            }
            val chordShapes = voicings.map { voicing ->
                IntArray(voicing.strings.size) { s -> voicing.strings[s].displayFret(voicing.capo) ?: -1 }
            }
            return ScorePcmRenderer({ next, tone -> instrument(first.tuning, first.capo, next, tone, sampleRate) }, sampleRate, bank, brightness,
                voicings.size, startBarIndex, startTickInBar,
                pattern.stepsPerBar, ticksPerBeat, tempo, 1.0f, null, loop, countIn, metronome, noteMap, chucks, chordShapes,
                ScoreInstrumentPlan.chords(voicings.size, instruments), first.tuning.stringCount)
        }
    }
}
