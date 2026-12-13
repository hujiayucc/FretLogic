package com.hujiayucc.fretlogic.core.theory.codec

import kotlin.math.abs
import kotlin.math.roundToInt

internal fun assignMeasureOnsets(
    measureIndex: Int,
    columns: List<List<RawNote>>,
    hint: TablatureMeasureHint?,
    beatsPerBar: Float,
    ticksPerBeat: Int,
    measureTicks: Int
): List<TablatureScoreEvent> {
    if (columns.isEmpty()) return emptyList()
    if (hint != null && (hint.stems.isNotEmpty() || hint.wholeNoteX != null)) {
        val rhythmTicks = assignRhythmicTicks(columns, hint, beatsPerBar, ticksPerBeat, measureTicks)
        if (rhythmTicks != null) {
            return columns.mapIndexed { index, column ->
                TablatureScoreEvent(
                    measure = measureIndex + 1,
                    startTick = rhythmTicks[index],
                    durationTicks = 1,
                    art = "PICK",
                    notes = column.map { TablatureNoteEvent(it.stringNumber, it.fret, it.art) }
                )
            }
        }
    }
    var nextTick = 0
    return columns.mapIndexed { index, column ->
        val first = column.first()
        // A lone sustained note at the start of the bar can be indented by the notation.
        val sustainedOnDownbeat = columns.size == 1 && first.art == "VIBRATO" &&
            first.tick <= 1
        val tick = if (sustainedOnDownbeat) 0 else
            first.tick.coerceIn(nextTick, measureTicks - columns.size + index)
        nextTick = tick + 1
        TablatureScoreEvent(measureIndex + 1, tick, 1, "PICK", column.map {
            TablatureNoteEvent(it.stringNumber, it.fret, it.art)
        })
    }
}

private fun assignRhythmicTicks(
    columns: List<List<RawNote>>,
    hint: TablatureMeasureHint,
    beatsPerBar: Float,
    ticksPerBeat: Int,
    measureTicks: Int
): IntArray? {
    val spacing = columns.first().first().lineSpacing
    val colXs = columns.map { col -> col.map { it.x }.average().toFloat() }
    // Whole-note only measure (e.g. M8, M16, M20)
    if (hint.stems.isEmpty() && hint.wholeNoteX != null) {
        if (columns.size == 1) return intArrayOf(0)
        if (columns.size == 2 && colXs[0] < hint.wholeNoteX) {
            // Grace note before a whole note (e.g. M16: 9 H (10), M20: 5 H (7))
            return intArrayOf(0, 1.coerceAtMost(measureTicks - 1))
        }
        return null
    }

    // Match each stem to its closest column within 0.85 * spacing (1-to-1 greedy by distance)
    val stems = hint.stems.sortedBy { it.x }
    val colToStem = arrayOfNulls<TablatureStemHint>(columns.size)
    val usedStems = BooleanArray(stems.size)
    val candidates = mutableListOf<Triple<Float, Int, Int>>()
    for (cIdx in columns.indices) {
        for (sIdx in stems.indices) {
            val dist = abs(colXs[cIdx] - stems[sIdx].x)
            if (dist <= spacing * 0.90f) {
                candidates += Triple(dist, cIdx, sIdx)
            }
        }
    }
    candidates.sortBy { it.first }
    for ((_, cIdx, sIdx) in candidates) {
        if (colToStem[cIdx] == null && !usedStems[sIdx]) {
            colToStem[cIdx] = stems[sIdx]
            usedStems[sIdx] = true
        }
    }

    // Require at least half of columns (or all non-grace columns) to match stems
    val matchedCount = colToStem.count { it != null }
    if (matchedCount == 0 || matchedCount * 2 < columns.size) return null

    // Unmatched columns are either grace notes (before a matched column) or whole/sustained notes
    val isGrace = BooleanArray(columns.size)
    val colBeats = FloatArray(columns.size)
    for (i in columns.indices) {
        val stem = colToStem[i]
        if (stem != null) {
            colBeats[i] = stem.beats
        } else if (i + 1 < columns.size && colToStem[i + 1] != null) {
            isGrace[i] = true
            colBeats[i] = 0f
        } else if (hint.wholeNoteX != null && abs(colXs[i] - hint.wholeNoteX) <= spacing * 1.1f) {
            colBeats[i] = (beatsPerBar - hint.openingRestBeats).coerceAtLeast(1f)
        } else {
            // Unmatched normal column: estimate from adjacent stem or default 0.25 beat
            colBeats[i] = colToStem.filterNotNull().firstOrNull()?.beats ?: 0.25f
        }
    }

    val activeRests = hint.rests.filter { rest ->
        colXs.none { cx -> abs(cx - rest.x) <= spacing * 0.55f }
    }.sortedBy { it.x }

    if (activeRests.isEmpty()) {
        val rawBeatSum = hint.openingRestBeats + colBeats.sum()
        if (rawBeatSum <= 0.1f) return null
        // Scale gently if stem duration sum deviates from beatsPerBar (keeps exact proportions when accurate)
        val scale = if (abs(rawBeatSum - beatsPerBar) <= 0.35f) beatsPerBar / rawBeatSum else {
            if (rawBeatSum in (beatsPerBar * 0.55f)..(beatsPerBar * 1.45f)) beatsPerBar / rawBeatSum else return null
        }

        val startTicks = IntArray(columns.size)
        var beatCursor = hint.openingRestBeats * scale
        var minNextTick = 0
        var i = 0
        while (i < columns.size) {
            if (isGrace[i]) {
                val graceTick = (beatCursor * ticksPerBeat).roundToInt().coerceIn(minNextTick, measureTicks - columns.size + i)
                startTicks[i] = graceTick
                minNextTick = graceTick + 1
                val mainTick = (beatCursor * ticksPerBeat).roundToInt().coerceAtLeast(minNextTick)
                if (i + 1 < columns.size) {
                    startTicks[i + 1] = mainTick.coerceAtMost(measureTicks - columns.size + i + 1)
                    minNextTick = startTicks[i + 1] + 1
                    beatCursor += colBeats[i + 1] * scale
                    i += 2
                    continue
                }
            } else {
                val t = (beatCursor * ticksPerBeat).roundToInt().coerceIn(minNextTick, measureTicks - columns.size + i)
                startTicks[i] = t
                minNextTick = t + 1
                beatCursor += colBeats[i] * scale
            }
            i++
        }
        return startTicks
    }

    data class TimelineSlot(val x: Float, val isRest: Boolean, val colIndex: Int, val beats: Float)
    val timeline = (
        columns.indices.map { idx -> TimelineSlot(colXs[idx], isRest = false, colIndex = idx, beats = colBeats[idx]) } +
            activeRests.map { rest -> TimelineSlot(rest.x, isRest = true, colIndex = -1, beats = rest.beats) }
        ).sortedBy { it.x }.toMutableList()

    var rawBeatSum = hint.openingRestBeats + timeline.sumOf { it.beats.toDouble() }.toFloat()
    if (timeline.lastOrNull()?.isRest == true && rawBeatSum < beatsPerBar * 0.85f) {
        val lastIdx = timeline.lastIndex
        val remaining = (beatsPerBar - (rawBeatSum - timeline[lastIdx].beats)).coerceAtLeast(timeline[lastIdx].beats)
        timeline[lastIdx] = timeline[lastIdx].copy(beats = remaining)
        rawBeatSum = hint.openingRestBeats + timeline.sumOf { it.beats.toDouble() }.toFloat()
    }
    if (rawBeatSum <= 0.1f || rawBeatSum !in (beatsPerBar * 0.55f)..(beatsPerBar * 1.45f)) return null
    val scale = beatsPerBar / rawBeatSum

    val startTicks = IntArray(columns.size)
    var beatCursor = hint.openingRestBeats * scale
    var minNextTick = 0
    var tIdx = 0
    while (tIdx < timeline.size) {
        val slot = timeline[tIdx]
        if (slot.isRest) {
            beatCursor += slot.beats * scale
            tIdx++
            continue
        }
        val colIdx = slot.colIndex
        if (isGrace[colIdx]) {
            val graceTick = (beatCursor * ticksPerBeat).roundToInt().coerceIn(minNextTick, measureTicks - columns.size + colIdx)
            startTicks[colIdx] = graceTick
            minNextTick = graceTick + 1
            val nextSlot = timeline.getOrNull(tIdx + 1)
            if (nextSlot != null && !nextSlot.isRest) {
                val mainTick = (beatCursor * ticksPerBeat).roundToInt().coerceAtLeast(minNextTick)
                startTicks[nextSlot.colIndex] = mainTick.coerceAtMost(measureTicks - columns.size + nextSlot.colIndex)
                minNextTick = startTicks[nextSlot.colIndex] + 1
                beatCursor += nextSlot.beats * scale
                tIdx += 2
                continue
            }
        } else {
            val t = (beatCursor * ticksPerBeat).roundToInt().coerceIn(minNextTick, measureTicks - columns.size + colIdx)
            startTicks[colIdx] = t
            minNextTick = t + 1
            beatCursor += slot.beats * scale
        }
        tIdx++
    }
    return startTicks
}
