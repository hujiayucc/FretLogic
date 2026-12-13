package com.hujiayucc.fretlogic.core.theory.codec

import kotlin.math.roundToInt

internal fun TablatureScore.changeMeter(numerator: Int, beatUnit: Int): Result<TablatureScore> = runCatching {
    require(numerator in 1..16) { "Time signature numerator is invalid" }
    require(beatUnit in setOf(2, 4, 8, 16)) { "Time signature denominator is invalid" }
    val newBeatsPerBar = numerator * 4f / beatUnit
    val exactMeasureTicks = newBeatsPerBar * ticksPerBeat
    val newMeasureTicks = exactMeasureTicks.roundToInt()
    require(newMeasureTicks > 0 && newMeasureTicks.toFloat() == exactMeasureTicks) {
        "The current beat resolution cannot represent this time signature"
    }
    if (numerator == timeSignatureNumerator && beatUnit == this.beatUnit) return@runCatching this

    val eventsByMeasure = events.filter { it.notes.isNotEmpty() }.groupBy { it.measure }
    val marksByMeasure = chordMarks.groupBy { it.measure }
    val numberedNotationMarksByMeasure = numberedNotationMarks.groupBy { it.measure }
    val rescaledEvents = mutableListOf<TablatureScoreEvent>()
    val rescaledChordMarks = mutableListOf<TablatureChordMark>()
    val rescaledNumberedNotationMarks = mutableListOf<NumberedNotationScoreMark>()
    val positions = mutableMapOf<TablaturePosition, TablaturePosition>()
    for (measure in 1..measureCount) {
        val (scaledEvents, scaledMarks, scaledNumberedNotationMarks) = rescaleSingleMeasureContent(
            targetMeasure = measure,
            sourceEvents = eventsByMeasure[measure].orEmpty(),
            sourceMarks = marksByMeasure[measure].orEmpty(),
            sourceNumberedNotationMarks = numberedNotationMarksByMeasure[measure].orEmpty(),
            sourceMeasureTicks = measureTicks,
            sourceBeatUnit = this.beatUnit,
            targetMeasureTicks = newMeasureTicks,
            targetBeatUnit = beatUnit,
            positions = positions
        )
        rescaledEvents += scaledEvents
        rescaledChordMarks += scaledMarks
        rescaledNumberedNotationMarks += scaledNumberedNotationMarks
    }
    copy(
        timeSignatureNumerator = numerator,
        beatUnit = beatUnit,
        beatsPerBar = newBeatsPerBar,
        measureTicks = newMeasureTicks,
        events = completeMeasures(measureCount, newMeasureTicks, rescaledEvents),
        chordMarks = rescaledChordMarks,
        numberedNotationMarks = rescaledNumberedNotationMarks,
        techniqueSpans = techniqueSpans.rescaleSpans(positions, measureTicks, newMeasureTicks)
    ).also { it.validateTechniqueSpans() }
}

internal fun List<TablatureTechniqueSpan>.rescaleSpans(
    positions: Map<TablaturePosition, TablaturePosition>, sourceTicks: Int, targetTicks: Int, offset: Int = 0
): List<TablatureTechniqueSpan> = map { span ->
    fun scale(at: TablaturePosition): TablaturePosition {
        val shifted = at.copy(measure = at.measure + offset)
        if (sourceTicks == targetTicks) return shifted
        // An onset may move past its rounded tick to avoid a same-string collision.
        if (at.stringNumber != null) return positions.getValue(shifted)
        return shifted.copy(tick = (at.tick.toFloat() * targetTicks / sourceTicks).roundToInt().coerceIn(0, targetTicks - 1))
    }
    val start = scale(span.start)
    var end = scale(span.end)
    if (start == end && start.stringNumber == null && start.tick + 1 < targetTicks) end = end.copy(tick = start.tick + 1)
    span.copy(start = start, end = end)
}

internal fun rescaleSingleMeasureContent(
    targetMeasure: Int,
    sourceEvents: List<TablatureScoreEvent>,
    sourceMarks: List<TablatureChordMark>,
    sourceNumberedNotationMarks: List<NumberedNotationScoreMark>,
    sourceMeasureTicks: Int,
    sourceBeatUnit: Int,
    targetMeasureTicks: Int,
    targetBeatUnit: Int,
    positions: MutableMap<TablaturePosition, TablaturePosition>
): Triple<List<TablatureScoreEvent>, List<TablatureChordMark>, List<NumberedNotationScoreMark>> {
    val lastTickByString = IntArray(7) { -1 }
    val notesAtTicks = mutableMapOf<Int, MutableList<TablatureNoteEvent>>()
    sourceEvents.sortedBy { it.startTick }.forEach { event ->
        event.notes.sortedBy { it.stringNumber }.forEach { note ->
            val preferredTick = (event.startTick.toFloat() * targetMeasureTicks / sourceMeasureTicks)
                .roundToInt()
                .coerceIn(0, targetMeasureTicks - 1)
            val tick = maxOf(preferredTick, lastTickByString[note.stringNumber] + 1)
            require(tick < targetMeasureTicks) {
                "The target time signature has too few beat slots for the measure notes"
            }
            lastTickByString[note.stringNumber] = tick
            val source = TablaturePosition(targetMeasure, event.startTick, note.stringNumber)
            positions[source] = source.copy(tick = tick)
            val scaledNote = note.durationTicks?.let { duration ->
                val scaled = if (sourceBeatUnit == targetBeatUnit) {
                    duration
                } else {
                    (duration.toFloat() * targetMeasureTicks / sourceMeasureTicks).roundToInt()
                }
                note.copy(durationTicks = scaled.coerceIn(1, targetMeasureTicks - tick))
            } ?: note
            notesAtTicks.getOrPut(tick) { mutableListOf() } += scaledNote
        }
    }
    val rescaledEvents = notesAtTicks.map { (tick, notes) ->
        val sortedNotes = notes.sortedBy { it.stringNumber }
        TablatureScoreEvent(
            measure = targetMeasure,
            startTick = tick,
            durationTicks = 1,
            art = if (sortedNotes.size == 1) sortedNotes.single().art else "CHORD",
            notes = sortedNotes
        )
    }
    val sortedMarks = sourceMarks.sortedBy { it.startTick }
    require(sortedMarks.size <= targetMeasureTicks) {
        "The target time signature has too few beat slots for the chord marks"
    }
    var lastMarkTick = -1
    val rescaledMarks = sortedMarks.mapIndexed { index, mark ->
        val preferredTick = (mark.startTick.toFloat() * targetMeasureTicks / sourceMeasureTicks).roundToInt()
        val upperTick = targetMeasureTicks - (sortedMarks.size - index)
        val tick = preferredTick.coerceIn(lastMarkTick + 1, upperTick)
        lastMarkTick = tick
        TablatureChordMark(targetMeasure, tick, mark.chordSymbol)
    }
    val rescaledNumberedNotationMarks = sourceNumberedNotationMarks.rescaleNumberedNotationMarks(sourceMeasureTicks, targetMeasureTicks)
        .map { it.copy(measure = targetMeasure) }
    return Triple(rescaledEvents, rescaledMarks, rescaledNumberedNotationMarks)
}
