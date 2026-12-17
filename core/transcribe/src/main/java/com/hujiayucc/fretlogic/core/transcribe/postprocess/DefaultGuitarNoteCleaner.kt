package com.hujiayucc.fretlogic.core.transcribe.postprocess

import com.hujiayucc.fretlogic.core.transcribe.api.GuitarNoteCleaner
import com.hujiayucc.fretlogic.core.transcribe.api.PlayingStyle
import com.hujiayucc.fretlogic.core.transcribe.api.RawNoteEvent
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionConfig
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class DefaultGuitarNoteCleaner : GuitarNoteCleaner {

    private val harmonicIntervals = intArrayOf(12, 19, 24, 28, 31, 36)
    private val onsetWindowSec = 0.038

    private fun effectiveStrength(n: RawNoteEvent): Float =
        if (n.onsetStrength > 0f) n.onsetStrength else n.confidence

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
            .sortedWith(compareBy<RawNoteEvent> { it.midiPitch }.thenBy { it.startTimeSec })
        if (filtered.isEmpty()) return emptyList()

        val octaveKeepStrength = when (config.playingStyle) {
            PlayingStyle.FINGERSTYLE -> 0.42f
            PlayingStyle.AUTO, PlayingStyle.STRUMMING -> 0.52f
        }
        // groupBy preserves the pitch order and the chronological order within each pitch.
        // A suppressed harmonic must never become a fundamental for a higher note.
        val byPitch = filtered.indices.groupBy { filtered[it].midiPitch }
        val suppressed = BooleanArray(filtered.size)
        for ((pitch, bases) in byPitch) {
            for (interval in harmonicIntervals) {
                val candidates = byPitch[pitch + interval] ?: continue
                var first = 0
                for (i in bases) {
                    if (suppressed[i]) continue
                    val base = filtered[i]
                    // Earlier candidates cannot overlap this or any later onset. The end
                    // of a sustain, unlike its start, need not increase between notes.
                    while (first < candidates.size &&
                        base.startTimeSec - filtered[candidates[first]].startTimeSec > onsetWindowSec
                    ) first++
                    for (k in first until candidates.size) {
                        val j = candidates[k]
                        val cand = filtered[j]
                        if (cand.startTimeSec - base.startTimeSec > onsetWindowSec &&
                            cand.startTimeSec > base.endTimeSec
                        ) break
                        if (!suppressed[j] && isHarmonicGhost(base, cand, interval, octaveKeepStrength)) {
                            suppressed[j] = true
                        }
                    }
                }
            }
        }
        val deHarmonic = filtered.filterIndexed { idx, _ -> !suppressed[idx] }

        val openPitches = config.tuningMidi.mapTo(hashSetOf()) { it + config.capoFret }
        val deResonated = suppressOpenStringResonance(deHarmonic, openPitches)
        val gapThreshold = if (config.playingStyle == PlayingStyle.STRUMMING) 0.060 else 0.045
        val merged = mergeFragments(deResonated, gapThreshold)

        val timeSorted = merged.sortedWith(compareBy<RawNoteEvent> { it.startTimeSec }.thenBy { it.midiPitch })
        val styleCleaned = if (config.playingStyle == PlayingStyle.STRUMMING) {
            pruneStrumClusterNoise(timeSorted)
        } else {
            timeSorted
        }

        return enforcePolyphonyLimit(styleCleaned, maxVoices = stringCount)
    }

    private fun suppressOpenStringResonance(
        notes: List<RawNoteEvent>,
        openPitches: Set<Int>
    ): List<RawNoteEvent> {
        val queries = mutableListOf<Int>()
        for ((index, note) in notes.withIndex()) {
            if (note.midiPitch !in openPitches || note.confidence >= 0.45f) continue
            if (note.isOnsetAnchored && effectiveStrength(note) >= 0.38f) continue
            queries += index
        }
        if (queries.isEmpty()) return notes
        val sustains = notes.filterTo(mutableListOf()) { it.confidence >= 0.55f }
        if (sustains.isEmpty()) return notes
        queries.sortWith { a, b -> notes[a].startTimeSec.compareTo(notes[b].startTimeSec) }
        sustains.sortWith { a, b -> a.startTimeSec.compareTo(b.startTimeSec) }

        // A query excludes only its own pitch. Keep the latest two ends at distinct
        // pitches. An expired maximum cannot hide a still-active shorter sustain.
        var longest: RawNoteEvent? = null
        var second: RawNoteEvent? = null
        var cursor = 0
        val masked = BooleanArray(notes.size)
        for (index in queries) {
            val note = notes[index]
            // Preserve the addition and strict boundary even at floating-point ties.
            while (cursor < sustains.size && sustains[cursor].startTimeSec + 0.05 < note.startTimeSec) {
                val sustain = sustains[cursor++]
                if (longest == null || sustain.endTimeSec > longest.endTimeSec) {
                    if (sustain.midiPitch != longest?.midiPitch) second = longest
                    longest = sustain
                } else if (sustain.midiPitch != longest.midiPitch &&
                    (second == null || sustain.endTimeSec > second.endTimeSec)
                ) {
                    second = sustain
                }
            }
            val other = if (longest?.midiPitch == note.midiPitch) second else longest
            masked[index] = other != null && note.startTimeSec < other.endTimeSec
        }
        return notes.filterIndexed { index, _ -> !masked[index] }
    }

    // Both suppression passes preserve pitch/start order, including equal onsets.
    private fun mergeFragments(notes: List<RawNoteEvent>, gapThreshold: Double): List<RawNoteEvent> {
        val merged = mutableListOf<RawNoteEvent>()
        var i = 0
        while (i < notes.size) {
            val head = notes[i++]
            var end = head.endTimeSec
            var confidence = head.confidence
            var ids: MutableList<Int>? = null
            while (i < notes.size && notes[i].midiPitch == head.midiPitch) {
                val next = notes[i]
                val gap = next.startTimeSec - end
                val shouldMerge = if (!next.isOnsetAnchored) {
                    gap < 0.220
                } else {
                    gap < gapThreshold && (effectiveStrength(next) < 0.52f || next.confidence < 0.42f)
                }
                if (!shouldMerge) break
                if (ids == null) ids = head.sourceIds.toMutableList()
                ids.addAll(next.sourceIds)
                end = max(end, next.endTimeSec)
                confidence = max(confidence, next.confidence)
                i++
            }
            merged += if (ids == null) head else head.copy(
                endTimeSec = end,
                confidence = confidence,
                sourceIds = ids
            )
        }
        return merged
    }

    private fun isHarmonicGhost(
        base: RawNoteEvent,
        cand: RawNoteEvent,
        interval: Int,
        octaveKeepStrength: Float
    ): Boolean {
        val strength = effectiveStrength(cand)
        val inWindow = abs(cand.startTimeSec - base.startTimeSec) <= onsetWindowSec ||
            (cand.startTimeSec >= base.startTimeSec && cand.startTimeSec <= base.endTimeSec &&
                (!cand.isOnsetAnchored || strength < 0.40f))
        if (!inWindow) return false

        if (interval <= 24) {
            val keepAsChordTone = cand.isOnsetAnchored && strength >= octaveKeepStrength &&
                cand.confidence >= 0.43f && cand.confidence >= base.confidence * 0.60f
            return !keepAsChordTone && cand.confidence < base.confidence * 0.90f
        }
        val keepAsStrongUpper = strength >= 0.72f && cand.confidence >= base.confidence * 0.80f
        return !keepAsStrongUpper
    }

    private fun pruneStrumClusterNoise(sorted: List<RawNoteEvent>): List<RawNoteEvent> {
        if (sorted.size < 3) return sorted
        val dropped = BooleanArray(sorted.size)
        var i = 0
        while (i < sorted.size) {
            val anchorStart = sorted[i].startTimeSec
            var j = i + 1
            while (j < sorted.size && sorted[j].startTimeSec - anchorStart <= 0.045) {
                j++
            }
            if (j - i >= 3) {
                for (k in i until j) {
                    val n = sorted[k]
                    if (n.confidence < 0.30f && (n.endTimeSec - n.startTimeSec) < 0.120) {
                        dropped[k] = true
                    }
                }
            }
            i = j
        }
        return sorted.filterIndexed { idx, _ -> !dropped[idx] }
    }

    private fun enforcePolyphonyLimit(
        sorted: List<RawNoteEvent>,
        maxVoices: Int
    ): List<RawNoteEvent> {
        val dropped = BooleanArray(sorted.size)
        val activeIndices = mutableListOf<Int>()
        var nextCandidate = 0
        for (i in sorted.indices) {
            if (dropped[i]) continue
            val probeTime = sorted[i].startTimeSec + 0.015
            while (nextCandidate < sorted.size && sorted[nextCandidate].startTimeSec <= probeTime) {
                activeIndices += nextCandidate
                nextCandidate++
            }

            activeIndices.removeAll { index ->
                dropped[index] || sorted[index].endTimeSec <= probeTime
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
