package com.hujiayucc.fretlogic.core.transcribe.rhythm

import com.hujiayucc.fretlogic.core.transcribe.api.RawNoteEvent
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object WaveformEnvelopeExtractor {

    fun extractIntroPeaks(
        pcm: FloatArray,
        sampleRate: Int = 22050,
        maxDurationSec: Double = 4.0,
        binSec: Double = 0.01
    ): List<Float> {
        if (pcm.isEmpty() || sampleRate <= 0 || maxDurationSec <= 0.0 || binSec <= 0.0) {
            return emptyList()
        }
        val binCount = max(1, (maxDurationSec / binSec).roundToInt())
        val rawPeaks = FloatArray(binCount)
        var globalMax = 0f

        for (b in 0 until binCount) {
            val start = (b * sampleRate * binSec).toInt()
            if (start >= pcm.size) break
            val end = min(pcm.size, max(start + 1, ((b + 1) * sampleRate * binSec).toInt()))
            var peak = 0f
            for (i in start until end) {
                val a = abs(pcm[i])
                if (a > peak) peak = a
            }
            rawPeaks[b] = peak
            if (peak > globalMax) globalMax = peak
        }

        if (globalMax <= 1e-6f) {
            return rawPeaks.toList()
        }
        return List(binCount) { idx -> (rawPeaks[idx] / globalMax).coerceIn(0f, 1f) }
    }

    fun synthesizePeaksFromNotes(
        notes: List<RawNoteEvent>,
        maxDurationSec: Double = 4.0,
        binSec: Double = 0.01
    ): List<Float> {
        if (maxDurationSec <= 0.0 || binSec <= 0.0) return emptyList()
        val binCount = max(1, (maxDurationSec / binSec).roundToInt())
        val peaks = FloatArray(binCount)
        var globalMax = 0f

        for (note in notes) {
            if (note.startTimeSec >= maxDurationSec || note.endTimeSec <= 0.0) continue
            val startBin = (note.startTimeSec / binSec).toInt().coerceIn(0, binCount - 1)
            val endBin = (note.endTimeSec / binSec).toInt().coerceIn(startBin, binCount - 1)
            val conf = note.confidence.coerceIn(0.1f, 1f)
            for (b in startBin..endBin) {
                val boost = if (b == startBin) 1.0f else 0.45f
                val energy = peaks[b] + conf * boost
                peaks[b] = energy
                if (energy > globalMax) globalMax = energy
            }
        }

        if (globalMax <= 1e-6f) {
            return peaks.toList()
        }
        return List(binCount) { idx -> (peaks[idx] / globalMax).coerceIn(0f, 1f) }
    }
}
