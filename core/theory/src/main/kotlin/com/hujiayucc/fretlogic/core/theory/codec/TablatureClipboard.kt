package com.hujiayucc.fretlogic.core.theory.codec

internal fun TablatureScore.copySelection(measures: Set<Int>): Result<TablatureMeasureClipboard> = runCatching {
    require(measures.isNotEmpty()) { "Select at least one measure" }
    require(measures.all { it in 1..measureCount })
    val ordered = measures.sorted()
    val eventsByMeasure = clearOrphanArts(techniqueSpans.filter { it.start.measure !in measures }).events
        .filter { it.notes.isNotEmpty() }.groupBy { it.measure }
    val marksByMeasure = chordMarks.groupBy { it.measure }
    val numberedNotationMarksByMeasure = numberedNotationMarks.groupBy { it.measure }
    val instruments = measureInstruments.associate { it.measure to it.instruments }
    val copiedMeasure = ordered.mapIndexed { index, measure -> measure to (index + 1) }.toMap()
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
        TablatureMeasureSlice(events = barEvents, chordMarks = barMarks, numberedNotationMarks = barNumberedNotationMarks,
            instruments = instruments[measureNumber].orEmpty())
    }
    TablatureMeasureClipboard(
        measureTicks = measureTicks,
        ticksPerBeat = ticksPerBeat,
        beatUnit = beatUnit,
        slices = slices,
        techniqueSpans = techniqueSpans.mapNotNull { span ->
            val start = copiedMeasure[span.start.measure] ?: return@mapNotNull null
            val end = copiedMeasure[span.end.measure] ?: return@mapNotNull null
            span.copy(start = span.start.copy(measure = start), end = span.end.copy(measure = end))
        }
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
    val (insertedEvents, insertedMarks, insertedNumberedNotationMarks, insertedTechniqueSpans) = materializeClipboard(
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
    val shiftedTechniqueSpans = techniqueSpans.map { span ->
        fun shift(point: TablaturePosition) = if (point.measure > afterMeasure) {
            point.copy(measure = point.measure + insertCount)
        } else point
        span.copy(start = shift(span.start), end = shift(span.end))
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
        measureInstruments = (measureInstruments.map {
            if (it.measure > afterMeasure) it.copy(measure = it.measure + insertCount) else it
        } + clipboard.assignments(afterMeasure + 1)).sortedBy { it.measure },
        chordMarks = (shiftedMarks + insertedMarks)
            .sortedWith(compareBy<TablatureChordMark> { it.measure }.thenBy { it.startTick }),
        numberedNotationMarks = (shiftedNumberedNotationMarks + insertedNumberedNotationMarks)
            .sortedWith(numberedNotationMarkOrder),
        techniqueSpans = (shiftedTechniqueSpans + insertedTechniqueSpans).distinct(),
        events = completeMeasures(newMeasureCount, measureTicks, shiftedEvents + insertedEvents)
    ).also { it.validateTechniqueSpans() }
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
    val (replacedEvents, replacedMarks, replacedNumberedNotationMarks, replacedTechniqueSpans) = materializeClipboard(
        clipboard = clipboard,
        startMeasure = startMeasure
    )
    val keptNumberedNotationMarks = numberedNotationMarks.filterNot { it.measure in targetRange }
    val keptEvents = clearOrphanArts(techniqueSpans.filter { it.start.measure in targetRange }).events
        .filter { it.measure !in targetRange && it.notes.isNotEmpty() }
    val keptMarks = chordMarks.filterNot { it.measure in targetRange }
    val keptTechniqueSpans = techniqueSpans.filterNot { span ->
        span.start.measure in targetRange || span.end.measure in targetRange
    }
    val updatedSystemEnds = if (newMeasureCount > measureCount && systemEndMeasures.isNotEmpty()) {
        systemEndMeasures.filter { it < measureCount } + newMeasureCount
    } else {
        systemEndMeasures
    }
    copy(
        measureCount = newMeasureCount,
        systemEndMeasures = updatedSystemEnds,
        measureInstruments = (measureInstruments.filterNot { it.measure in targetRange } +
            clipboard.assignments(startMeasure)).sortedBy { it.measure },
        chordMarks = (keptMarks + replacedMarks)
            .sortedWith(compareBy<TablatureChordMark> { it.measure }.thenBy { it.startTick }),
        numberedNotationMarks = (keptNumberedNotationMarks + replacedNumberedNotationMarks)
            .sortedWith(numberedNotationMarkOrder),
        techniqueSpans = (keptTechniqueSpans + replacedTechniqueSpans).distinct(),
        events = completeMeasures(newMeasureCount, measureTicks, keptEvents + replacedEvents)
    ).also { it.validateTechniqueSpans() }
}

private fun TablatureMeasureClipboard.assignments(first: Int) = slices.mapIndexedNotNull { index, slice ->
    if (slice.instruments.isEmpty()) null else MeasureInstruments(first + index, slice.instruments)
}

private data class ClipboardContent(
    val events: List<TablatureScoreEvent>,
    val chords: List<TablatureChordMark>,
    val marks: List<NumberedNotationScoreMark>,
    val spans: List<TablatureTechniqueSpan>
)

private fun TablatureScore.materializeClipboard(
    clipboard: TablatureMeasureClipboard,
    startMeasure: Int
): ClipboardContent {
    val outEvents = mutableListOf<TablatureScoreEvent>()
    val outMarks = mutableListOf<TablatureChordMark>()
    val outNumberedNotationMarks = mutableListOf<NumberedNotationScoreMark>()
    val positions = mutableMapOf<TablaturePosition, TablaturePosition>()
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
                targetBeatUnit = beatUnit,
                positions = positions
            )
            outEvents += scaledEvents
            outMarks += scaledMarks
            outNumberedNotationMarks += scaledNumberedNotationMarks
        }
    }
    return ClipboardContent(outEvents, outMarks, outNumberedNotationMarks,
        clipboard.techniqueSpans.rescaleSpans(positions, sourceMeasureTicks, measureTicks, startMeasure - 1))
}
