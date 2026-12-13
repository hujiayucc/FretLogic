package com.hujiayucc.fretlogic.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationMarkKind
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationScoreMark
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.theory.model.PlaybackTick
import kotlin.math.abs

internal fun DrawScope.drawNumberedNotationRow(
    measures: List<PrintedMeasure>,
    dynamicSpans: List<NumberedNotationDynamicSpan>,
    incomingConnections: Set<NumberedNotationConnectionTarget>,
    outgoingConnections: Map<NumberedNotationConnectionTarget, String>,
    left: Float,
    top: Float,
    fit: Float,
    geometry: NumberedNotationRowGeometry,
    colors: Pair<Color, Color>,
    cursor: PlaybackTick?,
    labels: Map<String, TextLayoutResult>,
    text: TextMeasurer,
    lastMeasure: Int,
    slurOpenAtStart: Boolean
) {
    val (ink, accent) = colors
    val markHeight = (labels.values.maxOfOrNull { it.size.height } ?: 0).toFloat()
    val firstNumberY = top + geometry.markRows * markHeight + 20.dp.toPx() + geometry.above
    val baselineTop = firstNumberY - geometry.above
    val pointMarkRows = measures.maxOfOrNull { bar ->
        bar.numberedNotationMarks.groupBy(NumberedNotationScoreMark::startTick)
            .maxOfOrNull { (_, marks) -> marks.count { it.hasVisibleLabelIn(bar.events) } } ?: 0
    } ?: 0
    val measureTicks = measures.firstOrNull()?.displayTicks?.size ?: 1
    val rowStartTick = (measures.firstOrNull()?.number?.minus(1) ?: 0) * measureTicks
    val rowEndTick = (measures.lastOrNull()?.number ?: 0) * measureTicks
    val rowBarLefts = mutableMapOf<Int, Float>()
    var rowRight = left
    for (bar in measures) {
        rowBarLefts[bar.number] = rowRight
        rowRight += bar.width * fit
    }
    fun xAtAbsoluteTick(absoluteTick: Int): Float {
        if (absoluteTick < rowStartTick) return left
        if (absoluteTick >= rowEndTick) return rowRight
        val measureNumber = absoluteTick / measureTicks + 1
        val tick = absoluteTick % measureTicks
        val bar = measures.first { it.number == measureNumber }
        val localX = bar.displayTicks[tick].takeUnless(Float::isNaN) ?: bar.ticks[tick]
        return rowBarLefts.getValue(measureNumber) + localX * fit
    }
    fun drawSlide(start: Offset, end: Offset) {
        val distance = end.x - start.x
        if (distance <= 0f) return
        val inset = minOf(5.dp.toPx() * fit, distance * 0.4f)
        if (distance <= inset * 2f) return
        val verticalOffset = 3.dp.toPx() * fit
        drawLine(ink, start + Offset(inset, verticalOffset), end - Offset(inset, verticalOffset), 1.dp.toPx())
    }
    val previousByString = mutableMapOf<Int, PreviousRenderedNote>()
    val renderedNotes = mutableListOf<RenderedNumberedNotationNote>()
    var slurStart = left.takeIf { slurOpenAtStart }
    var barLeft = left
    for (bar in measures) {
        val barRight = barLeft + bar.width * fit
        fun x(tick: Int) = barLeft + bar.displayTicks[tick] * fit

        val barlineBottom = top + geometry.height - 3.dp.toPx()
        if (bar.numberedNotationMarks.none { it.kind == NumberedNotationMarkKind.REPEAT_START }) {
            drawLine(ink, Offset(barLeft, baselineTop), Offset(barLeft, barlineBottom), 1.dp.toPx())
        }
        val activeTick = cursor?.takeIf { it.barIndex == bar.number - 1 }
        val activeStrings = activeTick?.activeStrings.orEmpty()
        activeTick?.let { position ->
            val cursorX = barLeft + (bar.ticks.getOrNull(position.stepIndex) ?: 0f) * fit
            drawLine(accent.copy(alpha = 0.65f), Offset(cursorX, baselineTop),
                Offset(cursorX, top + geometry.height - 3.dp.toPx()), 1.dp.toPx())
        }

        val techniques = bar.events.associateBy { it.startTick }
        for ((tick, glyphs) in bar.numberedNotationColumns.toSortedMap()) {
            val atX = x(tick)
            var y = firstNumberY
            var previousBelow = 0f
            val positions = mutableMapOf<Int, Offset>()
            glyphs.forEachIndexed { index, glyph ->
                if (index > 0) y += previousBelow + glyph.above + 3.dp.toPx()
                val center = Offset(atX, y)
                val string = glyph.stringNumber
                val color = if (activeTick?.stepIndex == tick && (string == null || 6 - string in activeStrings)) {
                    accent
                } else ink
                scale(scale = fit, pivot = center) {
                    drawNumberedNotationGlyph(glyph, center, color)
                }
                if (string != null) {
                    positions[string] = center
                    val event = techniques[tick]
                    val note = event?.notes?.firstOrNull { it.stringNumber == string }
                    val absoluteTick = (bar.number - 1) * measureTicks + tick
                    val duration = (note?.durationTicks ?: event?.durationTicks ?: 1).coerceAtLeast(1)
                    val previous = previousByString[string]
                    previousByString[string] = PreviousRenderedNote(glyph, center, absoluteTick, absoluteTick + duration)
                    var sameStringTechniqueArcStartTick: Int? = null
                    if (glyph.art in connectedArts && previous != null && previous.endAbsoluteTick >= absoluteTick) {
                        val prior = previous.glyph
                        val start = previous.center
                        when {
                            glyph.art == "TIE" && prior.midiNote != null && prior.midiNote == glyph.midiNote ->
                                drawNumberedNotationArc(start, center, ink, above = false)
                            glyph.art == "SLIDE" -> drawSlide(start, center)
                            glyph.art == "HAMMER" || glyph.art == "PULL" -> {
                                if (center.x - start.x > 8.dp.toPx()) {
                                    drawNumberedNotationArc(start, center, ink, above = true)
                                    sameStringTechniqueArcStartTick = previous.startAbsoluteTick
                                }
                            }
                        }
                    } else if (glyph.art in connectedArts && NumberedNotationConnectionTarget(bar.number, tick, string) in incomingConnections) {
                        val start = Offset(left, center.y)
                        when (glyph.art) {
                            "TIE" -> drawNumberedNotationArc(start, center, ink, above = false)
                            "SLIDE" -> drawSlide(start, center)
                            "HAMMER", "PULL" -> {
                                if (center.x - start.x > 8.dp.toPx()) {
                                    drawNumberedNotationArc(start, center, ink, above = true)
                                    sameStringTechniqueArcStartTick = absoluteTick - 1
                                }
                            }
                        }
                    }
                    outgoingConnections[NumberedNotationConnectionTarget(bar.number, tick, string)]?.let { art ->
                        val end = Offset(rowRight, center.y)
                        when (art) {
                            "TIE" -> drawNumberedNotationArc(center, end, ink, above = false)
                            "SLIDE" -> drawSlide(center, end)
                            "HAMMER", "PULL" -> drawNumberedNotationArc(center, end, ink, above = true)
                        }
                    }
                    renderedNotes += RenderedNumberedNotationNote(
                        absoluteTick, absoluteTick + duration, center, glyph, sameStringTechniqueArcStartTick
                    )
                }
                previousBelow = glyph.below
            }
            techniques[tick]?.let { event ->
                val head = Path()
                val wave = Path()
                for ((span, lane) in assignSweepLanes(connectedSweepSpans(event))) {
                    val centers = span.stringNumbers.mapNotNull(positions::get)
                    val topY = centers.minOfOrNull { it.y } ?: continue
                    val bottomY = centers.maxOf { it.y }
                    drawConnectedSweepArrow(atX - (glyphs.maxOf { it.left } + (lane + 1) * 6.dp.toPx()) * fit,
                        topY, bottomY, span.direction, span.wavy, ink, fit, head, wave)
                }
            }
        }
        for (group in bar.numberedNotationTuplets) {
            val centerX = x(group.firstTick)
            val y = baselineTop - 2.dp.toPx()
            if (group.firstTick == group.lastTick) {
                val halfWidth = 5.dp.toPx()
                drawLine(ink, Offset(centerX - halfWidth, y), Offset(centerX + halfWidth, y), 1.dp.toPx())
                drawLine(ink, Offset(centerX - halfWidth, y), Offset(centerX - halfWidth, y + 2.dp.toPx()), 1.dp.toPx())
                drawLine(ink, Offset(centerX + halfWidth, y), Offset(centerX + halfWidth, y + 2.dp.toPx()), 1.dp.toPx())
                centerText(text, group.count.toString(), Offset(centerX, y - 8.dp.toPx()), ink, 9)
            } else {
                val start = Offset(centerX, y)
                val end = Offset(x(group.lastTick), y)
                drawNumberedNotationArc(start, end, ink, above = true, inset = 0f)
                centerText(text, group.count.toString(), Offset((start.x + end.x) / 2f, start.y - 8.dp.toPx()), ink, 9)
            }
        }
        for ((tick, marks) in bar.numberedNotationMarks.groupBy { it.startTick }) {
            var nextPointLane = 0
            for (mark in marks.sortedBy {
                when (it.kind) {
                    NumberedNotationMarkKind.SLUR_END -> 0
                    NumberedNotationMarkKind.SLUR_START -> 2
                    else -> 1
                }
            }) {
                val label = labels.getValue(mark.displayLabel())
                when (mark.kind) {
                    NumberedNotationMarkKind.REPEAT_START -> drawNumberedNotationBarline(barLeft, baselineTop, barlineBottom, ink, 1)
                    NumberedNotationMarkKind.REPEAT_END -> drawNumberedNotationBarline(barRight, baselineTop, barlineBottom, ink, -1)
                    NumberedNotationMarkKind.FINAL_BARLINE -> drawNumberedNotationBarline(barRight, baselineTop, barlineBottom, ink)
                    NumberedNotationMarkKind.GRACE_BEFORE, NumberedNotationMarkKind.GRACE_AFTER -> {
                        val hasNoteAtTick = bar.events.any { event ->
                            event.startTick == tick && event.notes.isNotEmpty()
                        }
                        if (!hasNoteAtTick) {
                            val center = Offset(x(tick), top + (nextPointLane + 0.5f) * markHeight)
                            scale(scale = fit, pivot = center) {
                                drawCentered(label, center, ink)
                            }
                            nextPointLane++
                        }
                    }
                    NumberedNotationMarkKind.SLUR_START -> slurStart = x(tick)
                    NumberedNotationMarkKind.SLUR_END -> {
                        slurStart?.let { start ->
                            val y = baselineTop - 9.dp.toPx()
                            drawNumberedNotationArc(Offset(start, y), Offset(x(tick), y), ink, above = true, inset = 0f)
                        }
                        slurStart = null
                    }
                    NumberedNotationMarkKind.CRESCENDO, NumberedNotationMarkKind.DIMINUENDO -> Unit
                    else -> {
                        val y = top + (nextPointLane + 0.5f) * markHeight
                        val atX = x(tick)
                        val center = Offset(atX, y)
                        if (mark.kind == NumberedNotationMarkKind.FIRST_ENDING || mark.kind == NumberedNotationMarkKind.SECOND_ENDING) {
                            val height = y - label.size.height / 2f
                            val start = barLeft + 3.dp.toPx()
                            val end = barRight - 2.dp.toPx()
                            drawLine(ink, Offset(start, height), Offset(end, height), 1.dp.toPx())
                            drawLine(ink, Offset(start, height), Offset(start, height + 5.dp.toPx()), 1.dp.toPx())
                            val labelCenter = Offset(start + (label.size.width / 2f + 2.dp.toPx()) * fit, y)
                            scale(scale = fit, pivot = labelCenter) { drawCentered(label, labelCenter, ink) }
                        } else {
                            scale(scale = fit, pivot = center) { drawCentered(label, center, ink) }
                        }
                        nextPointLane++
                    }
                }
            }
        }
        if (bar == measures.lastOrNull() && bar.numberedNotationMarks.none {
                it.kind == NumberedNotationMarkKind.REPEAT_END || it.kind == NumberedNotationMarkKind.FINAL_BARLINE
            }
        ) {
            if (bar.number == lastMeasure) {
                drawNumberedNotationBarline(barRight, baselineTop, barlineBottom, ink)
            } else {
                drawLine(ink, Offset(barRight, baselineTop), Offset(barRight, barlineBottom), 1.dp.toPx())
            }
        }
        barLeft = barRight
    }
    for (span in dynamicSpans) {
        if (span.startTick >= rowEndTick || span.endTick <= rowStartTick) continue
        val segmentStart = maxOf(span.startTick, rowStartTick)
        val segmentEnd = minOf(span.endTick, rowEndTick)
        val startX = if (span.startTick < rowStartTick) left else xAtAbsoluteTick(segmentStart)
        val endX = if (span.endTick > rowEndTick) rowRight else xAtAbsoluteTick(segmentEnd)
        val halfOpening = 4.dp.toPx()
        val spanDuration = (span.endTick - span.startTick).coerceAtLeast(1)
        fun openingAt(tick: Int): Float {
            val progress = ((tick - span.startTick).toFloat() / spanDuration).coerceIn(0f, 1f)
            return if (span.kind == NumberedNotationMarkKind.CRESCENDO) {
                halfOpening * progress
            } else {
                halfOpening * (1f - progress)
            }
        }
        val startOpening = openingAt(segmentStart)
        val endOpening = openingAt(segmentEnd)
        val centerY = top + (pointMarkRows + span.lane + 0.5f) * markHeight
        drawNumberedNotationHairpin(startX, endX, centerY, startOpening, endOpening, ink)
    }
    val orderedNotes = renderedNotes.sortedBy(RenderedNumberedNotationNote::startAbsoluteTick)
    for (note in orderedNotes) {
        val raisedStart = graceArcAnchor(note, fit)
        if (NumberedNotationMarkKind.GRACE_BEFORE in note.glyph.graceKinds) {
            val next = orderedNotes.firstOrNull { it.startAbsoluteTick > note.startAbsoluteTick }
            val hasMatchingTechniqueArc = next != null &&
                next.sameStringTechniqueArcStartTick == note.startAbsoluteTick &&
                next.glyph.stringNumber == note.glyph.stringNumber
            if (next != null && note.endAbsoluteTick >= next.startAbsoluteTick && !hasMatchingTechniqueArc) {
                val raisedEnd = graceArcAnchor(next, fit)
                drawNumberedNotationArc(raisedStart, raisedEnd, ink, above = true)
            }
        }
        if (NumberedNotationMarkKind.GRACE_AFTER in note.glyph.graceKinds) {
            val previousTick = orderedNotes.asSequence()
                .map(RenderedNumberedNotationNote::startAbsoluteTick)
                .filter { it < note.startAbsoluteTick }
                .maxOrNull()
            val previous = previousTick?.let { tick ->
                orderedNotes.asSequence()
                    .filter { it.startAbsoluteTick == tick && it.endAbsoluteTick >= note.startAbsoluteTick }
                    .minByOrNull { it.center.y }
            }
            if (previous != null) {
                val hasMatchingTechniqueArc = note.sameStringTechniqueArcStartTick == previous.startAbsoluteTick &&
                    note.glyph.stringNumber == previous.glyph.stringNumber
                if (!hasMatchingTechniqueArc) {
                    val raisedEnd = graceArcAnchor(note, fit)
                    val raisedPrevious = graceArcAnchor(previous, fit)
                    drawNumberedNotationArc(raisedPrevious, raisedEnd, ink, above = true)
                }
            }
        }
    }
    slurStart?.let { start ->
        val y = baselineTop - 9.dp.toPx()
        drawNumberedNotationArc(Offset(start, y), Offset(barLeft, y), ink, above = true, inset = 0f)
    }
}

private fun DrawScope.graceArcAnchor(note: RenderedNumberedNotationNote, fit: Float): Offset {
    val reservedAbove = if (note.glyph.graceKinds.isNotEmpty()) {
        NumberedNotationGraceClearance.toPx()
    } else {
        0f
    }
    val glyphAbove = (note.glyph.above - reservedAbove) * fit
    return Offset(note.center.x, note.center.y - glyphAbove + 4.dp.toPx())
}

internal val NumberedNotationMarkKind.isBarline: Boolean
    get() = this == NumberedNotationMarkKind.REPEAT_START || this == NumberedNotationMarkKind.REPEAT_END || this == NumberedNotationMarkKind.FINAL_BARLINE

internal val NumberedNotationMarkKind.isGraceNote: Boolean
    get() = this == NumberedNotationMarkKind.GRACE_BEFORE || this == NumberedNotationMarkKind.GRACE_AFTER

internal val NumberedNotationMarkKind.hasLabelOnStaff: Boolean
    get() = !isBarline && !isGraceNote && this != NumberedNotationMarkKind.SLUR_START &&
        this != NumberedNotationMarkKind.SLUR_END && this != NumberedNotationMarkKind.CRESCENDO &&
        this != NumberedNotationMarkKind.DIMINUENDO

internal fun NumberedNotationScoreMark.hasVisibleLabelIn(events: List<TablatureScoreEvent>): Boolean =
    kind.hasLabelOnStaff || (kind.isGraceNote && events.none {
        it.startTick == startTick && it.notes.isNotEmpty()
    })

internal val NumberedNotationMarkKind.endsDynamicSpan: Boolean
    get() = when (this) {
        NumberedNotationMarkKind.DYNAMIC_PP,
        NumberedNotationMarkKind.DYNAMIC_P,
        NumberedNotationMarkKind.DYNAMIC_MP,
        NumberedNotationMarkKind.DYNAMIC_MF,
        NumberedNotationMarkKind.DYNAMIC_F,
        NumberedNotationMarkKind.DYNAMIC_FF,
        NumberedNotationMarkKind.SFZ,
        NumberedNotationMarkKind.CRESCENDO,
        NumberedNotationMarkKind.DIMINUENDO -> true
        else -> false
    }

internal val connectedArts = setOf("TIE", "SLIDE", "HAMMER", "PULL")

private fun DrawScope.drawNumberedNotationArc(
    start: Offset, end: Offset, ink: Color, above: Boolean, inset: Float = 4.dp.toPx()
) {
    if (end.x - start.x <= inset * 2) return
    val edge = if (above) -6.dp.toPx() else 6.dp.toPx()
    val path = Path().apply {
        moveTo(start.x + inset, start.y + edge)
        val controlY = if (above) minOf(start.y, end.y) + edge * 2 else maxOf(start.y, end.y) + edge * 2
        quadraticTo((start.x + end.x) / 2f, controlY, end.x - inset, end.y + edge)
    }
    drawPath(path, ink, style = Stroke(1.dp.toPx()))
}

private fun DrawScope.drawNumberedNotationHairpin(
    startX: Float,
    endX: Float,
    centerY: Float,
    startOpening: Float,
    endOpening: Float,
    color: Color
) {
    if (endX <= startX) return
    drawLine(color, Offset(startX, centerY - startOpening), Offset(endX, centerY - endOpening), 1.dp.toPx())
    drawLine(color, Offset(startX, centerY + startOpening), Offset(endX, centerY + endOpening), 1.dp.toPx())
}

private fun DrawScope.drawNumberedNotationBarline(x: Float, top: Float, bottom: Float, color: Color, repeatSide: Int = 0) {
    val side = if (repeatSide == 0) -1 else repeatSide
    val thinX = x + side * 3.dp.toPx()
    drawLine(color, Offset(x, top), Offset(x, bottom), 2.5.dp.toPx())
    drawLine(color, Offset(thinX, top), Offset(thinX, bottom), 1.dp.toPx())
    if (repeatSide != 0) {
        val dotX = x + repeatSide * 6.dp.toPx()
        val middle = (top + bottom) / 2f
        drawCircle(color, 1.dp.toPx(), Offset(dotX, middle - 2.5.dp.toPx()))
        drawCircle(color, 1.dp.toPx(), Offset(dotX, middle + 2.5.dp.toPx()))
    }
}

private fun DrawScope.drawCentered(label: TextLayoutResult, center: Offset, color: Color) =
    drawText(label, color, center - Offset(label.size.width / 2f, label.size.height / 2f))

private fun DrawScope.drawNumberedNotationGlyph(glyph: NumberedNotationGlyph, center: Offset, color: Color) {
    drawCentered(glyph.number, center, color)
    val halfWidth = glyph.number.size.width / 2f
    val halfHeight = glyph.number.size.height / 2f
    glyph.accidental?.let {
        drawCentered(it, Offset(center.x - halfWidth - it.size.width / 2f - 2.dp.toPx(), center.y - 2.dp.toPx()), color)
    }
    glyph.technique?.let {
        drawCentered(it, Offset(center.x, center.y - glyph.above + it.size.height / 2f), color)
    }
    if (NumberedNotationMarkKind.GRACE_BEFORE in glyph.graceKinds) {
        val accidentalWidth = glyph.accidental?.size?.width ?: 0
        val x = center.x - halfWidth - accidentalWidth - 5.dp.toPx()
        drawLine(color, Offset(x - 2.dp.toPx(), center.y + 2.dp.toPx()),
            Offset(x + 2.dp.toPx(), center.y - 2.dp.toPx()), 1.dp.toPx())
    }
    val duration = glyph.duration
    repeat(duration.underlines) { index ->
        val y = center.y + halfHeight + (index + 0.5f) * 3.dp.toPx()
        drawLine(color, Offset(center.x - halfWidth, y), Offset(center.x + halfWidth, y), 1.dp.toPx())
    }
    repeat(abs(glyph.octave)) { index ->
        val offset = if (glyph.octave > 0) -(halfHeight + (index + 0.5f) * 3.dp.toPx())
            else halfHeight + (duration.underlines + index + 0.5f) * 3.dp.toPx()
        drawCircle(color, 1.dp.toPx(), Offset(center.x, center.y + offset))
    }
    var right = center.x + halfWidth
    repeat(duration.augmentationLines) {
        drawLine(color, Offset(right + 2.dp.toPx(), center.y), Offset(right + 7.dp.toPx(), center.y), 1.dp.toPx())
        right += 8.dp.toPx()
    }
    repeat(duration.dots) {
        drawCircle(color, 1.dp.toPx(), Offset(right + 2.dp.toPx(), center.y))
        right += 4.dp.toPx()
    }
    glyph.fraction?.let {
        drawCentered(it, Offset(right + 3.dp.toPx() + it.size.width / 2f, center.y), color)
        right += it.size.width + 3.dp.toPx()
    }
    if (NumberedNotationMarkKind.GRACE_AFTER in glyph.graceKinds) {
        val x = right + 3.dp.toPx()
        drawLine(color, Offset(x - 2.dp.toPx(), center.y - 2.dp.toPx()),
            Offset(x + 2.dp.toPx(), center.y + 2.dp.toPx()), 1.dp.toPx())
    }
}
