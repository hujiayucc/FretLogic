package com.hujiayucc.fretlogic.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotation
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationDuration
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationMarkKind
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationScoreMark
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationTuplet
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.theory.model.ScaleMode

internal data class NumberedNotationGlyph(
    val number: TextLayoutResult,
    val accidental: TextLayoutResult?,
    val technique: TextLayoutResult?,
    val fraction: TextLayoutResult?,
    val octave: Int,
    val duration: NumberedNotationDuration,
    val stringNumber: Int? = null,
    val midiNote: Int? = null,
    val art: String? = null,
    val left: Float,
    val right: Float,
    val above: Float,
    val below: Float,
    val graceKinds: Set<NumberedNotationMarkKind> = emptySet()
)

internal data class NumberedNotationMeasure(
    val columns: Map<Int, List<NumberedNotationGlyph>>,
    val tuplets: List<NumberedNotationTuplet>
)

internal fun Density.measureNumberedNotation(
    events: List<TablatureScoreEvent>,
    ticksPerBeat: Int,
    measureTicks: Int,
    tonicPitchClass: Int,
    mode: ScaleMode,
    preferFlats: Boolean,
    midiFor: (Int, Int, TablatureNoteEvent) -> Int?,
    text: TextMeasurer,
    graceMarks: Map<Int, Set<NumberedNotationMarkKind>>,
    ticksPerMeterBeat: Int = ticksPerBeat,
    ticksPerMeterBeatNumerator: Int = ticksPerMeterBeat,
    ticksPerMeterBeatDenominator: Int = 1
): NumberedNotationMeasure {
    val noteValues = events.mapNotNull { event ->
        event.notes.map { it.durationTicks ?: event.durationTicks }.distinct().singleOrNull()?.let {
            event.startTick to it
        }
    }.toMap()
    val noteTuplets = NumberedNotation.tuplets(noteValues, ticksPerBeat)
    val rests = NumberedNotation.writtenRests(
        events, measureTicks, ticksPerBeat, ticksPerMeterBeat,
        ticksPerMeterBeatNumerator, ticksPerMeterBeatDenominator
    )
    val restTuplets = rests.mapNotNull { rest ->
        rest.tupletCount?.let { count ->
            NumberedNotationTuplet(rest.startTick, rest.startTick, count, requireNotNull(rest.writtenDuration))
        }
    }
    val tuplets = noteTuplets + restTuplets
    val tupletValues = buildMap {
        for (group in noteTuplets) {
            val step = (group.lastTick - group.firstTick) / (group.count - 1)
            repeat(group.count) { put(group.firstTick + it * step, group.writtenDuration) }
        }
    }
    val accidentals = mutableMapOf<Pair<Int, Int>, String>()
    val columns = buildMap {
        for (event in events.sortedBy { it.startTick }) {
            val notes = event.notes.map { note -> note to midiFor(event.measure, event.startTick, note) }
            val rolledStrings = connectedSweepSpans(event).flatMapTo(hashSetOf()) { it.stringNumbers }
            put(event.startTick, notes.sortedByDescending { it.second }.mapIndexed { noteIndex, (note, midi) ->
                val art = effectiveSweepArt(event, note)
                val pitch = midi?.takeUnless { art == "DEAD_NOTE" }?.let {
                    NumberedNotation.pitch(it, tonicPitchClass, mode, preferFlats)
                }
                val accidental = pitch?.let {
                    val position = it.degree to it.octaveShift
                    val previous = accidentals.put(position, it.accidental).orEmpty()
                    when {
                        it.accidental == previous -> ""
                        it.accidental.isEmpty() -> "♮"
                        else -> it.accidental
                    }
                }.orEmpty()
                val noteDuration = tupletValues[event.startTick] ?: NumberedNotation.duration(
                    note.durationTicks ?: event.durationTicks, ticksPerBeat
                )
                measureNumberedNotationGlyph(
                    text,
                    pitch?.degree?.toString() ?: "×",
                    accidental,
                    pitch?.octaveShift ?: 0,
                    noteDuration,
                    technique = if (note.stringNumber in rolledStrings) "" else numberedNotationTechnique(art),
                    stringNumber = note.stringNumber,
                    midiNote = midi,
                    art = art,
                    graceKinds = if (noteIndex == 0) {
                        graceMarks[event.startTick].orEmpty().filterTo(hashSetOf()) { it.isGraceNote }
                    } else emptySet()
                )
            })
        }
        for (rest in rests) {
            put(
                rest.startTick,
                listOf(measureNumberedNotationGlyph(
                    text, "0", "", 0,
                    rest.writtenDuration ?: NumberedNotation.duration(rest.durationTicks, ticksPerBeat)
                ))
            )
        }
    }
    return NumberedNotationMeasure(columns, tuplets)
}

internal fun Density.measureNumberedNotationGlyph(
    text: TextMeasurer,
    number: String,
    accidental: String,
    octave: Int,
    duration: NumberedNotationDuration,
    technique: String = "",
    stringNumber: Int? = null,
    midiNote: Int? = null,
    art: String? = null,
    graceKinds: Set<NumberedNotationMarkKind> = emptySet()
): NumberedNotationGlyph {
    val isGrace = graceKinds.isNotEmpty()
    val numberLayout = text.measure(number, if (isGrace) NumberedNotationMarkStyle else NumberedNotationNumberStyle)
    val accidentalLayout = accidental.takeIf(String::isNotEmpty)?.let { text.measure(it, NumberedNotationMarkStyle) }
    val techniqueLayout = technique.takeIf(String::isNotEmpty)?.let { text.measure(it, NumberedNotationMarkStyle) }
    val fractionLayout = duration.fraction?.let { text.measure(it, NumberedNotationMarkStyle) }
    val halfWidth = numberLayout.size.width / 2f
    val halfHeight = numberLayout.size.height / 2f
    val techniqueWidth = techniqueLayout?.size?.width ?: 0
    val techniqueHeight = techniqueLayout?.size?.height ?: 0
    val above = halfHeight + octave.coerceAtLeast(0) * 3.dp.toPx() +
        if (isGrace) NumberedNotationGraceClearance.toPx() else 0f
    val lowDots = (-octave).coerceAtLeast(0)
    val below = halfHeight + (duration.underlines + lowDots) * 3.dp.toPx()
    val graceBeforeWidth = if (NumberedNotationMarkKind.GRACE_BEFORE in graceKinds) 5.dp.toPx() else 0f
    val graceAfterWidth = if (NumberedNotationMarkKind.GRACE_AFTER in graceKinds) 5.dp.toPx() else 0f
    val adjustedRight = halfWidth + duration.augmentationLines * 8.dp.toPx() +
        duration.dots * 4.dp.toPx() + (fractionLayout?.let { it.size.width + 3.dp.toPx() } ?: 0f) +
        graceAfterWidth
    return NumberedNotationGlyph(
        numberLayout, accidentalLayout, techniqueLayout, fractionLayout, octave, duration,
        stringNumber, midiNote, art,
        left = maxOf(halfWidth + (accidentalLayout?.let { it.size.width + 2.dp.toPx() } ?: 0f),
            techniqueWidth / 2f) + graceBeforeWidth,
        right = maxOf(adjustedRight, techniqueWidth / 2f),
        above = above + techniqueHeight,
        below = below,
        graceKinds = graceKinds
    )
}

internal val NumberedNotationNumberStyle = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
internal val NumberedNotationMarkStyle = TextStyle(fontSize = 10.sp)
internal val NumberedNotationGraceClearance = 16.dp

internal fun numberedNotationTechnique(art: String): String = when (art) {
    "SLIDE" -> "/"
    "SLIDE_IN" -> "↗"
    "SLIDE_OUT" -> "↘"
    "VIBRATO" -> "~"
    "TRILL" -> "tr"
    "HARMONIC" -> "◇"
    "PALM_MUTE" -> "P.M."
    "LET_RING" -> "l.r."
    "TAP" -> "T"
    "BEND_UP", "BEND_HOLD_UP" -> "↗"
    "BEND_UP_REL", "PREBEND_REL" -> "↗↘"
    "BEND_HALF_UP" -> "↗½"
    "BEND_QUARTER" -> "↗¼"
    "VIB_BEND_TAIL" -> "↗~"
    else -> techniqueSuffix(art)
}

internal data class NumberedNotationRowGeometry(val markRows: Int, val above: Float, val height: Float)

internal data class NumberedNotationDynamicSpan(
    val startTick: Int,
    val endTick: Int,
    val kind: NumberedNotationMarkKind,
    val lane: Int
)

internal fun numberedNotationDynamicSpans(measures: List<PrintedMeasure>): List<NumberedNotationDynamicSpan> {
    if (measures.isEmpty()) return emptyList()
    val measureTicks = measures.first().displayTicks.size
    val totalTicks = measures.last().number * measureTicks
    val marks = measures.flatMap { it.numberedNotationMarks }
    val starts = marks.filter {
        it.kind == NumberedNotationMarkKind.CRESCENDO || it.kind == NumberedNotationMarkKind.DIMINUENDO
    }.map { mark ->
        val start = (mark.measure - 1) * measureTicks + mark.startTick
        val end = marks.asSequence()
            .filter { it.kind.endsDynamicSpan }
            .map { (it.measure - 1) * measureTicks + it.startTick }
            .filter { it > start }
            .minOrNull() ?: totalTicks
        NumberedNotationDynamicSpan(start, end, mark.kind, -1)
    }.sortedBy(NumberedNotationDynamicSpan::startTick)

    val laneEnds = mutableListOf<Int>()
    return starts.map { span ->
        val lane = laneEnds.indexOfFirst { it <= span.startTick }.let { available ->
            if (available >= 0) available else laneEnds.size
        }
        if (lane == laneEnds.size) laneEnds += span.endTick else laneEnds[lane] = span.endTick
        span.copy(lane = lane)
    }
}

internal fun dynamicSpanLaneCount(
    spans: List<NumberedNotationDynamicSpan>,
    firstMeasure: Int,
    lastMeasure: Int,
    measureTicks: Int
): Int {
    val rowStart = (firstMeasure - 1) * measureTicks
    val rowEnd = lastMeasure * measureTicks
    return spans.asSequence()
        .filter { it.startTick < rowEnd && it.endTick > rowStart }
        .maxOfOrNull { it.lane + 1 } ?: 0
}

internal data class NumberedNotationConnectionTarget(val measure: Int, val tick: Int, val stringNumber: Int)

internal data class NumberedNotationConnections(
    val incoming: Set<NumberedNotationConnectionTarget>,
    val outgoing: Map<NumberedNotationConnectionTarget, String>
)

internal data class NumberedNotationNotePosition(
    val measure: Int,
    val tick: Int,
    val stringNumber: Int,
    val glyph: NumberedNotationGlyph,
    val startAbsoluteTick: Int,
    val endAbsoluteTick: Int
)

internal data class RenderedNumberedNotationNote(
    val startAbsoluteTick: Int,
    val endAbsoluteTick: Int,
    val center: Offset,
    val glyph: NumberedNotationGlyph,
    val sameStringTechniqueArcStartTick: Int?
)

internal data class PreviousRenderedNote(
    val glyph: NumberedNotationGlyph,
    val center: Offset,
    val startAbsoluteTick: Int,
    val endAbsoluteTick: Int
)

internal fun numberedNotationConnections(
    measures: List<PrintedMeasure>,
    firstMeasureInRow: Int,
    lastMeasureInRow: Int
): NumberedNotationConnections {
    val measureTicks = measures.firstOrNull()?.displayTicks?.size
        ?: return NumberedNotationConnections(emptySet(), emptyMap())
    val priorByString = mutableMapOf<Int, NumberedNotationNotePosition>()
    val incoming = mutableSetOf<NumberedNotationConnectionTarget>()
    val outgoing = mutableMapOf<NumberedNotationConnectionTarget, String>()
    for (bar in measures) {
        val events = bar.events.associateBy { it.startTick }
        for ((tick, glyphs) in bar.numberedNotationColumns.toSortedMap()) {
            val event = events[tick]
            val absoluteTick = (bar.number - 1) * measureTicks + tick
            for (glyph in glyphs) {
                val stringNumber = glyph.stringNumber ?: continue
                val note = event?.notes?.firstOrNull { it.stringNumber == stringNumber }
                val duration = (note?.durationTicks ?: event?.durationTicks ?: 1).coerceAtLeast(1)
                val current = NumberedNotationNotePosition(
                    bar.number, tick, stringNumber, glyph, absoluteTick, absoluteTick + duration
                )
                val previous = priorByString.put(stringNumber, current)
                if (previous == null) continue
                val connectionArt = glyph.art ?: continue
                if (previous.endAbsoluteTick < current.startAbsoluteTick || connectionArt !in connectedArts) continue
                if (connectionArt == "TIE" && (previous.glyph.midiNote == null || previous.glyph.midiNote != glyph.midiNote)) continue
                when {
                    previous.measure < firstMeasureInRow && current.measure in firstMeasureInRow..lastMeasureInRow ->
                        incoming += NumberedNotationConnectionTarget(bar.number, tick, stringNumber)
                    previous.measure in firstMeasureInRow..lastMeasureInRow && current.measure > lastMeasureInRow ->
                        outgoing[NumberedNotationConnectionTarget(previous.measure, previous.tick, stringNumber)] = connectionArt
                }
            }
        }
    }
    return NumberedNotationConnections(incoming, outgoing)
}

internal fun Density.numberedNotationRowGeometry(
    measures: List<PrintedMeasure>,
    markHeight: Float,
    dynamicSpanLanes: Int = 0
): NumberedNotationRowGeometry {
    val columns = measures.flatMap { it.numberedNotationColumns.values }
    val pointMarkRows = measures.maxOfOrNull { measure ->
        measure.numberedNotationMarks.groupBy(NumberedNotationScoreMark::startTick)
            .maxOfOrNull { (_, marks) -> marks.count { it.hasVisibleLabelIn(measure.events) } } ?: 0
    } ?: 0
    val markRows = pointMarkRows + dynamicSpanLanes
    val above = columns.maxOfOrNull { it.first().above } ?: 0f
    val below = columns.maxOfOrNull { glyphs ->
        glyphs.first().below + glyphs.drop(1).sumOf { (it.above + it.below + 3.dp.toPx()).toDouble() }.toFloat()
    } ?: 0f
    return NumberedNotationRowGeometry(markRows, above, below + above + markRows * markHeight + 30.dp.toPx())
}
