package com.hujiayucc.fretlogic.core.theory.codec

import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.model.ChordQualitySpec
import kotlinx.serialization.Serializable

@Serializable
data class TablatureNoteEvent(
    val stringNumber: Int,
    val fret: Int,
    val art: String = "PICK",
    val velocity: Float = 0.85f,
    val chordReference: Boolean = false,
    /** Explicit per-note value in ticks. Null follows the onset's inferred duration. */
    val durationTicks: Int? = null
)

@Serializable
data class TablatureScoreEvent(
    val measure: Int,
    val startTick: Int,
    val durationTicks: Int,
    val art: String,
    val notes: List<TablatureNoteEvent>
)

@Serializable
data class TablatureChordMark(
    val measure: Int,
    val startTick: Int,
    val chordSymbol: String
)

@Serializable
data class TablatureMeasureSlice(
    val events: List<TablatureScoreEvent>,
    val chordMarks: List<TablatureChordMark>,
    val numberedNotationMarks: List<NumberedNotationScoreMark> = emptyList()
)

@Serializable
data class TablatureMeasureClipboard(
    val measureTicks: Int,
    val ticksPerBeat: Int,
    val beatUnit: Int,
    val slices: List<TablatureMeasureSlice>
)

@Serializable
data class TablatureScore(
    val bpm: Int,
    val timeSignatureNumerator: Int,
    val beatUnit: Int,
    val beatsPerBar: Float,
    val ticksPerBeat: Int,
    val measureTicks: Int,
    val measureCount: Int,
    val events: List<TablatureScoreEvent>,
    /** One-based final measure of each staff system in the source images. */
    val systemEndMeasures: List<Int> = emptyList(),
    val chordMarks: List<TablatureChordMark> = emptyList(),
    val numberedNotationMarks: List<NumberedNotationScoreMark> = emptyList()
) {
    fun beatStartTicks(): List<Int> {
        val ticksPerMeterBeat = ticksPerMeterBeat()
        return (0 until timeSignatureNumerator).map { it * ticksPerMeterBeat }
    }

    fun beatPositionTicks(): List<Int> {
        val ticksPerMeterBeat = ticksPerMeterBeat()
        val finalBeatStart = (timeSignatureNumerator - 1) * ticksPerMeterBeat
        return (0..finalBeatStart).toList()
    }

    fun beatPositionLabel(tick: Int): String {
        require(tick in 0 until measureTicks)
        val position = 1.0 + tick.toDouble() / ticksPerMeterBeat()
        return "%.3f".format(java.util.Locale.ROOT, position).trimEnd('0').trimEnd('.')
    }

    fun lastSelectableBeatTick(): Int = (timeSignatureNumerator - 1) * ticksPerMeterBeat()

    private fun ticksPerMeterBeat(): Int {
        require(timeSignatureNumerator > 0 && beatUnit in setOf(2, 4, 8, 16) && ticksPerBeat > 0)
        val scaledTicks = ticksPerBeat * 4
        require(scaledTicks % beatUnit == 0) {
            "The current beat resolution cannot represent each beat"
        }
        return scaledTicks / beatUnit
    }

    fun withEditedEvents(edited: List<TablatureScoreEvent>): Result<TablatureScore> = runCatching {
        copy(events = completeMeasures(measureCount, measureTicks, edited))
    }

    fun withNumberedNotationMark(mark: NumberedNotationScoreMark): Result<TablatureScore> = runCatching {
        val normalized = mark.validated(measureCount, measureTicks)
        copy(
            numberedNotationMarks = (numberedNotationMarks.filterNot { it.position() == normalized.position() } + normalized)
                .sortedWith(numberedNotationMarkOrder)
        )
    }

    fun withoutNumberedNotationMark(measure: Int, tick: Int, kind: NumberedNotationMarkKind): TablatureScore = copy(
        numberedNotationMarks = numberedNotationMarks.filterNot {
            it.measure == measure && it.startTick == tick && it.kind == kind
        }
    )

    fun withNumberedNotationMarksFrom(source: TablatureScore): TablatureScore = copy(
        numberedNotationMarks = source.numberedNotationMarks.filter { it.measure in 1..measureCount }
            .rescaleNumberedNotationMarks(source.measureTicks, measureTicks)
    )

    fun withNoteDuration(measure: Int, tick: Int, stringNumber: Int, durationTicks: Int): Result<TablatureScore> = runCatching {
        require(measure in 1..measureCount)
        require(tick in 0 until measureTicks)
        require(durationTicks in 1..(measureTicks - tick))
        var found = false
        val updated = events.map { event ->
            if (event.measure == measure && event.startTick == tick && event.notes.isNotEmpty()) {
                val notes = event.notes.map { note ->
                    if (note.stringNumber == stringNumber) {
                        found = true
                        note.copy(durationTicks = durationTicks)
                    } else note
                }
                event.copy(notes = notes)
            } else event
        }
        require(found) { "No note exists on the requested string and tick" }
        copy(events = completeMeasures(measureCount, measureTicks, updated))
    }

    fun withChordMark(
        mark: TablatureChordMark,
        customQualities: List<ChordQualitySpec> = emptyList()
    ): Result<TablatureScore> = runCatching {
        require(mark.measure in 1..measureCount)
        require(mark.startTick in 0 until measureTicks)
        val normalizedSymbol = mark.chordSymbol.trim()
        require(ChordParser.parse(normalizedSymbol, customQualities) != null) { "Unsupported chord symbol" }
        val normalizedMark = mark.copy(chordSymbol = normalizedSymbol)
        copy(
            chordMarks = (chordMarks.filterNot {
                it.measure == mark.measure && it.startTick == mark.startTick
            } + normalizedMark).sortedWith(compareBy<TablatureChordMark> { it.measure }.thenBy { it.startTick }),
            events = completeMeasures(measureCount, measureTicks, events)
        )
    }

    fun withMovedChordMark(
        measure: Int,
        fromTick: Int?,
        toTick: Int,
        chordSymbol: String,
        customQualities: List<ChordQualitySpec> = emptyList()
    ): Result<TablatureScore> = runCatching {
        require(measure in 1..measureCount)
        require(toTick in 0 until measureTicks)
        val normalizedSymbol = chordSymbol.trim()
        require(ChordParser.parse(normalizedSymbol, customQualities) != null) { "Unsupported chord symbol" }
        val filtered = chordMarks.filterNot { existing ->
            existing.measure == measure &&
                (existing.startTick == toTick || (fromTick != null && existing.startTick == fromTick))
        }
        copy(
            chordMarks = (filtered + TablatureChordMark(measure, toTick, normalizedSymbol))
                .sortedWith(compareBy<TablatureChordMark> { it.measure }.thenBy { it.startTick }),
            events = completeMeasures(measureCount, measureTicks, events)
        )
    }

    fun withoutChordMark(measure: Int, tick: Int): TablatureScore = copy(
        chordMarks = chordMarks.filterNot { it.measure == measure && it.startTick == tick }
    )

    fun chordMarksInMeasure(measure: Int): List<TablatureChordMark> =
        chordMarks.filter { it.measure == measure }.sortedBy { it.startTick }

    fun nextAvailableChordTick(measure: Int): Int {
        val used = chordMarks.asSequence()
            .filter { it.measure == measure }
            .map { it.startTick }
            .toHashSet()
        if (0 !in used) return 0
        val beats = beatStartTicks()
        val halfMeasureBeat = beats.getOrNull(beats.size / 2)
        if (halfMeasureBeat != null && halfMeasureBeat !in used) return halfMeasureBeat
        beats.firstOrNull { it !in used }?.let { return it }
        events.asSequence()
            .filter { it.measure == measure && it.notes.isNotEmpty() }
            .map { it.startTick }
            .sorted()
            .firstOrNull { it !in used }
            ?.let { return it }
        return (0 until measureTicks).firstOrNull { it !in used } ?: 0
    }

    fun chordMarkFor(measure: Int, tick: Int): TablatureChordMark? {
        val marksInMeasure = chordMarks.filter { it.measure == measure }.sortedBy { it.startTick }
        return marksInMeasure.lastOrNull { it.startTick <= tick } ?: marksInMeasure.firstOrNull()
    }

    /** Active chord at `(measure, tick)`, carrying forward the latest earlier measure chord when unset. */
    fun effectiveChordMarkFor(measure: Int, tick: Int): TablatureChordMark? =
        chordMarks
            .filter { it.measure < measure || (it.measure == measure && it.startTick <= tick) }
            .maxWithOrNull(compareBy<TablatureChordMark> { it.measure }.thenBy { it.startTick })
            ?: chordMarks.filter { it.measure == measure }.minByOrNull { it.startTick }

    fun withTimeSignature(numerator: Int, beatUnit: Int) = changeMeter(numerator, beatUnit)

    fun copyMeasures(measures: Set<Int>) = copySelection(measures)
    fun withInsertedMeasuresAfter(afterMeasure: Int, clipboard: TablatureMeasureClipboard) =
        insertSelection(afterMeasure, clipboard)
    fun withReplacedMeasuresFrom(startMeasure: Int, clipboard: TablatureMeasureClipboard) =
        replaceSelection(startMeasure, clipboard)

    fun withoutMeasure(measure: Int): Result<TablatureScore> = withoutMeasures(setOf(measure))

    fun withoutMeasures(measures: Set<Int>): Result<TablatureScore> = runCatching {
        require(measures.isNotEmpty()) { "Select at least one measure" }
        require(measures.all { it in 1..measureCount })
        val keptMeasures = (1..measureCount).filterNot { it in measures }
        if (keptMeasures.isEmpty()) {
            return@runCatching copy(
                measureCount = 1,
                events = completeMeasures(1, measureTicks, emptyList()),
                systemEndMeasures = systemEndMeasures.takeIf { it.isEmpty() } ?: listOf(1),
                chordMarks = emptyList(),
                numberedNotationMarks = emptyList()
            )
        }
        val indexMap = keptMeasures.mapIndexed { idx, oldMeasure -> oldMeasure to (idx + 1) }.toMap()
        val newMeasureCount = keptMeasures.size
        val shiftedEvents = events
            .filter { it.measure in indexMap && it.notes.isNotEmpty() }
            .map { event -> event.copy(measure = indexMap.getValue(event.measure)) }
        val shiftedSystemEnds = if (systemEndMeasures.isEmpty()) {
            emptyList()
        } else {
            systemEndMeasures
                .mapNotNull { end ->
                    keptMeasures.lastOrNull { it <= end }?.let(indexMap::getValue)
                }
                .distinct()
                .sorted()
        }
        val shiftedChordMarks = chordMarks
            .filter { it.measure in indexMap }
            .map { mark -> mark.copy(measure = indexMap.getValue(mark.measure)) }
        val shiftedNumberedNotationMarks = numberedNotationMarks
            .filter { it.measure in indexMap }
            .map { mark -> mark.copy(measure = indexMap.getValue(mark.measure)) }
        copy(
            measureCount = newMeasureCount,
            systemEndMeasures = shiftedSystemEnds,
            chordMarks = shiftedChordMarks,
            numberedNotationMarks = shiftedNumberedNotationMarks,
            events = completeMeasures(newMeasureCount, measureTicks, shiftedEvents)
        )
    }

    fun withClearedMeasures(measures: Set<Int>): Result<TablatureScore> = runCatching {
        require(measures.isNotEmpty()) { "Select at least one measure" }
        require(measures.all { it in 1..measureCount })
        val remainingEvents = events.filter { it.measure !in measures && it.notes.isNotEmpty() }
        val remainingMarks = chordMarks.filterNot { it.measure in measures }
        val remainingNumberedNotationMarks = numberedNotationMarks.filterNot { it.measure in measures }
        copy(
            events = completeMeasures(measureCount, measureTicks, remainingEvents),
            chordMarks = remainingMarks,
            numberedNotationMarks = remainingNumberedNotationMarks
        )
    }

    fun withNoteAt(
        measure: Int,
        tick: Int,
        stringNumber: Int,
        note: TablatureNoteEvent?
    ): Result<TablatureScore> = runCatching {
        require(measure in 1..measureCount)
        require(tick in 0 until measureTicks)
        require(stringNumber in 1..6)
        require(note == null || note.stringNumber == stringNumber)

        val eventsAtPosition = events.filter { it.measure == measure && it.startTick == tick }
        val notesAtPosition = eventsAtPosition.flatMap { it.notes }
            .filterNot { it.stringNumber == stringNumber }
        val updatedNotes = (notesAtPosition + listOfNotNull(note)).sortedBy { it.stringNumber }
        val remainingEvents = events.filterNot { it.measure == measure && it.startTick == tick }
        val updatedEvents = if (updatedNotes.isEmpty()) {
            remainingEvents
        } else {
            remainingEvents + TablatureScoreEvent(
                measure = measure,
                startTick = tick,
                durationTicks = 1,
                art = if (updatedNotes.size == 1) updatedNotes.single().art else "CHORD",
                notes = updatedNotes
            )
        }
        copy(events = completeMeasures(measureCount, measureTicks, updatedEvents))
    }

    fun withInsertedBeat(measure: Int, tick: Int): Result<TablatureScore> = runCatching {
        require(measure in 1..measureCount)
        require(tick in 0 until measureTicks)
        require(tick < measureTicks - 1) { "There is no beat slot after this position" }
        require(events.none {
            it.measure == measure && it.startTick == measureTicks - 1 && it.notes.isNotEmpty()
        }) { "The final beat slot is occupied" }
        require(chordMarks.none {
            it.measure == measure && it.startTick == measureTicks - 1
        }) { "The final beat slot has a chord mark" }
        require(numberedNotationMarks.none {
            it.measure == measure && it.startTick == measureTicks - 1 && !it.kind.atMeasureBoundary
        }) { "The final beat slot has a notation mark" }

        val shiftedEvents = events.filter { it.notes.isNotEmpty() }.map { event ->
            if (event.measure == measure && event.startTick >= tick) {
                val shiftedTick = event.startTick + 1
                event.copy(
                    startTick = shiftedTick,
                    notes = event.notes.map { note ->
                        note.durationTicks?.let { duration ->
                            note.copy(durationTicks = duration.coerceAtMost(measureTicks - shiftedTick))
                        } ?: note
                    }
                )
            } else event
        }
        val shiftedChordMarks = chordMarks.map { mark ->
            if (mark.measure == measure && mark.startTick >= tick) {
                mark.copy(startTick = (mark.startTick + 1).coerceAtMost(measureTicks - 1))
            } else mark
        }.sortedWith(compareBy<TablatureChordMark> { it.measure }.thenBy { it.startTick })
            .distinctBy { it.measure to it.startTick }
        val shiftedNumberedNotationMarks = numberedNotationMarks.map { mark ->
            if (mark.measure == measure && mark.startTick >= tick && !mark.kind.atMeasureBoundary) {
                mark.copy(startTick = mark.startTick + 1)
            } else mark
        }
        copy(
            events = completeMeasures(measureCount, measureTicks, shiftedEvents),
            chordMarks = shiftedChordMarks,
            numberedNotationMarks = shiftedNumberedNotationMarks
        )
    }

    fun withoutBeat(measure: Int, tick: Int): Result<TablatureScore> = runCatching {
        require(measure in 1..measureCount)
        require(tick in 0 until measureTicks)

        val shiftedEvents = events.filterNot {
            it.measure == measure && it.startTick == tick
        }.filter { it.notes.isNotEmpty() }.map { event ->
            if (event.measure == measure && event.startTick > tick) {
                event.copy(startTick = event.startTick - 1)
            } else event
        }
        val shiftedChordMarks = chordMarks.filterNot {
            it.measure == measure && it.startTick == tick
        }.map { mark ->
            if (mark.measure == measure && mark.startTick > tick) {
                mark.copy(startTick = mark.startTick - 1)
            } else mark
        }
        val shiftedNumberedNotationMarks = numberedNotationMarks.filterNot {
            it.measure == measure && it.startTick == tick && !it.kind.atMeasureBoundary
        }.map { mark ->
            if (mark.measure == measure && mark.startTick > tick && !mark.kind.atMeasureBoundary) {
                mark.copy(startTick = mark.startTick - 1)
            } else mark
        }
        copy(
            events = completeMeasures(measureCount, measureTicks, shiftedEvents),
            chordMarks = shiftedChordMarks,
            numberedNotationMarks = shiftedNumberedNotationMarks
        )
    }
}

internal fun completeMeasures(
    measureCount: Int,
    measureTicks: Int,
    events: List<TablatureScoreEvent>
): List<TablatureScoreEvent> {
    val onsetsByMeasure = events.filter { it.notes.isNotEmpty() }.groupBy { event ->
        require(event.measure in 1..measureCount && event.startTick in 0 until measureTicks)
        event.measure
    }
    return buildList {
        for (measure in 1..measureCount) {
            val onsets = onsetsByMeasure[measure].orEmpty().groupBy { it.startTick }.toSortedMap()
            val starts = onsets.keys.toList()
            val restTicks = starts.firstOrNull() ?: measureTicks
            if (restTicks > 0) add(TablatureScoreEvent(measure, 0, restTicks, "REST", emptyList()))
            starts.forEachIndexed { index, tick ->
                val onsetEvents = onsets.getValue(tick)
                val notes = onsetEvents.flatMap { it.notes }
                require(notes.distinctBy { it.stringNumber }.size == notes.size) {
                    "One note per string is allowed at each onset"
                }
                require(notes.all { it.stringNumber in 1..6 && it.fret in 0..24 })
                require(notes.all { it.durationTicks == null || it.durationTicks in 1..(measureTicks - tick) }) {
                    "A note value cannot extend beyond its measure"
                }
                val duration = (starts.getOrNull(index + 1) ?: measureTicks) - tick
                val art = if (notes.size == 1) notes.single().art else "CHORD"
                add(TablatureScoreEvent(measure, tick, duration, art, notes))
            }
        }
    }
}
