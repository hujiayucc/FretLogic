package com.hujiayucc.fretlogic.core.transcribe.postprocess

import com.hujiayucc.fretlogic.core.transcribe.api.GuitarNoteCleaner
import com.hujiayucc.fretlogic.core.transcribe.api.PlayingStyle
import com.hujiayucc.fretlogic.core.transcribe.api.RawNoteEvent
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionConfig
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class DefaultGuitarNoteCleaner : GuitarNoteCleaner {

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
        val primaryHarmonics = setOf(12, 19, 24)
        val upperHarmonics = setOf(28, 31, 36)

        val suppressed = BooleanArray(filtered.size)
        for (i in filtered.indices) {
            if (suppressed[i]) continue
            val base = filtered[i]
            for (j in (i + 1) until filtered.size) {
                if (suppressed[j]) continue
                val cand = filtered[j]
                val diff = cand.midiPitch - base.midiPitch
                if (diff <= 0) continue
                if (diff > 36) break
                if (diff !in primaryHarmonics && diff !in upperHarmonics) continue

                val candStrength = effectiveStrength(cand)
                val inWindow = abs(cand.startTimeSec - base.startTimeSec) <= 0.038 ||
                    (cand.startTimeSec >= base.startTimeSec &&
                        cand.startTimeSec <= base.endTimeSec &&
                        (!cand.isOnsetAnchored || candStrength < 0.40f))
                if (!inWindow) continue

                if (diff in primaryHarmonics) {
                    val keepAsChordTone = cand.isOnsetAnchored &&
                        candStrength >= octaveKeepStrength &&
                        cand.confidence >= 0.43f &&
                        cand.confidence >= base.confidence * 0.60f
                    if (!keepAsChordTone && cand.confidence < base.confidence * 0.90f) {
                        suppressed[j] = true
                    }
                } else {
                    val keepAsStrongUpper = candStrength >= 0.72f &&
                        cand.confidence >= base.confidence * 0.80f
                    if (!keepAsStrongUpper) {
                        suppressed[j] = true
                    }
                }
            }
        }
        val deHarmonic = filtered.filterIndexed { idx, _ -> !suppressed[idx] }

        // Open-string sympathetic resonance suppression
        val openPitches = config.tuningMidi.mapTo(hashSetOf()) { it + config.capoFret }
        val deResonated = deHarmonic.filter { n ->
            if (n.midiPitch !in openPitches) return@filter true
            val str = effectiveStrength(n)
            if ((n.isOnsetAnchored && str >= 0.38f) || n.confidence >= 0.45f) return@filter true
            val maskedBySustain = deHarmonic.any { m ->
                m.midiPitch != n.midiPitch &&
                    m.confidence >= 0.55f &&
                    m.startTimeSec + 0.05 < n.startTimeSec &&
                    n.startTimeSec < m.endTimeSec
            }
            !maskedBySustain
        }

        // Onset-aware same-pitch fragment merge
        val gapThreshold = if (config.playingStyle == PlayingStyle.STRUMMING) 0.060 else 0.045
        val merged = mutableListOf<RawNoteEvent>()
        deResonated.groupBy { it.midiPitch }.values.forEach { pitchGroup ->
            val sorted = pitchGroup.sortedBy { it.startTimeSec }
            var cur = sorted.first()
            for (i in 1 until sorted.size) {
                val next = sorted[i]
                val gap = next.startTimeSec - cur.endTimeSec
                val nextStrength = effectiveStrength(next)
                val shouldMerge = if (!next.isOnsetAnchored) {
                    gap < 0.220
                } else {
                    gap < gapThreshold && (nextStrength < 0.52f || next.confidence < 0.42f)
                }
                if (shouldMerge) {
                    cur = cur.copy(
                        endTimeSec = max(cur.endTimeSec, next.endTimeSec),
                        confidence = max(cur.confidence, next.confidence),
                        sourceIds = cur.sourceIds + next.sourceIds
                    )
                } else {
                    merged += cur
                    cur = next
                }
            }
            merged += cur
        }

        val timeSorted = merged.sortedWith(compareBy<RawNoteEvent> { it.startTimeSec }.thenBy { it.midiPitch })
        val styleCleaned = if (config.playingStyle == PlayingStyle.STRUMMING) {
            pruneStrumClusterNoise(timeSorted)
        } else {
            timeSorted
        }

        return enforcePolyphonyLimit(styleCleaned, maxVoices = stringCount)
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
