package com.hujiayucc.fretlogic.core.transcribe.rhythm

import com.hujiayucc.fretlogic.core.transcribe.api.QuantizedNote
import com.hujiayucc.fretlogic.core.transcribe.api.QuantizedSequence
import com.hujiayucc.fretlogic.core.transcribe.api.RawNoteEvent
import com.hujiayucc.fretlogic.core.transcribe.api.RhythmQuantizer
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionConfig
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt

class DefaultRhythmQuantizer : RhythmQuantizer {

    override fun estimateBpmAndOffset(notes: List<RawNoteEvent>): Pair<Float, Double> {
        if (notes.size < 2) return 100f to (notes.firstOrNull()?.startTimeSec ?: 0.0)

        val hopSec = 0.010
        val maxTime = notes.maxOf { it.startTimeSec } + 0.5
        val len = (maxTime / hopSec).toInt().coerceIn(100, 60_000)
        val env = DoubleArray(len)
        for (n in notes) {
            val idx = (n.startTimeSec / hopSec).roundToInt().coerceIn(0, len - 1)
            env[idx] += n.confidence.toDouble()
        }

        var bestBpm = 100f
        var bestScore = Double.NEGATIVE_INFINITY
        for (bpm in 60..180) {
            val lag = (60.0 / bpm / hopSec).roundToInt()
            if (lag <= 0 || lag >= len) continue
            var corr = 0.0
            for (i in 0 until (len - lag)) {
                corr += env[i] * env[i + lag]
            }
            val prior = exp(-0.5 * ((bpm - 105.0) / 45.0) * ((bpm - 105.0) / 45.0))
            val score = corr * (0.85 + 0.15 * prior)
            if (score > bestScore) {
                bestScore = score
                bestBpm = bpm.toFloat()
            }
        }

        val beatSec = 60.0 / bestBpm
        val subStep = beatSec / 2.0
        var bestOffset = 0.0
        var minError = Double.POSITIVE_INFINITY
        var cand = 0.0
        while (cand < beatSec) {
            var err = 0.0
            for (n in notes) {
                val rel = (n.startTimeSec - cand) / subStep
                val dist = abs(rel - rel.roundToInt())
                err += dist * n.confidence
            }
            if (err < minError) {
                minError = err
                bestOffset = cand
            }
            cand += 0.005
        }
        return bestBpm to bestOffset
    }

    override fun quantize(
        notes: List<RawNoteEvent>,
        bpm: Float,
        config: TranscriptionConfig
    ): QuantizedSequence {
        val clampedBpm = bpm.roundToInt().coerceIn(40, 240)
        var ticksPerBeat = config.subdivision.stepsPerQuarter
        while ((config.timeSignatureNum * 4 * ticksPerBeat) % config.timeSignatureDen != 0 && ticksPerBeat * 2 <= 16) {
            ticksPerBeat *= 2
        }
        val measureTicks = (config.timeSignatureNum * 4 * ticksPerBeat) / config.timeSignatureDen
        val gridStepSec = 60.0 / (clampedBpm.toDouble() * ticksPerBeat)

        data class GlobalNote(
            val midiPitch: Int,
            val startTick: Int,
            val durationTicks: Int,
            val velocity: Float
        )

        val dedup = LinkedHashMap<Pair<Int, Int>, GlobalNote>()
        for (n in notes) {
            val startGlobal = max(0, ((n.startTimeSec - config.gridOffsetSec) / gridStepSec).roundToInt())
            val durTicks = max(1, ((n.endTimeSec - n.startTimeSec) / gridStepSec).roundToInt())
            val velocity = n.confidence.coerceIn(0.35f, 1.0f)
            val key = startGlobal to n.midiPitch
            val prev = dedup[key]
            if (prev == null || velocity > prev.velocity) {
                dedup[key] = GlobalNote(
                    midiPitch = n.midiPitch,
                    startTick = startGlobal,
                    durationTicks = max(durTicks, prev?.durationTicks ?: 1),
                    velocity = velocity
                )
            }
        }

        val quantized = mutableListOf<QuantizedNote>()
        var maxMeasure = 1
        for (g in dedup.values.sortedWith(compareBy<GlobalNote> { it.startTick }.thenBy { it.midiPitch })) {
            var cursor = g.startTick
            var remaining = g.durationTicks
            var isTie = false
            while (remaining > 0) {
                val measure = (cursor / measureTicks) + 1
                val tickInMeasure = cursor % measureTicks
                val spaceLeft = measureTicks - tickInMeasure
                val sliceDur = minOf(remaining, spaceLeft)
                quantized += QuantizedNote(
                    midiPitch = g.midiPitch,
                    measure = measure,
                    startTick = tickInMeasure,
                    durationTicks = sliceDur,
                    velocity = g.velocity,
                    isTiedContinuation = isTie
                )
                maxMeasure = max(maxMeasure, measure)
                cursor += sliceDur
                remaining -= sliceDur
                isTie = true
            }
        }

        return QuantizedSequence(
            bpm = clampedBpm,
            timeSignatureNum = config.timeSignatureNum,
            beatUnit = config.timeSignatureDen,
            ticksPerBeat = ticksPerBeat,
            measureTicks = measureTicks,
            measureCount = maxMeasure,
            notes = quantized
        )
    }
}
