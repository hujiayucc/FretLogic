package com.hujiayucc.fretlogic.core.transcribe.postprocess

import com.hujiayucc.fretlogic.core.transcribe.api.GuitarNoteCleaner
import com.hujiayucc.fretlogic.core.transcribe.api.RawNoteEvent
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionConfig
import kotlin.math.max
import kotlin.math.min

class DefaultGuitarNoteCleaner : GuitarNoteCleaner {

    override fun clean(
        notes: List<RawNoteEvent>,
        config: TranscriptionConfig
    ): List<RawNoteEvent> {
        if (notes.isEmpty()) return emptyList()

        val minPlayable = config.tuningMidi.min() + config.capoFret
        val maxPlayable = config.tuningMidi.max() + config.maxFret
        val minDurationSec = config.minNoteDurationMs / 1000.0
        val stringCount = config.tuningMidi.size

        val inRange = notes.filter { n ->
            n.midiPitch in minPlayable..maxPlayable &&
                (n.endTimeSec - n.startTimeSec) >= minDurationSec &&
                n.confidence > 0f
        }
        if (inRange.isEmpty()) return emptyList()

        val meanConf = inRange.map { it.confidence }.average().toFloat()
        val floorConf = max(config.cleanerMinConfidence.coerceIn(0f, 0.9f), min(0.25f, meanConf * 0.45f))
        val filtered = inRange
            .filter { it.confidence >= floorConf }
            .sortedWith(compareBy<RawNoteEvent> { it.startTimeSec }.thenBy { it.midiPitch })

        val harmonicIntervals = setOf(12, 19, 24)
        val suppressed = BooleanArray(filtered.size)
        for (i in filtered.indices) {
            if (suppressed[i]) continue
            val base = filtered[i]
            for (j in (i + 1) until filtered.size) {
                val cand = filtered[j]
                if (cand.startTimeSec - base.startTimeSec > 0.025) break
                val diff = cand.midiPitch - base.midiPitch
                if (diff in harmonicIntervals && cand.confidence < base.confidence * 0.65f) {
                    suppressed[j] = true
                }
            }
        }
        val deGhosted = filtered.filterIndexed { idx, _ -> !suppressed[idx] }

        val merged = mutableListOf<RawNoteEvent>()
        deGhosted.groupBy { it.midiPitch }.values.forEach { pitchGroup ->
            val sorted = pitchGroup.sortedBy { it.startTimeSec }
            var cur = sorted.first()
            for (i in 1 until sorted.size) {
                val next = sorted[i]
                val gap = next.startTimeSec - cur.endTimeSec
                if (gap < 0.030 && next.confidence < 0.65f) {
                    cur = cur.copy(
                        endTimeSec = max(cur.endTimeSec, next.endTimeSec),
                        confidence = max(cur.confidence, next.confidence)
                    )
                } else {
                    merged += cur
                    cur = next
                }
            }
            merged += cur
        }

        return enforcePolyphonyLimit(
            merged.sortedWith(compareBy<RawNoteEvent> { it.startTimeSec }.thenBy { it.midiPitch }),
            maxVoices = stringCount
        )
    }

    private fun enforcePolyphonyLimit(
        sorted: List<RawNoteEvent>,
        maxVoices: Int
    ): List<RawNoteEvent> {
        val dropped = BooleanArray(sorted.size)
        for (i in sorted.indices) {
            if (dropped[i]) continue
            val t = sorted[i].startTimeSec
            val activeIndices = mutableListOf<Int>()
            for (j in sorted.indices) {
                if (dropped[j]) continue
                val n = sorted[j]
                if (n.startTimeSec <= t + 0.015 && n.endTimeSec > t + 0.015) {
                    activeIndices += j
                }
            }
            if (activeIndices.size > maxVoices) {
                val lowestIdx = activeIndices.minBy { sorted[it].midiPitch }
                val highestIdx = activeIndices.maxBy { sorted[it].midiPitch }
                val keep = linkedSetOf(lowestIdx, highestIdx)
                activeIndices
                    .sortedByDescending { sorted[it].confidence }
                    .forEach { idx -> if (keep.size < maxVoices) keep += idx }
                activeIndices.forEach { idx ->
                    if (idx !in keep) dropped[idx] = true
                }
            }
        }
        return sorted.filterIndexed { idx, _ -> !dropped[idx] }
    }
}
