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

    override fun estimateBpmAndOffset(
        notes: List<RawNoteEvent>,
        audioOnsetFlux: FloatArray,
        fluxHopSec: Double
    ): Pair<Float, Double> {
        if (notes.size < 2 && audioOnsetFlux.isEmpty()) {
            return 100f to (notes.firstOrNull()?.startTimeSec ?: 0.0)
        }

        val hopSec = if (audioOnsetFlux.isNotEmpty() && fluxHopSec > 0.0) fluxHopSec else 0.010
        val maxNoteTime = notes.maxOfOrNull { it.startTimeSec } ?: 0.0
        val noteLen = ((maxNoteTime + 0.5) / hopSec).toInt() + 10
        val len = max(audioOnsetFlux.size, noteLen).coerceIn(100, 60_000)
        val env = DoubleArray(len)

        val fluxLimit = minOf(audioOnsetFlux.size, len)
        for (i in 0 until fluxLimit) {
            env[i] += 0.55 * audioOnsetFlux[i].toDouble()
        }
        for (n in notes) {
            val idx = (n.startTimeSec / hopSec).roundToInt().coerceIn(0, len - 1)
            val w = n.confidence.toDouble()
            env[idx] += w
            if (idx > 0) env[idx - 1] += 0.5 * w
            if (idx + 1 < len) env[idx + 1] += 0.5 * w
        }

        var meanEnv = 0.0
        for (v in env) meanEnv += v
        meanEnv /= len
        val centered = DoubleArray(len) { i -> env[i] - meanEnv }

        fun normAcf(lag: Int): Double {
            if (lag <= 0 || lag >= len - 10) return 0.0
            val count = len - lag
            var sum = 0.0
            for (i in 0 until count) {
                sum += centered[i] * centered[i + lag]
            }
            return sum / count
        }

        var bestBpm = 100f
        var bestScore = Double.NEGATIVE_INFINITY
        for (bpmX2 in 110..380) {
            val bpm = bpmX2 * 0.5
            val lag = (60.0 / bpm / hopSec).roundToInt()
            val c1 = normAcf(lag)
            val c2 = normAcf(lag * 2)
            val c4 = normAcf(lag * 4)
            val cHalf = normAcf(max(1, (lag * 0.5).roundToInt()))
            val comb = 1.00 * c1 + 0.62 * c2 + 0.38 * c4 + 0.22 * cHalf
            val prior = exp(-0.5 * ((bpm - 98.0) / 34.0) * ((bpm - 98.0) / 34.0))
            val score = comb * (0.72 + 0.28 * prior)
            if (score > bestScore) {
                bestScore = score
                bestBpm = bpm.roundToInt().toFloat()
            }
        }

        val beatSec = 60.0 / bestBpm.toDouble()
        val subSec = beatSec / 2.0
        val firstOnset = notes.minOfOrNull { it.startTimeSec } ?: 0.0
        val fluxDurationSec = audioOnsetFlux.size * hopSec

        var bestOffset = 0.0
        var bestPhaseScore = Double.NEGATIVE_INFINITY
        var cand = 0.0
        while (cand < beatSec) {
            var align = 0.0
            for (n in notes) {
                val dt = n.startTimeSec - cand
                if (dt < -0.035) {
                    align -= 0.35 * n.confidence
                }
                val beatPhase = dt / beatSec
                val beatDist = abs(beatPhase - beatPhase.roundToInt()) * beatSec
                val subPhase = dt / subSec
                val subDist = abs(subPhase - subPhase.roundToInt()) * subSec
                val beatGauss = exp(-(beatDist / 0.035) * (beatDist / 0.035))
                val subGauss = exp(-(subDist / 0.030) * (subDist / 0.030))
                align += n.confidence * (1.0 * beatGauss + 0.45 * subGauss)
            }
            if (audioOnsetFlux.isNotEmpty()) {
                var t = cand
                var bCount = 0
                var fluxSum = 0.0
                while (t < fluxDurationSec && bCount < 64) {
                    val bi = (t / hopSec).roundToInt()
                    if (bi in audioOnsetFlux.indices) {
                        fluxSum += audioOnsetFlux[bi].toDouble()
                    }
                    t += beatSec
                    bCount++
                }
                if (bCount > 0) {
                    align += 0.8 * (fluxSum / bCount)
                }
            }
            if (align > bestPhaseScore) {
                bestPhaseScore = align
                bestOffset = cand
            }
            cand += 0.002
        }

        val minSnap = max(0.0, firstOnset - 0.030)
        while (bestOffset - beatSec >= minSnap) {
            bestOffset -= beatSec
        }
        return bestBpm to bestOffset.coerceAtLeast(0.0)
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
            var durationTicks: Int,
            val velocity: Float,
            var sourceIds: List<Int>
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
                    velocity = velocity,
                    sourceIds = prev?.let { it.sourceIds + n.sourceIds } ?: n.sourceIds
                )
            } else {
                prev.sourceIds = prev.sourceIds + n.sourceIds
            }
        }

        // Monophonic sustain spill trim: trim slight <= 2-tick overhang into next single note
        val byStartTick = dedup.values.groupBy { it.startTick }.toSortedMap()
        val orderedGroups = byStartTick.values.toList()
        for (i in 0 until orderedGroups.size - 1) {
            val curGroup = orderedGroups[i]
            val nextGroup = orderedGroups[i + 1]
            if (curGroup.size == 1 && nextGroup.size == 1) {
                val a = curGroup[0]
                val b = nextGroup[0]
                val overhang = (a.startTick + a.durationTicks) - b.startTick
                if (overhang in 1..2) {
                    a.durationTicks = max(1, b.startTick - a.startTick)
                }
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
                    isTiedContinuation = isTie, sourceIds = g.sourceIds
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
