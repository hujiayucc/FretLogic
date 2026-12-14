package com.hujiayucc.fretlogic.core.transcribe.mapping

import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.transcribe.api.*

data class ReviewBar(val measure: Int, val count: Int, val lowest: Float, val sources: Set<Int>)

object TranscriptionReviewAnalyzer {
    private const val THRESHOLD = .45f
    fun analyze(raw: RawTranscription, history: TranscriptionEditHistory, edited: TablatureScore): List<ReviewBar> {
        val tuning = history.config.tuningMidi
        fun pitches(score: TablatureScore) = score.events.associate { event ->
            (event.measure to event.startTick) to event.notes.mapNotNull { note ->
                tuning.getOrNull(tuning.size - note.stringNumber)?.let { it + note.fret }
            }
        }
        val current = pitches(edited)
        val original = history.score.events.associateBy { it.measure to it.startTick }
        val seen = mutableSetOf<Int>()
        val bars = mutableMapOf<Int, MutableList<Pair<List<Int>, Float>>>()
        for (origin in history.origins.sortedWith(compareBy({ it.measure }, { it.tick }))) {
            if (origin.measure >= (history.structureChangedAt ?: Int.MAX_VALUE)) continue
            val point = origin.measure to origin.tick
            val note = original[point]?.notes?.find { it.stringNumber == origin.stringNumber } ?: continue
            val open = tuning.getOrNull(tuning.size - note.stringNumber) ?: continue
            if (open + note.fret !in current[point].orEmpty()) continue
            val ids = origin.ids.distinct().filter { it in raw.notes.indices && it !in history.removedSources }
            val confidence = ids.maxOfOrNull { raw.notes[it].confidence } ?: continue
            if (confidence >= THRESHOLD || ids.all { it in seen }) continue
            seen.addAll(ids)
            bars.getOrPut(origin.measure) { mutableListOf() }.add(ids to confidence)
        }
        return bars.map { (measure, items) ->
            ReviewBar(measure, items.size, items.minOf { it.second }, items.flatMapTo(mutableSetOf()) { it.first })
        }.sortedWith(compareByDescending<ReviewBar> { it.count }.thenBy { it.lowest }.thenBy { it.measure })
    }
}
