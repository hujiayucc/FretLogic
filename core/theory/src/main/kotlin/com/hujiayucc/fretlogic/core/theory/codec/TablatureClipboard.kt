package com.hujiayucc.fretlogic.core.theory.codec

import kotlin.math.abs
import kotlin.math.roundToInt
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.model.ChordQualitySpec
import kotlinx.serialization.Serializable

internal fun TablatureScore.copySelection(measures: Set<Int>): Result<TablatureMeasureClipboard> = runCatching {
    require(measures.isNotEmpty()) { "Select at least one measure" }
    require(measures.all { it in 1..measureCount })
    val ordered = measures.sorted()
    val eventsByMeasure = events.filter { it.notes.isNotEmpty() }.groupBy { it.measure }
    val marksByMeasure = chordMarks.groupBy { it.measure }
    val numberedNotationMarksByMeasure = numberedNotationMarks.groupBy { it.measure }
    val slices = ordered.mapIndexed { index, measureNumber ->
        val barEvents = eventsByMeasure[measureNumber].orEmpty().map { event ->
            event.copy(measure = 0)
        }
        val barMarks = marksByMeasure[measureNumber].orEmpty().sortedBy { it.startTick }.map { mark ->
            mark.copy(measure = 0)
        }.toMutableList()
        if (index == 0) {
            val earliestRefTick = barEvents
                .filter { event -> event.notes.any { it.chordReference } }
                .minOfOrNull { it.startTick }
            if (earliestRefTick != null && barMarks.none { it.startTick <= earliestRefTick }) {
                effectiveChordMarkFor(measureNumber, earliestRefTick)?.let { inherited ->
                    barMarks.add(0, TablatureChordMark(0, 0, inherited.chordSymbol))
                }
            }
        }
        val barNumberedNotationMarks = numberedNotationMarksByMeasure[measureNumber].orEmpty().map { mark ->
            mark.copy(measure = 0)
        }
        TablatureMeasureSlice(events = barEvents, chordMarks = barMarks, numberedNotationMarks = barNumberedNotationMarks)
    }
    TablatureMeasureClipboard(
        measureTicks = measureTicks,
        ticksPerBeat = ticksPerBeat,
        beatUnit = beatUnit,
        slices = slices
    )
}

internal fun TablatureScore.insertSelection(
    afterMeasure: Int,
    clipboard: TablatureMeasureClipboard
): Result<TablatureScore> = runCatching {
    require(afterMeasure in 0..measureCount)
    require(clipboard.slices.isNotEmpty())
    val insertCount = clipboard.slices.size
    val newMeasureCount = measureCount + insertCount
    val (insertedEvents, insertedMarks, insertedNumberedNotationMarks) = materializeClipboard(
        clipboard = clipboard,
        startMeasure = afterMeasure + 1
    )
    val shiftedEvents = events.filter { it.notes.isNotEmpty() }.map { event ->
        if (event.measure > afterMeasure) event.copy(measure = event.measure + insertCount) else event
    }
    val shiftedMarks = chordMarks.map { mark ->
        if (mark.measure > afterMeasure) mark.copy(measure = mark.measure + insertCount) else mark
    }
    val shiftedNumberedNotationMarks = numberedNotationMarks.map { mark ->
        if (mark.measure > afterMeasure) mark.copy(measure = mark.measure + insertCount) else mark
    }
    val updatedSystemEnds = when {
        systemEndMeasures.isEmpty() -> emptyList()
        afterMeasure == measureCount -> systemEndMeasures.filter { it < measureCount } + newMeasureCount
        else -> systemEndMeasures
            .map { end -> if (end > afterMeasure) end + insertCount else end }
            .distinct()
            .sorted()
    }
    copy(
        measureCount = newMeasureCount,
        systemEndMeasures = updatedSystemEnds,
        chordMarks = (shiftedMarks + insertedMarks)
            .sortedWith(compareBy<TablatureChordMark> { it.measure }.thenBy { it.startTick }),
        numberedNotationMarks = (shiftedNumberedNotationMarks + insertedNumberedNotationMarks)
            .sortedWith(numberedNotationMarkOrder),
        events = completeMeasures(newMeasureCount, measureTicks, shiftedEvents + insertedEvents)
    )
}

internal fun TablatureScore.replaceSelection(
    startMeasure: Int,
    clipboard: TablatureMeasureClipboard
): Result<TablatureScore> = runCatching {
    require(startMeasure in 1..measureCount)
    require(clipboard.slices.isNotEmpty())
    val endMeasure = startMeasure + clipboard.slices.size - 1
    val targetRange = startMeasure..endMeasure
    val newMeasureCount = maxOf(measureCount, endMeasure)
    val (replacedEvents, replacedMarks, replacedNumberedNotationMarks) = materializeClipboard(
        clipboard = clipboard,
        startMeasure = startMeasure
    )
    val keptNumberedNotationMarks = numberedNotationMarks.filterNot { it.measure in targetRange }
    val keptEvents = events.filter { it.measure !in targetRange && it.notes.isNotEmpty() }
    val keptMarks = chordMarks.filterNot { it.measure in targetRange }
    val updatedSystemEnds = if (newMeasureCount > measureCount && systemEndMeasures.isNotEmpty()) {
        systemEndMeasures.filter { it < measureCount } + newMeasureCount
    } else {
        systemEndMeasures
    }
    copy(
        measureCount = newMeasureCount,
        systemEndMeasures = updatedSystemEnds,
        chordMarks = (keptMarks + replacedMarks)
            .sortedWith(compareBy<TablatureChordMark> { it.measure }.thenBy { it.startTick }),
        numberedNotationMarks = (keptNumberedNotationMarks + replacedNumberedNotationMarks)
            .sortedWith(numberedNotationMarkOrder),
        events = completeMeasures(newMeasureCount, measureTicks, keptEvents + replacedEvents)
    )
}

private fun TablatureScore.materializeClipboard(
    clipboard: TablatureMeasureClipboard,
    startMeasure: Int
): Triple<List<TablatureScoreEvent>, List<TablatureChordMark>, List<NumberedNotationScoreMark>> {
    val outEvents = mutableListOf<TablatureScoreEvent>()
    val outMarks = mutableListOf<TablatureChordMark>()
    val outNumberedNotationMarks = mutableListOf<NumberedNotationScoreMark>()
    val sourceMeasureTicks = clipboard.measureTicks.coerceAtLeast(1)
    clipboard.slices.forEachIndexed { offset, slice ->
        val targetMeasure = startMeasure + offset
        if (sourceMeasureTicks == measureTicks) {
            slice.events.forEach { event ->
                val clampedNotes = event.notes.map { note ->
                    note.durationTicks?.let { dur ->
                        note.copy(durationTicks = dur.coerceIn(1, measureTicks - event.startTick))
                    } ?: note
                }
                outEvents += event.copy(measure = targetMeasure, notes = clampedNotes)
            }
            slice.chordMarks.forEach { mark ->
                outMarks += mark.copy(measure = targetMeasure)
            }
            slice.numberedNotationMarks.forEach { mark ->
                outNumberedNotationMarks += mark.copy(measure = targetMeasure)
            }
        } else {
            val (scaledEvents, scaledMarks, scaledNumberedNotationMarks) = rescaleSingleMeasureContent(
                targetMeasure = targetMeasure,
                sourceEvents = slice.events,
                sourceMarks = slice.chordMarks,
                sourceNumberedNotationMarks = slice.numberedNotationMarks,
                sourceMeasureTicks = sourceMeasureTicks,
                sourceBeatUnit = clipboard.beatUnit,
                targetMeasureTicks = measureTicks,
                targetBeatUnit = beatUnit
            )
            outEvents += scaledEvents
            outMarks += scaledMarks
            outNumberedNotationMarks += scaledNumberedNotationMarks
        }
    }
    return Triple(outEvents, outMarks, outNumberedNotationMarks)
}
