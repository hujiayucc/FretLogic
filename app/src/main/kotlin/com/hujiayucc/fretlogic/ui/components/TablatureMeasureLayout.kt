package com.hujiayucc.fretlogic.ui.components

import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationMarkKind
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.model.ScaleMode

internal fun layoutTabMeasures(
    score: TablatureScore,
    labels: Map<String, TextLayoutResult>,
    rhythmLabels: Map<String, TextLayoutResult>,
    numberedNotationMarkLabels: Map<String, TextLayoutResult>,
    barNumberWidths: Map<Int, Float>,
    showNumberedNotation: Boolean,
    numberedNotationMidiNote: (Int, Int, TablatureNoteEvent) -> Int?,
    numberedNotationTonicPitchClass: Int,
    numberedNotationMode: ScaleMode,
    numberedNotationPreferFlats: Boolean,
    text: TextMeasurer,
    density: Density,
    annotations: TabAnnotations,
    metrics: TabMetrics,
    multiSelect: Boolean,
    badges: Map<Int, TextLayoutResult>,
    availableWidth: Float
): List<PrintedMeasure> {
    val byMeasure = score.events.groupBy { it.measure }
    val chordsByMeasure = score.chordMarks.groupBy { it.measure }
    val numberedNotationMarksByMeasure = if (showNumberedNotation) score.numberedNotationMarks.groupBy { it.measure } else emptyMap()
    return with(density) {
        (1..score.measureCount).map { number ->
            val events = byMeasure[number].orEmpty().filter { it.notes.isNotEmpty() }
            val numberedNotationMarks = numberedNotationMarksByMeasure[number].orEmpty()
            val numberedNotation = if (showNumberedNotation) {
                measureNumberedNotation(events, score.ticksPerBeat, score.measureTicks, numberedNotationTonicPitchClass, numberedNotationMode,
                    numberedNotationPreferFlats, numberedNotationMidiNote, text,
                    numberedNotationMarks.filter { it.kind.isGraceNote }
                        .groupBy { it.startTick }.mapValues { (_, marks) -> marks.mapTo(hashSetOf()) { it.kind } },
                    ticksPerMeterBeatNumerator = score.ticksPerBeat * 4,
                    ticksPerMeterBeatDenominator = score.beatUnit)
            } else NumberedNotationMeasure(emptyMap(), emptyList())
            val chordMarks = chordsByMeasure[number].orEmpty()
            val leftHalfs = FloatArray(score.measureTicks)
            val rightHalfs = FloatArray(score.measureTicks)
            val minimumColumnWidth = 22.dp.toPx()
            val minimumHalf = minimumColumnWidth / 2f
            for (event in events) {
                val spans = connectedSweepSpans(event)
                val connectedStrings = spans.flatMapTo(hashSetOf()) { it.stringNumbers }
                val laneCount = assignSweepLanes(spans).maxOfOrNull { it.second + 1 } ?: 0
                val ink = event.notes.maxOf { note ->
                    labels.getValue(
                        note.displayLabel(
                            effectiveArt = effectiveSweepArt(event, note),
                            suppressSweepSuffix = note.stringNumber in connectedStrings
                        )
                    ).size.width
                }
                val rhythmInk = if (rhythmLabels.isEmpty()) 0 else
                    rhythmLabels[eventRhythmLabel(event, score.ticksPerBeat)]?.size?.width ?: 0
                val half = maxOf(minimumHalf, (maxOf(ink, rhythmInk) + 8.dp.toPx()) / 2f)
                val sweepLeftHalf = if (laneCount > 0) {
                    ink / 2f + laneCount * 8.dp.toPx() + 5.dp.toPx()
                } else {
                    half
                }
                val tick = (number - 1) * score.measureTicks + event.startTick
                val (left, right) = metrics.reserve(tick, ink / 2f, annotations)
                leftHalfs[event.startTick] = maxOf(left, half, sweepLeftHalf)
                rightHalfs[event.startTick] = maxOf(right, half)
            }
            for ((tick, glyphs) in numberedNotation.columns) {
                val sweepLanes = events.firstOrNull { it.startTick == tick }?.let {
                    assignSweepLanes(connectedSweepSpans(it)).maxOfOrNull { (_, lane) -> lane + 1 }
                } ?: 0
                val left = glyphs.maxOf { it.left } + (4 + sweepLanes * 8).dp.toPx()
                val right = glyphs.maxOf { it.right } + 4.dp.toPx()
                leftHalfs[tick] = maxOf(leftHalfs[tick], minimumHalf, left)
                rightHalfs[tick] = maxOf(rightHalfs[tick], minimumHalf, right)
            }
            val positionedMarks = numberedNotationMarks.filterNot {
                it.kind.isBarline || it.kind == NumberedNotationMarkKind.CRESCENDO ||
                    it.kind == NumberedNotationMarkKind.DIMINUENDO
            }
            for (mark in positionedMarks.filter { it.hasVisibleLabelIn(events) }) {
                val ink = numberedNotationMarkLabels.getValue(mark.displayLabel()).size.width.toFloat()
                val half = maxOf(minimumHalf, (ink + 8.dp.toPx()) / 2f)
                leftHalfs[mark.startTick] = maxOf(leftHalfs[mark.startTick], half)
                rightHalfs[mark.startTick] = maxOf(rightHalfs[mark.startTick], half)
            }
            val activeOnsets = (events.map { it.startTick } + chordMarks.map { it.startTick } +
                numberedNotation.columns.keys + positionedMarks.map { it.startTick }).distinct().sorted()
            val firstOnset = activeOnsets.firstOrNull()
            val badge = badges[number]?.size?.let { TabGlyphSize(it.width.toFloat(), it.height.toFloat()) }
            val header = measureHeader(barNumberWidths[number] ?: 12f, badge,
                chordMarks.maxOfOrNull { labels.getValue(it.displayLabel()).size.width.toFloat() } ?: 0f,
                availableWidth, metrics.dp, multiSelect)
            val numberWidth = header.titleWidth
            for (mark in chordMarks) {
                val ink = labels.getValue(mark.displayLabel()).size.width.toFloat()
                val rightHalf = maxOf(minimumHalf, ink / 2f + 4.dp.toPx())
                val leftHalf = if (mark.startTick == firstOnset || mark.startTick == 0 || (badge != null && mark == chordMarks.first())) {
                    maxOf(rightHalf, numberWidth + 6.dp.toPx() + ink / 2f)
                } else {
                    rightHalf
                }
                leftHalfs[mark.startTick] = maxOf(leftHalfs[mark.startTick], leftHalf)
                rightHalfs[mark.startTick] = maxOf(rightHalfs[mark.startTick], rightHalf)
            }
            if (multiSelect && activeOnsets.isNotEmpty()) rightHalfs[activeOnsets.last()] += 16.dp.toPx()
            val displayTicks = FloatArray(score.measureTicks) { Float.NaN }
            var x = 4.dp.toPx()
            for (onset in activeOnsets) {
                displayTicks[onset] = x + leftHalfs[onset]
                x += leftHalfs[onset] + rightHalfs[onset] + 8.dp.toPx()
            }
            val numberSpace = numberWidth + (if (multiSelect) 28.dp else 10.dp).toPx()
            val contentWidth = maxOf(numberSpace, (badge?.width ?: 0f) + 16.dp.toPx(),
                if (activeOnsets.isEmpty()) minimumColumnWidth + 8.dp.toPx() else x - 4.dp.toPx())
            val ticks = buildInterpolatedTicks(score.measureTicks, contentWidth, displayTicks)
            PrintedMeasure(
                number = number,
                header = header,
                events = events,
                numberedNotationColumns = numberedNotation.columns,
                numberedNotationTuplets = numberedNotation.tuplets,
                numberedNotationMarks = numberedNotationMarks,
                chordMarks = chordMarks,
                ticks = ticks,
                displayTicks = displayTicks,
                width = contentWidth,
                activeOnsets = activeOnsets,
                leftHalfs = leftHalfs,
                rightHalfs = rightHalfs
            )
        }
    }
}
