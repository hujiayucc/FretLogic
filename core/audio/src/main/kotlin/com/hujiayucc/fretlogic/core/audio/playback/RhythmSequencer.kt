package com.hujiayucc.fretlogic.core.audio.playback

import com.hujiayucc.fretlogic.core.audio.engine.KarplusStrongSynth
import com.hujiayucc.fretlogic.core.audio.model.StrumMode
import com.hujiayucc.fretlogic.core.audio.model.writtenOffset
import com.hujiayucc.fretlogic.core.theory.model.ArpeggioTarget
import com.hujiayucc.fretlogic.core.theory.model.BeatActionType
import com.hujiayucc.fretlogic.core.theory.model.ChordVoicing
import com.hujiayucc.fretlogic.core.theory.model.PlaybackTick
import com.hujiayucc.fretlogic.core.theory.model.RhythmPattern
import com.hujiayucc.fretlogic.core.theory.model.RhythmPatternId
import com.hujiayucc.fretlogic.core.theory.model.RhythmStep
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.TablatureTechnique
import com.hujiayucc.fretlogic.core.theory.codec.performanceEvents
import com.hujiayucc.fretlogic.core.theory.codec.technique
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import com.hujiayucc.fretlogic.core.theory.registry.PresetCatalog
import kotlin.math.roundToLong
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.ceil

object RhythmSequencer {
    private const val RELEASE_ON_REST = -1
    private const val LET_DECAY = -2

    interface PlaybackTimeline {
        val finished: Boolean
        fun changeSampleRate(newRate: Int)
        fun renderFrames(
            synth: KarplusStrongSynth,
            outBuffer: FloatArray,
            offset: Int,
            frameCount: Int,
            onTick: (PlaybackTick) -> Unit
        )
    }

    private data class TablaturePluck(
        val tick: Int,
        val stringIndex: Int,
        val midiNote: Int,
        val velocity: Float,
        val art: TablatureTechnique,
        val nodeOffset: Int?,
        val duration: Double,
        val delay: Double,
        val release: Int,
        val continuation: Boolean
    )

    data class StringPluckPlan(
        val stringIndex: Int,
        val midiNote: Int?, // null = muted X
        val delayMs: Float,
        val velocity: Float,
        val strummed: Boolean = false,
        val pickPositionOffset: Double = 0.0,
        val tuning: Tuning? = null
    )

    /**
     * Dynamically resolves [ArpeggioTarget] for any stringCount without hardcoding 6-string indices.
     */
    fun resolveArpeggioString(target: ArpeggioTarget, voicing: ChordVoicing): Int? {
        val strings = voicing.strings
        val n = strings.size
        if (n == 0) return null

        val sounding = strings.filter { it.absoluteFret != null }.map { it.stringIndex }
        if (sounding.isEmpty()) return null

        return when (target) {
            ArpeggioTarget.BASS -> sounding.minBy { strings[it].midiNote ?: Int.MAX_VALUE }
            ArpeggioTarget.ALT_BASS -> {
                if (sounding.size >= 2) sounding.sortedBy { strings[it].midiNote ?: Int.MAX_VALUE }[1]
                else resolveArpeggioString(ArpeggioTarget.TREBLE_LOW, voicing)
            }
            ArpeggioTarget.TREBLE_HIGH -> {
                val preferred = (n - 1).coerceAtLeast(0)
                if (strings[preferred].absoluteFret != null) preferred else sounding.last()
            }
            ArpeggioTarget.TREBLE_MID -> {
                val preferred = (n - 2).coerceAtLeast(0)
                if (strings[preferred].absoluteFret != null) {
                    preferred
                } else {
                    sounding.getOrElse((sounding.size - 2).coerceAtLeast(0)) { sounding.last() }
                }
            }
            ArpeggioTarget.TREBLE_LOW -> {
                val preferred = (n - 3).coerceAtLeast(0)
                if (strings[preferred].absoluteFret != null) {
                    preferred
                } else {
                    sounding.getOrElse((sounding.size - 3).coerceAtLeast(0)) {
                        sounding.getOrElse(1) { sounding.first() }
                    }
                }
            }
        }
    }

    fun planVoicingStrum(
        voicing: ChordVoicing,
        strumMode: StrumMode,
        baseVelocity: Float = 0.85f,
        humanizeSeed: Int = 1,
        bpm: Int = 96
    ): List<StringPluckPlan> {
        val sounding = voicing.strings.filter { it.absoluteFret != null && it.midiNote != null }
        if (sounding.isEmpty()) return emptyList()

        if (strumMode != StrumMode.ARPEGGIO) {
            val strings = sounding.map { StringPluckPlan(it.stringIndex, it.midiNote, 0f, baseVelocity, tuning = voicing.tuning) }
            return brush(strings, strumMode == StrumMode.DOWN, bpm, humanizeSeed)
        }
        val stepMs = 30_000f / bpm.coerceIn(40, 200)
        return PresetCatalog.getRhythmPattern(RhythmPatternId.ARPEGGIO_53231323).steps.mapNotNull { step ->
            val target = step.arpeggioTarget ?: return@mapNotNull null
            val index = resolveArpeggioString(target, voicing) ?: return@mapNotNull null
            val midi = voicing.strings[index].midiNote ?: return@mapNotNull null
            val velocity = baseVelocity * (1f + pseudoJitter(humanizeSeed + step.stepIndex * 31) * 0.06f)
            StringPluckPlan(index, midi, step.stepIndex * stepMs, velocity.coerceIn(0.1f, 1f), tuning = voicing.tuning)
        }
    }

    /** Model one pick crossing the physical string courses, including gaps at muted strings. */
    internal fun brush(strings: List<StringPluckPlan>, down: Boolean, bpm: Int, seed: Int,
        rolled: Boolean = false): List<StringPluckPlan> {
        if (strings.isEmpty()) return emptyList()
        val ordered = if (down) strings.sortedBy { it.stringIndex } else strings.sortedByDescending { it.stringIndex }
        val first = ordered.first().stringIndex
        val span = abs(ordered.last().stringIndex - first).coerceAtLeast(1)
        val variation = pseudoJitter(seed)
        val strength = ordered.first().velocity.coerceIn(0f, 1f)
        val gapMs = when {
            rolled -> 19f
            down -> 6.4f
            else -> 4.8f
        }
        val travelMs = gapMs * span * (96f / bpm.coerceIn(40, 240)).pow(0.38f) *
            (1.16f - 0.26f * strength) * (1f + 0.08f * variation)
        // A downstroke leans into the bass. On the return stroke the pick only brushes the bass strings.
        val contact = (if (down) 0.006 else -0.009) + 0.004 * variation
        return ordered.map { string ->
            val along = abs(string.stringIndex - first).toFloat() / span
            val time = travelMs * along * (1.12f - 0.12f * along)
            val weight = if (down) 1.04f - 0.13f * along else 1.02f - 0.37f * along * along
            val velocity = string.velocity * weight * (1f + 0.035f * pseudoJitter(seed + 31 * string.stringIndex))
            string.copy(delayMs = time, velocity = velocity.coerceIn(0.05f, 1f), strummed = true, pickPositionOffset = contact)
        }
    }

    // Keep a very fast sweep inside its subdivision without making its last strings sound together.
    internal fun secondsPerDelayMs(plans: List<StringPluckPlan>, stepSeconds: Double): Double {
        val spanMs = plans.lastOrNull()?.delayMs ?: 0f
        return if (spanMs > 0) minOf(0.001, stepSeconds * 0.85 / spanMs) else 0.001
    }

    fun planRhythmStep(
        step: RhythmStep,
        voicing: ChordVoicing,
        humanizeSeed: Int = step.stepIndex,
        bpm: Int = 96
    ): List<StringPluckPlan> {
        return when (step.action) {
            BeatActionType.REST -> emptyList()
            BeatActionType.STRUM_DOWN -> planVoicingStrum(voicing, StrumMode.DOWN, step.velocity, humanizeSeed, bpm)
            BeatActionType.STRUM_UP -> planVoicingStrum(voicing, StrumMode.UP, step.velocity, humanizeSeed, bpm)
            BeatActionType.CHUCK_MUTE -> {
                val sounding = voicing.strings.filter { it.absoluteFret != null }
                val targets = if (sounding.isNotEmpty()) sounding.takeLast(3) else voicing.strings.takeLast(3)
                targets.mapIndexed { idx, st ->
                    StringPluckPlan(
                        stringIndex = st.stringIndex,
                        midiNote = null,
                        delayMs = idx * 4f,
                        velocity = step.velocity
                    )
                }
            }
            BeatActionType.ARPEGGIO_SINGLE -> {
                val target = step.arpeggioTarget ?: ArpeggioTarget.BASS
                val strIdx = resolveArpeggioString(target, voicing) ?: return emptyList()
                val st = voicing.strings[strIdx]
                listOf(
                    StringPluckPlan(
                        stringIndex = strIdx,
                        midiNote = st.midiNote,
                        tuning = voicing.tuning,
                        delayMs = 0f,
                        velocity = step.velocity
                    )
                )
            }
            BeatActionType.PINCH_BASS_TREBLE -> {
                val bassIdx = resolveArpeggioString(ArpeggioTarget.BASS, voicing)
                val trebleIndices = listOfNotNull(
                    resolveArpeggioString(ArpeggioTarget.TREBLE_LOW, voicing),
                    resolveArpeggioString(ArpeggioTarget.TREBLE_MID, voicing),
                    resolveArpeggioString(ArpeggioTarget.TREBLE_HIGH, voicing)
                ).distinct()
                val allIndices = (listOfNotNull(bassIdx) + trebleIndices).distinct()
                allIndices.mapIndexed { idx, strIdx ->
                    val st = voicing.strings[strIdx]
                    StringPluckPlan(
                        stringIndex = strIdx,
                        midiNote = st.midiNote,
                        tuning = voicing.tuning,
                        delayMs = idx * 1.5f,
                        velocity = (step.velocity * (1f + pseudoJitter(humanizeSeed + idx) * 0.05f)).coerceIn(0.1f, 1.0f)
                    )
                }
            }
        }
    }

    /**
     * Sample-accurate offline or streaming scheduler step driver.
     */
    class ProgressionTimeline(
        val voicings: List<ChordVoicing>,
        val pattern: RhythmPattern,
        bpm: Int,
        val loop: Boolean,
        sampleRate: Int,
        val countInEnabled: Boolean,
        val metronomeEnabled: Boolean,
        startBarIndex: Int = 0,
        startTickInBar: Int = 0
    ) : PlaybackTimeline {
        val clampedBpm: Int = bpm.coerceIn(40, 200)
        var sampleRate = sampleRate
            private set
        private val secondsPerStep =
            (60.0 / clampedBpm) * (pattern.beatsPerBar.toDouble() / pattern.stepsPerBar)
        private val steps = Array(pattern.stepsPerBar) { index ->
            pattern.steps.firstOrNull { it.stepIndex == index }
        }
        private val plans = voicings.mapIndexed { bar, voicing ->
            steps.mapIndexed { step, definition ->
                definition?.let { planRhythmStep(it, voicing, bar * steps.size + step, clampedBpm) }.orEmpty()
            }
        }
        private val ticks = plans.mapIndexed { bar, barPlans ->
            barPlans.mapIndexed { step, plucks ->
                PlaybackTick(bar, step, plucks.mapTo(linkedSetOf()) { it.stringIndex })
            }
        }
        private val countInTicks = List(pattern.stepsPerBar) { PlaybackTick(-1, it, emptySet(), true) }

        private var sampleCursor = 0L
        init {
            require(startTickInBar in 0 until pattern.stepsPerBar)
        }
        private val firstStep = startBarIndex.toLong() * pattern.stepsPerBar + startTickInBar
        private var currentGlobalStep = 0L
        private val maxPlucks = plans.maxOfOrNull { bar -> bar.maxOfOrNull { it.size } ?: 0 } ?: 0
        private val longestDelay = plans.maxOfOrNull { bar ->
            bar.maxOfOrNull { plucks -> plucks.maxOfOrNull { it.delayMs } ?: 0f } ?: 0f
        } ?: 0f
        private val pendingCapacity = maxPlucks * (2 + ceil(longestDelay / (secondsPerStep * 1000)).toInt())
        private val pendingPlans = arrayOfNulls<StringPluckPlan>(pendingCapacity)
        private val pendingSamples = LongArray(pendingCapacity)
        private var pendingCount = 0

        override var finished = false
            private set

        private val totalCountInSteps = if (countInEnabled) pattern.stepsPerBar else 0

        override fun changeSampleRate(newRate: Int) {
            if (newRate == sampleRate) return
            val ratio = newRate.toDouble() / sampleRate
            sampleCursor = (sampleCursor * ratio).roundToLong()
            for (i in 0 until pendingCount) pendingSamples[i] = (pendingSamples[i] * ratio).roundToLong()
            sampleRate = newRate
        }

        fun renderFrames(
            synth: KarplusStrongSynth,
            outBuffer: FloatArray,
            frameCount: Int,
            onTick: (PlaybackTick) -> Unit
        ) = renderFrames(synth, outBuffer, 0, frameCount, onTick)

        override fun renderFrames(
            synth: KarplusStrongSynth,
            outBuffer: FloatArray,
            offset: Int,
            frameCount: Int,
            onTick: (PlaybackTick) -> Unit
        ) {
            if (finished || voicings.isEmpty()) {
                synth.renderBuffer(outBuffer, offset, frameCount)
                return
            }

            var rendered = 0
            while (rendered < frameCount) {
                val blockEndSample = sampleCursor + (frameCount - rendered)

                // Process step boundaries within [sampleCursor, blockEndSample)
                while (!finished) {
                    val stepSample = (currentGlobalStep * secondsPerStep * sampleRate).roundToLong()
                    if (stepSample >= blockEndSample) break

                    // Render audio up to stepSample first if needed
                    if (stepSample > sampleCursor) {
                        val slice = (stepSample - sampleCursor).toInt()
                        renderWithPending(synth, outBuffer, offset + rendered, slice)
                        rendered += slice
                        sampleCursor += slice
                    }

                    dispatchStep(synth, stepSample, onTick)
                    currentGlobalStep++
                }

                val remaining = frameCount - rendered
                if (remaining > 0) {
                    renderWithPending(synth, outBuffer, offset + rendered, remaining)
                    rendered += remaining
                    sampleCursor += remaining
                }
            }
        }

        private fun renderWithPending(
            synth: KarplusStrongSynth,
            outBuffer: FloatArray,
            offset: Int,
            length: Int
        ) {
            var pos = 0
            while (pos < length) {
                val now = sampleCursor + pos
                var nextPluckSample = sampleCursor + length
                var retained = 0
                for (i in 0 until pendingCount) {
                    val t = pendingSamples[i]
                    if (t <= now) {
                        synth.triggerPluck(pendingPlans[i]!!)
                    } else {
                        pendingSamples[retained] = t
                        pendingPlans[retained++] = pendingPlans[i]
                        nextPluckSample = minOf(nextPluckSample, t)
                    }
                }
                pendingPlans.fill(null, retained, pendingCount)
                pendingCount = retained

                val sliceLen = (nextPluckSample - now).toInt().coerceIn(1, length - pos)
                synth.renderBuffer(outBuffer, offset + pos, sliceLen)
                pos += sliceLen
            }
        }

        private fun isBeat(step: Int): Boolean = step * pattern.beatsPerBar % pattern.stepsPerBar == 0

        private fun dispatchStep(
            synth: KarplusStrongSynth,
            stepSample: Long,
            onTick: (PlaybackTick) -> Unit
        ) {
            if (currentGlobalStep < totalCountInSteps) {
                val stepIdx = currentGlobalStep.toInt()
                if (isBeat(stepIdx)) {
                    synth.triggerMetronome(isAccent = (stepIdx == 0))
                }
                onTick(countInTicks[stepIdx])
                return
            }

            val musicalStep = firstStep + currentGlobalStep - totalCountInSteps
            val totalStepsInProgression = voicings.size.toLong() * pattern.stepsPerBar
            if (!loop && musicalStep >= totalStepsInProgression) {
                finished = true
                return
            }

            val wrappedStep = if (loop) musicalStep % totalStepsInProgression else musicalStep
            val barIdx = (wrappedStep / pattern.stepsPerBar).toInt()
            val stepIdx = (wrappedStep % pattern.stepsPerBar).toInt()

            if (metronomeEnabled && isBeat(stepIdx)) {
                synth.triggerMetronome(isAccent = (stepIdx == 0))
            }

            val stepPlans = plans[barIdx][stepIdx]
            if (stepIdx == 0) synth.dampForVoicing(voicings[barIdx])
            val framesPerMs = secondsPerDelayMs(stepPlans, secondsPerStep) * sampleRate
            for (i in stepPlans.indices) {
                val plan = stepPlans[i]
                val delaySamples = (plan.delayMs * framesPerMs).roundToLong()
                if (delaySamples <= 0L) {
                    synth.triggerPluck(plan)
                } else {
                    pendingSamples[pendingCount] = stepSample + delaySamples
                    pendingPlans[pendingCount++] = plan
                }
            }
            onTick(ticks[barIdx][stepIdx])
        }
    }

    class TablatureTimeline(
        score: TablatureScore,
        private val tuning: Tuning,
        capo: Int,
        bpm: Int,
        val loop: Boolean,
        sampleRate: Int,
        val countInEnabled: Boolean,
        val metronomeEnabled: Boolean
    ) : PlaybackTimeline {
        private val ticksPerBeat = score.ticksPerBeat
        private val ticksPerBar = score.measureTicks
        private val totalTicks = score.measureCount * ticksPerBar
        private val clampedBpm = bpm.coerceIn(40, 240)
        private val secondsPerTick = 60.0 / clampedBpm / ticksPerBeat
        private val countInTicks = if (countInEnabled) ticksPerBar else 0
        private val strokeIds = setOf("STRUM_DOWN", "STRUM_UP", "ARP_ROLL", "ARP_DOWN")
        private val events = score.performanceEvents()
        private val gates = score.stringGates(events)
        private val notesByTick = events.flatMap { event ->
            val tick = (event.measure - 1) * ticksPerBar + event.startTick
            val notes = event.notes.filter { it.stringNumber in 1..tuning.stringCount }
            val strokes = notes.filter { it.technique.isSweep || it.art == "PICK" && event.art in strokeIds }
                .groupBy { if (it.technique.isSweep) it.art else event.art }
                .flatMap { (art, group) ->
                    val plan = group.map {
                        StringPluckPlan(tuning.stringCount - it.stringNumber, null, 0f, it.velocity)
                    }
                    brush(plan, art == "STRUM_DOWN" || art == "ARP_ROLL", clampedBpm, tick, art.startsWith("ARP"))
                }.associateBy { it.stringIndex }
            val lastDelay = strokes.values.maxOfOrNull { it.delayMs } ?: 0f
            val scale = if (lastDelay > 0) minOf(.001, secondsPerTick * .85 / lastDelay) else .001
            notes.map { note ->
                val index = tuning.stringCount - note.stringNumber
                val gate = gates.getValue(tick to note.stringNumber)
                val stroke = strokes[index]
                val release = when {
                    note.technique == TablatureTechnique.LET_RING -> LET_DECAY
                    gate.stop != null -> gate.stop
                    gate.through > tick -> LET_DECAY
                    else -> RELEASE_ON_REST
                }
                TablaturePluck(
                    tick, index, tuning.openMidiNotes[index] + note.fret + capo,
                    stroke?.velocity ?: note.technique.dynamics(note.velocity),
                    if (stroke == null) note.technique else TablatureTechnique.PICK,
                    if (note.technique == TablatureTechnique.HARMONIC) note.fret else note.harmonicNodeFret?.minus(note.fret),
                    (note.durationTicks ?: event.durationTicks) * secondsPerTick,
                    (stroke?.delayMs ?: 0f) * scale, release, tick != gate.origin
                )
            }
        }.filter { it.tick in 0 until totalTicks }.groupBy { it.tick }
            .mapValues { (_, notes) -> notes.sortedBy { it.delay } }
        private val restTicks = events.filter { it.art == "REST" }
            .mapTo(hashSetOf()) { (it.measure - 1) * ticksPerBar + it.startTick }
        private val releases = IntArray(tuning.stringCount) { RELEASE_ON_REST }
        private var pending = emptyList<TablaturePluck>()
        private var pendingIndex = 0
        private var pendingTick = 0

        override var finished = totalTicks == 0
            private set
        private var sampleRate = sampleRate
        private var sampleCursor = 0L
        private var currentTick = 0

        override fun changeSampleRate(newRate: Int) {
            if (newRate == sampleRate) return
            sampleCursor = (sampleCursor * (newRate.toDouble() / sampleRate)).roundToLong()
            sampleRate = newRate
        }

        override fun renderFrames(
            synth: KarplusStrongSynth,
            outBuffer: FloatArray,
            offset: Int,
            frameCount: Int,
            onTick: (PlaybackTick) -> Unit
        ) {
            if (finished) {
                synth.renderBuffer(outBuffer, offset, frameCount)
                return
            }

            var rendered = 0
            while (rendered < frameCount) {
                val globalTick = currentTick
                val tickSample = (globalTick * secondsPerTick * sampleRate).roundToLong()
                val pluck = pending.getOrNull(pendingIndex)
                val pluckSample = if (pluck == null) Long.MAX_VALUE
                    else ((pendingTick * secondsPerTick + pluck.delay) * sampleRate).roundToLong()
                val next = minOf(tickSample, pluckSample)
                val blockEndSample = sampleCursor + frameCount - rendered
                if (next >= blockEndSample) {
                    val remaining = frameCount - rendered
                    synth.renderBuffer(outBuffer, offset + rendered, remaining)
                    sampleCursor += remaining
                    return
                }

                if (next > sampleCursor) {
                    val slice = (next - sampleCursor).toInt()
                    synth.renderBuffer(outBuffer, offset + rendered, slice)
                    rendered += slice
                    sampleCursor += slice
                }

                if (pluck != null && pluckSample <= tickSample) {
                    if (!pluck.continuation) {
                        synth.triggerTabNote(
                            pluck.midiNote + synth.soundBank.writtenOffset(tuning), pluck.velocity,
                            pluck.stringIndex, pluck.art, pluck.duration, pluck.nodeOffset
                        )
                    }
                    releases[pluck.stringIndex] = pluck.release
                    pendingIndex++
                    continue
                }
                dispatchTick(synth, globalTick, onTick)
                currentTick++
                if (finished) {
                    val remaining = frameCount - rendered
                    if (remaining > 0) {
                        synth.renderBuffer(outBuffer, offset + rendered, remaining)
                        sampleCursor += remaining
                    }
                    return
                }
            }
        }

        private fun dispatchTick(
            synth: KarplusStrongSynth,
            globalTick: Int,
            onTick: (PlaybackTick) -> Unit
        ) {
            if (globalTick < countInTicks) {
                if (globalTick % ticksPerBeat == 0) {
                    synth.triggerMetronome(isAccent = globalTick == 0)
                }
                onTick(PlaybackTick(-1, globalTick, emptySet(), isCountIn = true))
                return
            }

            val scoreTick = globalTick - countInTicks
            if (!loop && scoreTick >= totalTicks) {
                synth.fadeOutAllActive()
                finished = true
                return
            }
            val wrappedTick = if (loop) scoreTick % totalTicks else scoreTick
            val releaseTick = if (wrappedTick == 0 && scoreTick > 0) totalTicks else wrappedTick
            val plucks = notesByTick[wrappedTick].orEmpty()
            for (index in releases.indices) {
                if (releases[index] == releaseTick || (releases[index] == RELEASE_ON_REST && wrappedTick in restTicks)) {
                    if (plucks.none { it.stringIndex == index && it.art.isConnection }) synth.releaseString(index)
                    releases[index] = RELEASE_ON_REST
                }
            }
            pending = plucks
            pendingIndex = 0
            pendingTick = globalTick
            val measure = wrappedTick / ticksPerBar
            val tickInMeasure = wrappedTick % ticksPerBar
            if (metronomeEnabled && tickInMeasure % ticksPerBeat == 0) {
                synth.triggerMetronome(isAccent = tickInMeasure == 0)
            }

            onTick(PlaybackTick(measure, tickInMeasure, plucks.mapTo(linkedSetOf()) { it.stringIndex }))
        }
    }

    private fun pseudoJitter(seed: Int): Float {
        var x = seed * 0x27d4eb2d + 0x165667b1
        x = x xor (x ushr 15)
        x *= -0x7a143589
        x = x xor (x ushr 13)
        return ((x and 0xFFFF) / 32767.5f) - 1f
    }
}

internal fun KarplusStrongSynth.triggerPluck(plan: RhythmSequencer.StringPluckPlan) {
    if (plan.midiNote == null) triggerMute(plan.stringIndex, plan.velocity)
    else triggerNote(plan.midiNote + soundBank.writtenOffset(plan.tuning), plan.velocity, plan.stringIndex, plan.strummed, plan.pickPositionOffset)
}
