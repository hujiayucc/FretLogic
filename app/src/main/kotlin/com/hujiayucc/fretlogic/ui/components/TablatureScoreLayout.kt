package com.hujiayucc.fretlogic.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.core.theory.codec.TablatureChordMark
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationMarkKind
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationTuplet
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationScoreMark
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import kotlin.math.roundToInt

private val sweepArts = setOf("STRUM_DOWN", "STRUM_UP", "ARP_ROLL", "ARP_DOWN")

internal enum class SweepArrowDirection { UP, DOWN }

internal data class ConnectedSweepSpan(
    val art: String,
    val direction: SweepArrowDirection,
    val wavy: Boolean,
    val topString: Int,
    val bottomString: Int,
    val stringNumbers: Set<Int>
)

internal fun effectiveSweepArt(event: TablatureScoreEvent, note: TablatureNoteEvent): String =
    if (note.art == "PICK" && event.art in sweepArts) event.art else note.art

internal fun connectedSweepSpans(event: TablatureScoreEvent): List<ConnectedSweepSpan> {
    if (event.notes.size < 2) return emptyList()
    return event.notes
        .groupBy { effectiveSweepArt(event, it) }
        .entries
        .mapNotNull { (art, groupedNotes) ->
            if (art !in sweepArts || groupedNotes.size < 2) return@mapNotNull null
            val strings = groupedNotes.mapTo(hashSetOf()) { it.stringNumber }
            val topString = strings.min()
            val bottomString = strings.max()
            if (topString == bottomString) return@mapNotNull null
            val direction = if (art == "STRUM_DOWN" || art == "ARP_ROLL") {
                SweepArrowDirection.UP
            } else {
                SweepArrowDirection.DOWN
            }
            ConnectedSweepSpan(
                art = art,
                direction = direction,
                wavy = art == "ARP_ROLL" || art == "ARP_DOWN",
                topString = topString,
                bottomString = bottomString,
                stringNumbers = strings
            )
        }
        .sortedWith(compareBy<ConnectedSweepSpan> { it.topString }.thenBy { it.bottomString })
}

internal fun assignSweepLanes(spans: List<ConnectedSweepSpan>): List<Pair<ConnectedSweepSpan, Int>> {
    val laneRanges = mutableListOf<MutableList<IntRange>>()
    return spans.map { span ->
        val range = span.topString..span.bottomString
        val laneIndex = laneRanges.indexOfFirst { ranges ->
            ranges.none { existing -> existing.first <= range.last && range.first <= existing.last }
        }
        if (laneIndex >= 0) {
            laneRanges[laneIndex] += range
            span to laneIndex
        } else {
            laneRanges += mutableListOf(range)
            span to laneRanges.lastIndex
        }
    }
}

internal fun techniqueSuffix(art: String): String = when (art) {
    // On six-line TAB, string 6 is at the bottom and string 1 is at the top:
    // down strum (6->1) travels upward (↑) and up strum (1->6) travels downward (↓).
    "STRUM_DOWN" -> "↑"
    "STRUM_UP" -> "↓"
    "ARP_ROLL" -> "↗"
    "ARP_DOWN" -> "↘"
    "HAMMER" -> "h"
    "PULL" -> "p"
    "TAP" -> "t"
    "SLIDE", "SLIDE_OUT" -> "/"
    "BEND_UP", "BEND_HALF_UP", "BEND_QUARTER", "BEND_HOLD_UP" -> "b"
    "BEND_UP_REL", "PREBEND_REL" -> "br"
    "VIB_BEND_TAIL" -> "b~"
    "PALM_MUTE" -> "pm"
    "VIBRATO" -> "~"
    "TRILL" -> "tr"
    "LET_RING" -> "lr"
    else -> ""
}

internal fun TablatureNoteEvent.displayLabel(
    effectiveArt: String = art,
    suppressSweepSuffix: Boolean = false
): String {
    val resolvedArt = if (suppressSweepSuffix && effectiveArt in sweepArts) "PICK" else effectiveArt
    return if (chordReference) {
        when (resolvedArt) {
            "SLIDE_IN" -> "/X"
            "HARMONIC" -> "<X>"
            "TIE" -> "(X)"
            else -> "X" + techniqueSuffix(resolvedArt)
        }
    } else when (resolvedArt) {
        "SLIDE_IN" -> "/$fret"
        "DEAD_NOTE" -> "X"
        "HARMONIC" -> "<$fret>"
        else -> (fret.toString() + techniqueSuffix(resolvedArt)).let { if (resolvedArt == "TIE") "($it)" else it }
    }
}

internal fun DrawScope.drawConnectedSweepArrow(
    arrowX: Float,
    topY: Float,
    bottomY: Float,
    direction: SweepArrowDirection,
    wavy: Boolean,
    color: Color,
    scaleFactor: Float,
    headPath: Path,
    wavePath: Path
) {
    val strokeWidth = 1.6.dp.toPx() * scaleFactor
    val headLength = 5.5.dp.toPx() * scaleFactor
    val headHalfWidth = 3.3.dp.toPx() * scaleFactor
    val shaftTopY: Float
    val shaftBottomY: Float
    headPath.reset()
    if (direction == SweepArrowDirection.UP) {
        shaftTopY = topY + headLength * 0.72f
        shaftBottomY = bottomY
        headPath.moveTo(arrowX, topY)
        headPath.lineTo(arrowX - headHalfWidth, topY + headLength)
        headPath.lineTo(arrowX + headHalfWidth, topY + headLength)
        headPath.close()
    } else {
        shaftTopY = topY
        shaftBottomY = bottomY - headLength * 0.72f
        headPath.moveTo(arrowX, bottomY)
        headPath.lineTo(arrowX - headHalfWidth, bottomY - headLength)
        headPath.lineTo(arrowX + headHalfWidth, bottomY - headLength)
        headPath.close()
    }
    if (shaftBottomY > shaftTopY) {
        if (wavy) {
            val halfWave = (3.6.dp.toPx() * scaleFactor).coerceAtLeast(2f)
            val amplitude = 2.0.dp.toPx() * scaleFactor
            wavePath.reset()
            wavePath.moveTo(arrowX, shaftTopY)
            var y = shaftTopY
            var sign = 1f
            while (y < shaftBottomY) {
                val nextY = minOf(y + halfWave, shaftBottomY)
                val segFraction = (nextY - y) / halfWave
                val midY = (y + nextY) / 2f
                wavePath.quadraticTo(arrowX + sign * amplitude * segFraction, midY, arrowX, nextY)
                y = nextY
                sign = -sign
            }
            drawPath(
                path = wavePath,
                color = color,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        } else {
            drawLine(
                color = color,
                start = Offset(arrowX, shaftTopY),
                end = Offset(arrowX, shaftBottomY),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round
            )
        }
    }
    drawPath(path = headPath, color = color)
}

internal class PrintedMeasure(
    val number: Int,
    val events: List<TablatureScoreEvent>,
    val numberedNotationColumns: Map<Int, List<NumberedNotationGlyph>>,
    val numberedNotationTuplets: List<NumberedNotationTuplet>,
    val numberedNotationMarks: List<NumberedNotationScoreMark>,
    val chordMarks: List<TablatureChordMark>,
    val ticks: FloatArray,
    val displayTicks: FloatArray,
    val width: Float,
    val activeOnsets: List<Int>,
    val leftHalfs: FloatArray,
    val rightHalfs: FloatArray
)

internal fun buildInterpolatedTicks(
    measureTicks: Int,
    width: Float,
    displayTicks: FloatArray
): FloatArray {
    val anchors = buildList {
        for (t in 0 until measureTicks) {
            val pos = displayTicks[t]
            if (!pos.isNaN()) add(t to pos)
        }
    }
    if (anchors.isEmpty()) {
        return FloatArray(measureTicks) { tick -> (tick + 0.5f) * width / measureTicks }
    }
    return FloatArray(measureTicks) { tick ->
        val exact = displayTicks[tick]
        if (!exact.isNaN()) {
            exact
        } else {
            val prev = anchors.lastOrNull { it.first < tick }
            val next = anchors.firstOrNull { it.first > tick }
            when {
                prev == null && next != null -> {
                    val ratio = (tick + 0.5f) / (next.first + 0.5f)
                    (next.second * ratio).coerceIn(0f, next.second)
                }
                prev != null && next == null -> {
                    val spanTicks = (measureTicks - prev.first).coerceAtLeast(1)
                    val ratio = (tick - prev.first).toFloat() / spanTicks
                    prev.second + (width - prev.second) * ratio
                }
                prev != null && next != null -> {
                    val ratio = (tick - prev.first).toFloat() / (next.first - prev.first)
                    prev.second + (next.second - prev.second) * ratio
                }
                else -> (tick + 0.5f) * width / measureTicks
            }
        }
    }
}

internal fun justifyMeasureRow(
    rowMeasures: List<PrintedMeasure>,
    availableWidth: Float,
    measureTicks: Int,
    outerPadPx: Float,
    columnGapPx: Float
): List<PrintedMeasure> {
    val compactRowWidth = rowMeasures.sumOf { it.width.toDouble() }.toFloat()
    if (rowMeasures.isEmpty() || compactRowWidth >= availableWidth) return rowMeasures

    val scale = availableWidth / compactRowWidth.coerceAtLeast(1f)
    var usedWidth = 0f
    return rowMeasures.mapIndexed { idx, measure ->
        val expandedWidth = if (idx == rowMeasures.lastIndex) {
            (availableWidth - usedWidth).coerceAtLeast(measure.width)
        } else {
            (measure.width * scale).also { usedWidth += it }
        }
        val onsets = measure.activeOnsets
        if (onsets.isEmpty()) {
            return@mapIndexed PrintedMeasure(
                number = measure.number,
                events = measure.events,
                numberedNotationColumns = measure.numberedNotationColumns,
                numberedNotationTuplets = measure.numberedNotationTuplets,
                numberedNotationMarks = measure.numberedNotationMarks,
                chordMarks = measure.chordMarks,
                ticks = FloatArray(measureTicks) { t -> (t + 0.5f) * expandedWidth / measureTicks },
                displayTicks = measure.displayTicks.copyOf(),
                width = expandedWidth,
                activeOnsets = emptyList(),
                leftHalfs = measure.leftHalfs,
                rightHalfs = measure.rightHalfs
            )
        }

        val firstOnset = onsets.first()
        val lastOnset = onsets.last()
        val firstAnchor = outerPadPx + measure.leftHalfs[firstOnset]
        val rightLimit = (expandedWidth - outerPadPx - measure.rightHalfs[lastOnset]).coerceAtLeast(firstAnchor)
        val anchorOrigin = if (firstOnset == 0) firstAnchor else outerPadPx + measure.leftHalfs[0].coerceAtLeast(11f)
        val timelineSpan = (expandedWidth - outerPadPx - anchorOrigin).coerceAtLeast(1f)
        val centers = FloatArray(onsets.size) { i ->
            val t = onsets[i]
            if (i == 0 && t == 0) firstAnchor else anchorOrigin + (t.toFloat() / measureTicks) * timelineSpan
        }
        for (i in onsets.indices) {
            val t = onsets[i]
            val minX = if (i == 0) {
                outerPadPx + measure.leftHalfs[t]
            } else {
                val prevT = onsets[i - 1]
                centers[i - 1] + measure.rightHalfs[prevT] + columnGapPx + measure.leftHalfs[t]
            }
            if (centers[i] < minX) centers[i] = minX
        }
        if (centers.last() > rightLimit) centers[centers.lastIndex] = rightLimit
        for (i in onsets.lastIndex - 1 downTo 0) {
            val t = onsets[i]
            val nextT = onsets[i + 1]
            val maxX = centers[i + 1] - (measure.leftHalfs[nextT] + columnGapPx + measure.rightHalfs[t])
            if (centers[i] > maxX) centers[i] = maxX
        }

        val updatedDisplayTicks = FloatArray(measureTicks) { Float.NaN }
        onsets.forEachIndexed { idxInMeasure, tick ->
            updatedDisplayTicks[tick] = centers[idxInMeasure]
        }
        val updatedTicks = buildInterpolatedTicks(measureTicks, expandedWidth, updatedDisplayTicks)
        PrintedMeasure(
            number = measure.number,
            events = measure.events,
            numberedNotationColumns = measure.numberedNotationColumns,
            numberedNotationTuplets = measure.numberedNotationTuplets,
            numberedNotationMarks = measure.numberedNotationMarks,
            chordMarks = measure.chordMarks,
            ticks = updatedTicks,
            displayTicks = updatedDisplayTicks,
            width = expandedWidth,
            activeOnsets = onsets,
            leftHalfs = measure.leftHalfs,
            rightHalfs = measure.rightHalfs
        )
    }
}

internal fun TablatureChordMark.displayLabel(): String = chordSymbol

internal fun durationFlagCount(durationTicks: Int, ticksPerBeat: Int): Int = when {
    durationTicks * 8 <= ticksPerBeat -> 3
    durationTicks * 4 <= ticksPerBeat -> 2
    durationTicks * 2 <= ticksPerBeat -> 1
    else -> 0
}

private fun durationFraction(durationTicks: Int, ticksPerBeat: Int): String {
    var numerator = durationTicks
    var denominator = ticksPerBeat * 4
    var left = numerator
    var right = denominator
    while (right != 0) {
        val remainder = left % right
        left = right
        right = remainder
    }
    val divisor = left.coerceAtLeast(1)
    numerator /= divisor
    denominator /= divisor
    return "$numerator/$denominator"
}

enum class TablatureNotationMode { TAB, NUMBERED_NOTATION, RHYTHM }

internal fun mapBarTapToTimelineX(localX: Float, contentWidth: Float, barWidth: Float): Float =
    localX.coerceIn(0f, contentWidth.coerceAtLeast(0f)) / contentWidth.coerceAtLeast(1f) * barWidth

internal fun mapContentXToTick(
    contentX: Float,
    barWidth: Float,
    displayTicks: FloatArray,
    measureTicks: Int
): Int {
    val totalTicks = measureTicks.coerceAtLeast(1)
    val clampedX = contentX.coerceIn(0f, barWidth.coerceAtLeast(0f))
    val onsets = buildList {
        for (tick in 0 until minOf(totalTicks, displayTicks.size)) {
            val pos = displayTicks[tick]
            if (!pos.isNaN()) add(tick to pos)
        }
    }
    if (onsets.isEmpty()) {
        return (clampedX / barWidth.coerceAtLeast(1f) * totalTicks).toInt().coerceIn(0, totalTicks - 1)
    }
    val (firstTick, firstX) = onsets.first()
    if (clampedX <= firstX) {
        if (firstTick == 0) return 0
        return (clampedX / firstX.coerceAtLeast(1f) * firstTick).roundToInt().coerceIn(0, firstTick)
    }
    for (index in 0 until onsets.lastIndex) {
        val (leftTick, leftX) = onsets[index]
        val (rightTick, rightX) = onsets[index + 1]
        if (clampedX <= rightX) {
            if (rightTick - leftTick <= 1) {
                return if (clampedX - leftX <= rightX - clampedX) leftTick else rightTick
            }
            val ratio = (clampedX - leftX) / (rightX - leftX).coerceAtLeast(1f)
            return (leftTick + ratio * (rightTick - leftTick)).roundToInt().coerceIn(leftTick, rightTick)
        }
    }
    val (lastTick, lastX) = onsets.last()
    if (lastTick >= totalTicks - 1) return totalTicks - 1
    val ratio = (clampedX - lastX) / (barWidth - lastX).coerceAtLeast(1f)
    return (lastTick + ratio * (totalTicks - 1 - lastTick)).roundToInt().coerceIn(lastTick, totalTicks - 1)
}

internal fun eventRhythmLabel(event: TablatureScoreEvent, ticksPerBeat: Int): String =
    event.notes.map { note ->
        durationFraction(note.durationTicks ?: event.durationTicks, ticksPerBeat)
    }.distinct().joinToString(" · ")

internal fun NumberedNotationScoreMark.displayLabel(): String = when (kind) {
    NumberedNotationMarkKind.REPEAT_START -> "||:"
    NumberedNotationMarkKind.REPEAT_END -> ":||"
    NumberedNotationMarkKind.FIRST_ENDING -> "1."
    NumberedNotationMarkKind.SECOND_ENDING -> "2."
    NumberedNotationMarkKind.FINAL_BARLINE -> "│┃"
    NumberedNotationMarkKind.DC -> "D.C."
    NumberedNotationMarkKind.DS -> "D.S."
    NumberedNotationMarkKind.SEGNO -> "𝄋"
    NumberedNotationMarkKind.FINE -> "Fine"
    NumberedNotationMarkKind.CODA -> "⊕"
    NumberedNotationMarkKind.TO_CODA -> "To ⊕"
    NumberedNotationMarkKind.DYNAMIC_PP -> "pp"
    NumberedNotationMarkKind.DYNAMIC_P -> "p"
    NumberedNotationMarkKind.DYNAMIC_MP -> "mp"
    NumberedNotationMarkKind.DYNAMIC_MF -> "mf"
    NumberedNotationMarkKind.DYNAMIC_F -> "f"
    NumberedNotationMarkKind.DYNAMIC_FF -> "ff"
    NumberedNotationMarkKind.SFZ -> "sfz"
    NumberedNotationMarkKind.CRESCENDO -> "<"
    NumberedNotationMarkKind.DIMINUENDO -> ">"
    NumberedNotationMarkKind.TEMPO -> "♩=${value.ifEmpty { "?" }}"
    NumberedNotationMarkKind.RITARDANDO -> "rit."
    NumberedNotationMarkKind.ACCELERANDO -> "accel."
    NumberedNotationMarkKind.A_TEMPO -> "a tempo"
    NumberedNotationMarkKind.FERMATA -> "𝄐"
    NumberedNotationMarkKind.BREATH -> "∨"
    NumberedNotationMarkKind.ACCENT -> "＞"
    NumberedNotationMarkKind.STACCATO -> "▼"
    NumberedNotationMarkKind.TENUTO -> "—"
    NumberedNotationMarkKind.UPPER_MORDENT -> "𝆠"
    NumberedNotationMarkKind.LOWER_MORDENT -> "𝆡"
    NumberedNotationMarkKind.TURN -> "∽"
    NumberedNotationMarkKind.GRACE_BEFORE -> "♪ →"
    NumberedNotationMarkKind.GRACE_AFTER -> "← ♪"
    NumberedNotationMarkKind.SLUR_START -> "⌒ →"
    NumberedNotationMarkKind.SLUR_END -> "← ⌒"
}

/** Fit complete measures within the viewport, always breaking at a source system or page end. */
internal fun tablatureRows(measureWidths: List<Float>, systemEndMeasures: List<Int>, availableWidth: Float): List<IntRange> {
    val ends = systemEndMeasures.toHashSet()
    return buildList {
        var first = 0
        var used = 0f
        for ((index, width) in measureWidths.withIndex()) {
            // The zero-based index is also the one-based number of the preceding measure.
            if (index > first && (index in ends || used + width > availableWidth)) {
                add(first until index)
                first = index
                used = 0f
            }
            used += width
        }
        if (first < measureWidths.size) add(first..measureWidths.lastIndex)
    }
}
