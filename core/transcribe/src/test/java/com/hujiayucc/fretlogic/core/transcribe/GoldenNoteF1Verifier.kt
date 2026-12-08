package com.hujiayucc.fretlogic.core.transcribe

import com.hujiayucc.fretlogic.core.transcribe.api.RawNoteEvent
import kotlin.math.abs

data class NoteF1Report(
    val truePositives: Int,
    val referenceCount: Int,
    val predictedCount: Int,
    val precision: Double,
    val recall: Double,
    val f1: Double
)

object GoldenNoteF1Verifier {

    fun evaluate(
        reference: List<RawNoteEvent>,
        predicted: List<RawNoteEvent>,
        onsetToleranceSec: Double = 0.050
    ): NoteF1Report {
        if (reference.isEmpty() && predicted.isEmpty()) {
            return NoteF1Report(0, 0, 0, 1.0, 1.0, 1.0)
        }
        val matchedPred = BooleanArray(predicted.size)
        var tp = 0

        for (ref in reference) {
            var bestIdx = -1
            var bestDiff = Double.POSITIVE_INFINITY
            for (i in predicted.indices) {
                if (matchedPred[i]) continue
                val pred = predicted[i]
                if (pred.midiPitch != ref.midiPitch) continue
                val diff = abs(pred.startTimeSec - ref.startTimeSec)
                if (diff <= onsetToleranceSec && diff < bestDiff) {
                    bestDiff = diff
                    bestIdx = i
                }
            }
            if (bestIdx >= 0) {
                matchedPred[bestIdx] = true
                tp++
            }
        }

        val precision = if (predicted.isEmpty()) 0.0 else tp.toDouble() / predicted.size
        val recall = if (reference.isEmpty()) 0.0 else tp.toDouble() / reference.size
        val f1 = if (precision + recall == 0.0) 0.0 else 2.0 * precision * recall / (precision + recall)
        return NoteF1Report(tp, reference.size, predicted.size, precision, recall, f1)
    }
}
