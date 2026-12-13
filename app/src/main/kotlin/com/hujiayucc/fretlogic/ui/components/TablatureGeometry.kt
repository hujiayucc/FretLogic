package com.hujiayucc.fretlogic.ui.components

import com.hujiayucc.fretlogic.core.theory.codec.TablatureTechnique.*
import kotlin.math.abs

internal data class TabGlyphSize(val width: Float, val height: Float)
internal data class TabMetrics(
    val dp: Float, val noteHeight: Float, val headerHeight: Float,
    val labels: Map<String, TabGlyphSize>, val minGap: Float
) {
    val markHeight = maxOf(10f * dp, labels.values.maxOfOrNull { it.height } ?: 0f)
    fun width(mark: TabAnnotation) = labels[mark.label]?.width ?: 0f
    fun bendWidth(mark: TabAnnotation) = maxOf(24f * dp, width(mark) + 6f * dp) +
        if (mark.technique in setOf(PREBEND_REL, BEND_UP_REL, BEND_HOLD_UP)) 14f * dp else 0f

    /** Horizontal reservation before wrapping. Includes a full letter on the incoming half of a split arc. */
    fun reserve(tick: Int, halfInk: Float, annotations: TabAnnotations): Pair<Float, Float> {
        var left = halfInk
        var right = halfInk
        var bends = 0f
        for (mark in annotations.starting[tick].orEmpty()) {
            when (mark.symbol) {
                TabSymbol.IN -> left = maxOf(left, halfInk + 14f * dp)
                TabSymbol.OUT, TabSymbol.ARC, TabSymbol.SLIDE, TabSymbol.LEGATO -> right = maxOf(right, halfInk + 14f * dp)
                TabSymbol.POINT -> {
                    left = maxOf(left, width(mark) / 2f + 3f * dp)
                    right = maxOf(right, width(mark) / 2f + 3f * dp)
                }
                TabSymbol.BEND -> bends += bendWidth(mark)
                TabSymbol.RANGE -> right = maxOf(right, width(mark) + 12f * dp)
                TabSymbol.WAVE -> right = maxOf(right, 18f * dp)
            }
        }
        for (mark in annotations.ending[tick].orEmpty()) {
            if (mark.symbol == TabSymbol.ARC || mark.symbol == TabSymbol.SLIDE || mark.symbol == TabSymbol.LEGATO)
                left = maxOf(left, halfInk + maxOf(16f * dp, width(mark) + 14f * dp))
        }
        return left to maxOf(right, halfInk + bends + 3f * dp)
    }
}

internal data class TabSegment(
    val mark: TabAnnotation, val left: Float, val right: Float,
    val incoming: Boolean, val outgoing: Boolean, val lane: Int = 0
)

/** Split against this row only. Endpoints are inset from actual, already justified text boxes. */
internal fun tabSegment(
    mark: TabAnnotation, first: Int, endExclusive: Int, width: Float, metrics: TabMetrics,
    x: (Int) -> Float, halfInk: (Int, Int) -> Float, bendOffset: Float = 0f,
    endOfValue: (Int) -> Float = { tick -> if (tick + 1 >= endExclusive) width else x(tick + 1) }
): TabSegment? {
    if (mark.last < first || mark.first >= endExclusive) return null
    val incoming = mark.first < first
    val outgoing = mark.last >= endExclusive
    val dp = metrics.dp
    val pad = 2f * dp
    val start = if (incoming) pad else x(mark.first)
    val end = if (outgoing) width - pad else x(mark.last)
    var left = start
    var right = end
    when (mark.symbol) {
        TabSymbol.ARC, TabSymbol.LEGATO, TabSymbol.SLIDE -> {
            if (!incoming) left += halfInk(mark.first, mark.string) + pad
            if (!outgoing) right -= halfInk(mark.last, mark.string) + pad
        }
        TabSymbol.POINT -> {
            left -= metrics.width(mark) / 2
            right += metrics.width(mark) / 2
        }
        TabSymbol.IN -> {
            right = start - halfInk(mark.first, mark.string) - pad
            left = right - 10f * dp
        }
        TabSymbol.OUT -> {
            left = start + halfInk(mark.first, mark.string) + pad
            right = left + 10f * dp
        }
        TabSymbol.BEND -> {
            left = start + halfInk(mark.first, 0) + pad + bendOffset
            right = left + metrics.bendWidth(mark) - pad
        }
        TabSymbol.WAVE, TabSymbol.RANGE -> {
            right = if (outgoing) width - pad else endOfValue(mark.last) - pad
            if (mark.symbol == TabSymbol.RANGE && !incoming) {
                val minWidth = metrics.width(mark) + 9f * dp
                left = minOf(start, width - pad - minWidth).coerceAtLeast(pad)
                right = maxOf(right, left + minWidth)
            }
        }
    }
    left = left.coerceAtLeast(0f)
    right = right.coerceAtMost(width)
    return if (right > left) TabSegment(mark, left, right, incoming, outgoing) else null
}

internal fun assignTabLanes(segments: List<TabSegment>, padding: Float): List<TabSegment> {
    val ends = mutableListOf<Float>()
    return segments.sortedWith(compareBy({ it.left }, { it.right }, { it.mark.string })).map { segment ->
        val lane = ends.indexOfFirst { it + padding <= segment.left }.let { if (it < 0) ends.size else it }
        if (lane == ends.size) ends.add(segment.right) else ends[lane] = segment.right
        segment.copy(lane = lane)
    }
}

internal data class PlacedTabSymbol(val segment: TabSegment, val y: Float)
internal data class TabRowGeometry(
    val headerHeight: Float, val strings: List<Float>, val symbols: List<PlacedTabSymbol>, val noteHeight: Float,
    val minGap: Float
) {
    val top get() = strings.first()
    val bottom get() = strings.last()
    fun stringIndex(y: Float) = strings.indices.minBy { abs(strings[it] - y) }
}

/** Keep arcs close to their strings. Global bands grow upwards, in playing order. */
internal fun placeTabSymbols(segments: List<TabSegment>, metrics: TabMetrics): TabRowGeometry {
    val dp = metrics.dp
    val placed = mutableListOf<PlacedTabSymbol>()
    val local = segments.filter { it.mark.symbol == TabSymbol.ARC || it.mark.symbol == TabSymbol.LEGATO ||
        it.mark.symbol == TabSymbol.POINT }
    val lanes = local.groupBy { it.mark.string }.mapValues { assignTabLanes(it.value, dp * 2f) }
    // A bend from a lower string must not cut through another string's slur, letter or slide.
    // Give it a separate band directly above its own string if its vertical route is obstructed.
    val insetBends = segments.filter { bend ->
        bend.mark.symbol == TabSymbol.BEND && bend.mark.string > 1 && segments.any { other ->
            other.mark.string in 1 until bend.mark.string && other.mark.symbol != TabSymbol.WAVE &&
                other.left < bend.right + 2f * dp && other.right > bend.left - 2f * dp
        }
    }.toSet()
    val bendHeight = metrics.markHeight + 12f * dp
    var y = metrics.headerHeight
    for (symbol in listOf(TabSymbol.RANGE, TabSymbol.WAVE, TabSymbol.BEND)) {
        val group = assignTabLanes(segments.filter { it.mark.symbol == symbol && it !in insetBends }, 3f * dp)
        val count = (group.maxOfOrNull { it.lane } ?: -1) + 1
        val height = when (symbol) {
            TabSymbol.WAVE -> 10f * dp
            TabSymbol.BEND -> bendHeight
            else -> metrics.markHeight + 3f * dp
        }
        for (segment in group) placed += PlacedTabSymbol(segment, y + (segment.lane + 0.5f) * height)
        y += count * height
    }
    val strings = (1..6).map { string ->
        val laneCount = (lanes[string]?.maxOfOrNull { it.lane } ?: -1) + 1
        val above = laneCount * (metrics.markHeight + 2f * dp)
        val bends = insetBends.filter { it.mark.string == string }
        if (bends.isNotEmpty()) {
            val bandTop = y + metrics.noteHeight / 2f + dp
            for (bend in bends) placed += PlacedTabSymbol(bend, bandTop + bendHeight / 2f)
            y += bendHeight
        }
        y += above + if (string == 1) maxOf(dp * 12f, metrics.noteHeight / 2f + 3f * dp)
            else maxOf(metrics.minGap, metrics.noteHeight + 1f * dp)
        for (segment in lanes[string].orEmpty()) {
            val distance = metrics.noteHeight / 2f + (segment.lane + 0.5f) * (metrics.markHeight + 2f * dp)
            placed += PlacedTabSymbol(segment, y - distance)
        }
        y
    }
    for (segment in segments) if (segment.mark.symbol in setOf(TabSymbol.SLIDE, TabSymbol.IN, TabSymbol.OUT)) {
        placed += PlacedTabSymbol(segment, strings[segment.mark.string - 1])
    }
    return TabRowGeometry(metrics.headerHeight, strings, placed, metrics.noteHeight, metrics.minGap)
}

internal fun layoutTabRow(
    bars: List<PrintedMeasure>, ticks: Int, annotations: TabAnnotations, metrics: TabMetrics,
    noteWidths: Map<String, Float>
): TabRowGeometry {
    val first = (bars.first().number - 1) * ticks
    val endExclusive = bars.last().number * ticks
    val offsets = bars.runningFold(0f) { sum, bar -> sum + bar.width }
    val halfWidths = mutableMapOf<Int, FloatArray>()
    for (bar in bars) for (event in bar.events) {
        val swept = connectedSweepSpans(event).flatMapTo(hashSetOf()) { it.stringNumbers }
        val widths = FloatArray(7)
        for (note in event.notes) {
            val label = note.displayLabel(effectiveSweepArt(event, note), note.stringNumber in swept)
            widths[note.stringNumber] = noteWidths.getValue(label) / 2f
            widths[0] = maxOf(widths[0], widths[note.stringNumber])
        }
        halfWidths[(bar.number - 1) * ticks + event.startTick] = widths
    }
    fun x(tick: Int): Float {
        val index = (tick - first) / ticks
        val bar = bars[index]
        return offsets[index] + bar.ticks[tick % ticks]
    }
    val bendOffsets = mutableMapOf<Int, Float>()
    val segments = annotations.inRow(bars.first().number, bars.last().number).mapNotNull { mark ->
        val offset = bendOffsets[mark.first] ?: 0f
        if (mark.symbol == TabSymbol.BEND) bendOffsets[mark.first] = offset + metrics.bendWidth(mark)
        tabSegment(mark, first, endExclusive, offsets.last(), metrics, ::x,
            { tick, string -> halfWidths[tick]?.get(string) ?: 0f }, offset) { last ->
            if ((last + 1) % ticks == 0) offsets[(last + 1 - first) / ticks] else x(last + 1)
        }
    }
    return placeTabSymbols(segments, metrics)
}

/** The number and chord remain in the first header line when a narrow bar needs a badge below. */
internal data class MeasureHeader(val titleWidth: Float, val badgeLeft: Float, val extraHeight: Float)

internal fun measureHeader(
    numberWidth: Float, badge: TabGlyphSize?, maxChordWidth: Float,
    availableWidth: Float, dp: Float, multiSelect: Boolean
): MeasureHeader {
    if (badge == null) return MeasureHeader(numberWidth, 0f, 0f)
    val left = numberWidth + 12f * dp
    val title = left + badge.width + 8f * dp
    val needed = title + maxChordWidth + (if (multiSelect) 34f else 18f) * dp
    return if (needed <= availableWidth) MeasureHeader(title, left, 0f)
        else MeasureHeader(numberWidth, 4f * dp, badge.height + 8f * dp)
}
