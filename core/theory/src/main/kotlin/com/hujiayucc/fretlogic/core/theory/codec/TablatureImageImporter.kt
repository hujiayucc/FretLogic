package com.hujiayucc.fretlogic.core.theory.codec

import kotlin.math.abs
import kotlin.math.roundToInt
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.model.ChordQualitySpec
import kotlinx.serialization.Serializable

data class TablatureOcrToken(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

data class TablatureStaffSystem(
    val stringLineY: List<Float>,
    val measureBoundariesX: List<Float>
)

data class TablatureStemHint(
    val x: Float,
    val beats: Float,
    val isTriplet: Boolean = false
)

data class TablatureMeasureHint(
    val measure: Int,
    val openingRestBeats: Float = 0f,
    val stems: List<TablatureStemHint> = emptyList(),
    val wholeNoteX: Float? = null,
    val isConfirmedRest: Boolean = false,
    val rests: List<TablatureStemHint> = emptyList()
)

data class TablatureChordHint(
    val measure: Int,
    val x: Float,
    val name: String? = null,
    val stringFrets: List<Int?>
)

data class TablatureTechniqueHint(
    val measure: Int,
    val x: Float,
    val art: String,
    val stringNumber: Int? = null,
    val spanEndX: Float? = null
)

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

    fun withTimeSignature(numerator: Int, beatUnit: Int): Result<TablatureScore> = runCatching {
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
        for (measure in 1..measureCount) {
            val (scaledEvents, scaledMarks, scaledNumberedNotationMarks) = rescaleSingleMeasureContent(
                targetMeasure = measure,
                sourceEvents = eventsByMeasure[measure].orEmpty(),
                sourceMarks = marksByMeasure[measure].orEmpty(),
                sourceNumberedNotationMarks = numberedNotationMarksByMeasure[measure].orEmpty(),
                sourceMeasureTicks = measureTicks,
                sourceBeatUnit = this.beatUnit,
                targetMeasureTicks = newMeasureTicks,
                targetBeatUnit = beatUnit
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
            numberedNotationMarks = rescaledNumberedNotationMarks
        )
    }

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

    fun copyMeasures(measures: Set<Int>): Result<TablatureMeasureClipboard> = runCatching {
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

    fun withInsertedMeasuresAfter(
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

    fun withReplacedMeasuresFrom(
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

    private fun materializeClipboard(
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

    private fun rescaleSingleMeasureContent(
        targetMeasure: Int,
        sourceEvents: List<TablatureScoreEvent>,
        sourceMarks: List<TablatureChordMark>,
        sourceNumberedNotationMarks: List<NumberedNotationScoreMark>,
        sourceMeasureTicks: Int,
        sourceBeatUnit: Int,
        targetMeasureTicks: Int,
        targetBeatUnit: Int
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

@Serializable
data class TablatureImportPreview(
    val score: TablatureScore,
    val ignoredNumbers: Int,
    val confirmedRestMeasures: Set<Int> = emptySet(),
    val pageEndMeasures: List<Int> = emptyList()
)

object TablatureImageImporter {
    private val fretNumber = Regex("(?<![A-Za-z0-9])(?:0|[1-9]|1[0-9]|2[0-4])(?![A-Za-z0-9])")
    private val deadNoteSymbol = Regex("^[xX×]+$")
    private val rollNoteSymbol = Regex("^ROLL$", RegexOption.IGNORE_CASE)
    private val dashedSpanToken = Regex("^([a-z.]+)[-–—~_.]{2,}$")

    fun parse(
        tokens: List<TablatureOcrToken>,
        systems: List<TablatureStaffSystem>,
        bpm: Int = 96,
        timeSignatureNumerator: Int = 4,
        beatUnit: Int = 4,
        ticksPerBeat: Int = 4,
        measureHints: List<TablatureMeasureHint> = emptyList(),
        techniqueHints: List<TablatureTechniqueHint> = emptyList(),
        chords: List<TablatureChordHint> = emptyList()
    ): Result<TablatureImportPreview> = runCatching {
        require(bpm in 40..240) { "Tempo must be between 40 and 240 BPM" }
        require(timeSignatureNumerator in 1..16) { "Time signature numerator is invalid" }
        require(beatUnit in setOf(2, 4, 8, 16)) { "Time signature denominator is invalid" }
        require(ticksPerBeat in 1..16) { "Beat resolution is invalid" }
        require(systems.isNotEmpty()) { "No six-string tablature staff was detected" }
        require(chords.all { it.stringFrets.size == 6 }) { "Each chord hint must map 6 strings" }

        val beatsPerBar = timeSignatureNumerator * 4f / beatUnit
        val exactMeasureTicks = beatsPerBar * ticksPerBeat
        val measureTicks = exactMeasureTicks.toInt()
        require(measureTicks > 0 && measureTicks.toFloat() == exactMeasureTicks) {
            "The selected beat resolution cannot represent this time signature"
        }
        val rawNotes = mutableListOf<RawNote>()
        val techniqueMarkers = mutableListOf<TechniqueMarker>()
        var ignoredNumbers = 0
        var measureOffset = 0
        val systemEndMeasures = mutableListOf<Int>()

        systems.forEach { system ->
            require(system.stringLineY.size == 6) { "A tablature staff must have six string lines" }
            val boundaries = system.measureBoundariesX.distinct().sorted().zipWithNext()
            require(boundaries.isNotEmpty()) { "No measure bounds were detected" }
            val lineSpacing = system.stringLineY.zipWithNext { upper, lower -> lower - upper }
                .filter { it > 0f }
                .average()
                .toFloat()
            require(lineSpacing.isFinite() && lineSpacing > 0f) { "Invalid tablature line spacing" }

            tokens.forEach tokenLoop@{ token ->
                val tokenCenterY = (token.top + token.bottom) / 2f
                val tokenText = token.text.trim()
                val dashedSpanMatch = dashedSpanToken.matchEntire(tokenText.lowercase())
                techniqueFor(token.text)?.let { art ->
                    val isSpanToken = art in setOf("VIBRATO", "PALM_MUTE", "LET_RING", "TRILL", "HARMONIC")
                    val centerX = if (isSpanToken || dashedSpanMatch != null) token.left else (token.left + token.right) / 2f
                    val measureIndex = boundaries.indexOfFirst { (left, right) -> centerX >= left && centerX < right }
                    if (measureIndex >= 0 &&
                        tokenCenterY >= system.stringLineY.first() - 3.4f * lineSpacing &&
                        tokenCenterY <= system.stringLineY.last() + 0.6f * lineSpacing
                    ) {
                        val stringHint = system.stringLineY.indices.minByOrNull { idx ->
                            abs(system.stringLineY[idx] - tokenCenterY)
                        }?.takeIf { idx ->
                            abs(system.stringLineY[idx] - tokenCenterY) <= lineSpacing * 0.48f
                        }?.plus(1)
                        val spanEnd = when {
                            art == "VIBRATO" && token.right > token.left -> token.right
                            dashedSpanMatch != null && token.right > token.left -> token.right
                            else -> null
                        }
                        techniqueMarkers += TechniqueMarker(
                            measureIndex = measureOffset + measureIndex,
                            x = centerX,
                            art = art,
                            stringNumber = stringHint,
                            spanEndX = spanEnd
                        )
                    }
                }
                val lineIndex = system.stringLineY.indices.minByOrNull { index ->
                    abs(system.stringLineY[index] - tokenCenterY)
                }
                if (lineIndex == null ||
                    abs(system.stringLineY[lineIndex] - tokenCenterY) > lineSpacing * 0.48f
                ) return@tokenLoop

                val isRollToken = rollNoteSymbol.matches(tokenText)
                val isDeadToken = deadNoteSymbol.matches(tokenText)
                val matches = fretNumber.findAll(token.text).toList()
                if (matches.isEmpty() && !isDeadToken && !isRollToken) return@tokenLoop
                val tokenWidth = (token.right - token.left).coerceAtLeast(0f)
                if (isDeadToken || isRollToken) {
                    val centerX = (token.left + token.right) / 2f
                    val measureIndex = boundaries.indexOfFirst { (left, right) -> centerX >= left && centerX < right }
                    if (measureIndex >= 0) {
                        val (left, right) = boundaries[measureIndex]
                        val relative = ((centerX - left) / (right - left)).coerceIn(0f, 0.9999f)
                        rawNotes += RawNote(
                            measureIndex = measureOffset + measureIndex,
                            tick = (relative * measureTicks).toInt(),
                            x = centerX,
                            stringNumber = lineIndex + 1,
                            fret = 0,
                            lineSpacing = lineSpacing,
                            art = if (isRollToken) "ROLL" else "DEAD_NOTE"
                        )
                    }
                    return@tokenLoop
                }
                matches.forEach matchLoop@{ match ->
                    val centerInText = (match.range.first + match.range.last + 1f) / (2f * token.text.length)
                    val centerX = token.left + tokenWidth * centerInText
                    val measureIndex = boundaries.indexOfFirst { (left, right) ->
                        centerX >= left && centerX < right
                    }
                    if (measureIndex < 0) {
                        ignoredNumbers++
                        return@matchLoop
                    }

                    val (left, right) = boundaries[measureIndex]
                    val relative = ((centerX - left) / (right - left)).coerceIn(0f, 0.9999f)
                    val tick = (relative * measureTicks).toInt()
                    rawNotes += RawNote(
                        measureIndex = measureOffset + measureIndex,
                        tick = tick,
                        x = centerX,
                        stringNumber = lineIndex + 1,
                        fret = match.value.toInt(),
                        lineSpacing = lineSpacing
                    )
                }
            }
            measureOffset += boundaries.size
            systemEndMeasures += measureOffset
        }

        require(rawNotes.isNotEmpty()) { "No fret numbers aligned with a tablature string" }
        techniqueHints.forEach { hint ->
            if (hint.measure in 1..measureOffset) {
                techniqueMarkers += TechniqueMarker(
                    measureIndex = hint.measure - 1,
                    x = hint.x,
                    art = hint.art,
                    stringNumber = hint.stringNumber,
                    spanEndX = hint.spanEndX
                )
            }
        }

        val resolvedRawNotes = resolveChordCrossAndRollNotes(rawNotes.distinct(), chords, measureOffset)
        val hintsByMeasure = measureHints.associateBy { it.measure - 1 }
        val markersByMeasure = techniqueMarkers.distinct().groupBy { it.measureIndex }
        val onsets = resolvedRawNotes.groupBy { it.measureIndex }.flatMap { (measureIndex, readNotes) ->
            val notes = applyTechniques(readNotes, markersByMeasure[measureIndex].orEmpty())
            val columns = mutableListOf<MutableList<RawNote>>()
            for (note in notes.sortedBy { it.x }) {
                val column = columns.lastOrNull()
                if (column != null && note.x - column.first().x <= note.lineSpacing * 0.42f &&
                    column.none { it.stringNumber == note.stringNumber }
                ) {
                    column.add(note)
                } else {
                    columns.add(mutableListOf(note))
                }
            }
            require(columns.size <= measureTicks) { "Too many onsets for the beat resolution" }
            assignMeasureOnsets(
                measureIndex = measureIndex,
                columns = columns,
                hint = hintsByMeasure[measureIndex],
                beatsPerBar = beatsPerBar,
                ticksPerBeat = ticksPerBeat,
                measureTicks = measureTicks
            )
        }

        val confirmedRestMeasures = (1..measureOffset).filterTo(linkedSetOf()) { measure ->
            val hint = hintsByMeasure[measure - 1]
            hint?.isConfirmedRest == true && resolvedRawNotes.none { it.measureIndex == measure - 1 }
        }

        TablatureImportPreview(
            score = TablatureScore(
                bpm = bpm,
                timeSignatureNumerator = timeSignatureNumerator,
                beatUnit = beatUnit,
                beatsPerBar = beatsPerBar,
                ticksPerBeat = ticksPerBeat,
                measureTicks = measureTicks,
                measureCount = measureOffset,
                systemEndMeasures = systemEndMeasures,
                events = completeMeasures(measureOffset, measureTicks, onsets)
            ),
            ignoredNumbers = ignoredNumbers,
            confirmedRestMeasures = confirmedRestMeasures
        )
    }

    fun mergePages(pages: List<TablatureImportPreview>): Result<TablatureImportPreview> = runCatching {
        require(pages.isNotEmpty()) { "At least one page preview is required to merge" }
        if (pages.size == 1) return@runCatching pages.single()
        val first = pages.first().score
        var measureOffset = 0
        val systemEndMeasures = mutableListOf<Int>()
        val combinedEvents = mutableListOf<TablatureScoreEvent>()
        val combinedRestMeasures = linkedSetOf<Int>()
        val pageEndMeasures = mutableListOf<Int>()
        var ignoredSum = 0

        for (preview in pages) {
            val s = preview.score
            ignoredSum += preview.ignoredNumbers
            preview.confirmedRestMeasures.forEach { m -> combinedRestMeasures += measureOffset + m }
            for (event in s.events) {
                if (event.notes.isEmpty()) continue
                val scaledStart = if (s.measureTicks == first.measureTicks) {
                    event.startTick
                } else {
                    (event.startTick.toFloat() * first.measureTicks / s.measureTicks)
                        .roundToInt()
                        .coerceIn(0, first.measureTicks - 1)
                }
                val scaledDur = if (s.measureTicks == first.measureTicks) {
                    event.durationTicks
                } else {
                    (event.durationTicks.toFloat() * first.measureTicks / s.measureTicks)
                        .roundToInt()
                        .coerceIn(1, first.measureTicks - scaledStart)
                }
                combinedEvents += event.copy(
                    measure = measureOffset + event.measure,
                    startTick = scaledStart,
                    durationTicks = scaledDur
                )
            }
            systemEndMeasures += s.systemEndMeasures.ifEmpty { listOf(s.measureCount) }.map { measureOffset + it }
            pageEndMeasures += preview.pageEndMeasures.ifEmpty { listOf(s.measureCount) }.map { measureOffset + it }
            measureOffset += s.measureCount
        }

        TablatureImportPreview(
            score = first.copy(
                measureCount = measureOffset,
                systemEndMeasures = systemEndMeasures,
                events = completeMeasures(measureOffset, first.measureTicks, combinedEvents)
            ),
            ignoredNumbers = ignoredSum,
            confirmedRestMeasures = combinedRestMeasures,
            pageEndMeasures = pageEndMeasures
        )
    }

    private fun assignMeasureOnsets(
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

    private fun resolveChordCrossAndRollNotes(
        rawNotes: List<RawNote>,
        chords: List<TablatureChordHint>,
        measureCount: Int
    ): List<RawNote> {
        if (chords.isEmpty() && rawNotes.none { it.art == "ROLL" }) return rawNotes
        val chordsByMeasure = chords.groupBy { it.measure - 1 }
        val notesByMeasure = rawNotes.groupBy { it.measureIndex }
        var activeChord: TablatureChordHint? = null
        val resolved = mutableListOf<RawNote>()

        for (mIdx in 0 until measureCount) {
            val mChords = chordsByMeasure[mIdx].orEmpty().sortedBy { it.x }
            val mNotes = notesByMeasure[mIdx].orEmpty().sortedBy { it.x }

            fun chordForX(x: Float, spacing: Float): TablatureChordHint? {
                if (mChords.isEmpty()) return activeChord
                val prior = mChords.lastOrNull { it.x <= x + spacing * 0.45f }
                if (prior != null) return prior
                val first = mChords.first()
                return if (activeChord == null || first.x <= x + spacing * 2.2f) first else activeChord
            }

            val (rolls, regulars) = mNotes.partition { it.art == "ROLL" }
            for (note in regulars) {
                if (note.art != "DEAD_NOTE") {
                    resolved += note
                    continue
                }
                val chord = chordForX(note.x, note.lineSpacing)
                val fret = chord?.stringFrets?.getOrNull(6 - note.stringNumber)
                resolved += if (fret != null) note.copy(fret = fret, art = "PICK") else note
            }
            for ((_, group) in rolls.groupBy { (it.x / (it.lineSpacing * 0.4f).coerceAtLeast(1f)).roundToInt() }) {
                val anchor = group.first()
                val chord = chordForX(anchor.x, anchor.lineSpacing)
                if (chord != null) {
                    val mapped = group.mapNotNull { note ->
                        val fret = chord.stringFrets.getOrNull(6 - note.stringNumber) ?: return@mapNotNull null
                        note.copy(fret = fret, art = "ARP_ROLL")
                    }
                    if (mapped.isNotEmpty()) {
                        resolved += mapped
                    } else {
                        resolved += group.maxByOrNull { it.stringNumber }!!.copy(fret = 0, art = "DEAD_NOTE")
                    }
                } else {
                    val rep = group.firstOrNull { it.stringNumber == 5 } ?: group.maxByOrNull { it.stringNumber }!!
                    resolved += rep.copy(fret = 0, art = "DEAD_NOTE")
                }
            }
            if (mChords.isNotEmpty()) activeChord = mChords.last()
        }
        return resolved
    }

    private fun techniqueFor(text: String): String? {
        val normalized = text.trim().lowercase()
        val base = dashedSpanToken.matchEntire(normalized)?.groupValues?.get(1) ?: normalized
        return when (base.trimEnd('.')) {
            "h", "ho", "hammer" -> "HAMMER"
            "p", "po", "pull" -> "PULL"
            "t", "tap" -> "TAP"
            "sl", "s", "slide", "/", "\\" -> "SLIDE"
            "slur_arc" -> "SLUR_ARC"
            "slide_in", "/in" -> "SLIDE_IN"
            "slide_out", "\\out" -> "SLIDE_OUT"
            "bend_rel", "br" -> "BEND_UP_REL"
            "bend_hold", "bh" -> "BEND_HOLD_UP"
            "prebend_rel", "pb" -> "PREBEND_REL"
            "vib_bend", "vb" -> "VIB_BEND_TAIL"
            "bend_half", "1/2", "half" -> "BEND_HALF_UP"
            "bend_quarter", "1/4" -> "BEND_QUARTER"
            "full", "bend" -> "BEND_UP"
            "vib", "vibrato", "~", "～" -> "VIBRATO"
            "tr", "trill" -> "TRILL"
            "pm", "p.m", "palm_mute" -> "PALM_MUTE"
            "nh", "ah", "ph", "harm", "harmonic" -> "HARMONIC"
            "let_ring", "letring", "let ring", "tie" -> "LET_RING"
            "dead", "mute" -> "DEAD_NOTE"
            else -> null
        }
    }

    private fun applyTechniques(notes: List<RawNote>, rawMarkers: List<TechniqueMarker>): List<RawNote> {
        val applied = notes.filter { it.art != "PICK" }.associateWithTo(mutableMapOf()) { it.art }
        val spacing = notes.firstOrNull()?.lineSpacing ?: 16f
        val markers = normalizeSpanMarkers(rawMarkers, notes, spacing)
        val strings = notes.groupBy { it.stringNumber }.values.map { row -> row.sortedBy { it.x } }
        val sortedMarkers = markers.sortedBy { it.x }

        // Pass 1: Explicit single-note SLIDE_IN, SLIDE_OUT, and non-span HARMONIC hints
        for (marker in sortedMarkers) {
            val isHarmonicSpan = marker.art == "HARMONIC" && marker.spanEndX != null && marker.spanEndX > marker.x + spacing * 1.5f
            if (marker.art !in setOf("SLIDE_IN", "SLIDE_OUT", "HARMONIC") || isHarmonicSpan) continue
            val pool = if (marker.stringNumber != null) {
                notes.filter { it.stringNumber == marker.stringNumber }
            } else notes
            val target = pool.filter { note ->
                note !in applied && abs(note.x - marker.x) <= spacing * 1.4f && when (marker.art) {
                    "SLIDE_IN" -> note.x >= marker.x - spacing * 0.55f
                    "SLIDE_OUT" -> note.x <= marker.x + spacing * 0.55f
                    else -> true
                }
            }.minByOrNull { abs(it.x - marker.x) }
            if (target != null) applied[target] = marker.art
        }

        // Pass 1B: Bind explicit string-scoped or legato pairs (HAMMER, PULL, SLIDE)
        for (marker in sortedMarkers) {
            if (marker.art !in setOf("HAMMER", "PULL", "SLIDE")) continue
            val candidateRows = if (marker.stringNumber != null) {
                strings.filter { it.first().stringNumber == marker.stringNumber }
            } else {
                strings
            }
            val maxSpan = if (marker.art == "HAMMER" || marker.art == "PULL") 5.2f else 4.5f
            val pair = candidateRows.flatMap { it.zipWithNext() }
                .filter { (from, to) ->
                    val direction = to.fret - from.fret
                    to.x - from.x <= spacing * maxSpan &&
                        marker.x >= from.x - spacing * 0.65f && marker.x <= to.x + spacing * 0.65f &&
                        when (marker.art) {
                            "HAMMER" -> direction > 0
                            "PULL" -> direction < 0
                            else -> direction != 0
                        }
                }
                .filter { (_, to) -> to !in applied }
                .minByOrNull { (from, to) -> abs((from.x + to.x) / 2f - marker.x) }

            if (pair != null) {
                applied[pair.second] = marker.art
                continue
            }

            if (marker.art == "SLIDE") {
                val targetPool = if (marker.stringNumber != null) {
                    notes.filter { it.stringNumber == marker.stringNumber }
                } else {
                    notes
                }
                val rightNote = targetPool
                    .filter { note -> note !in applied && note.x >= marker.x && note.x - marker.x <= spacing * 2.0f }
                    .minByOrNull { it.x - marker.x }
                if (rightNote != null) {
                    val hasPrecedingOnSameString = notes.any {
                        it.stringNumber == rightNote.stringNumber && it.x < rightNote.x &&
                            rightNote.x - it.x <= spacing * 3.5f
                    }
                    applied[rightNote] = if (hasPrecedingOnSameString) "SLIDE" else "SLIDE_IN"
                    continue
                }
            }

            if (marker.art in setOf("HAMMER", "PULL") && marker.stringNumber == null) continue
            val fallback = (if (marker.stringNumber != null) {
                notes.filter { it.stringNumber == marker.stringNumber }
            } else notes)
                .filter { it !in applied && abs(marker.x - it.x) <= spacing * 1.5f }
                .minByOrNull { abs(marker.x - it.x) }
            if (fallback != null) applied[fallback] = marker.art
        }

        // Pass 1C: Resolve purely graphical slur/tie arches (⌒ / ︶) where OCR dropped or score omits H/P letters
        for (marker in sortedMarkers) {
            if (marker.art != "SLUR_ARC") continue
            val endX = marker.spanEndX ?: continue
            val preferredRows = if (marker.stringNumber != null) {
                val exact = strings.filter { it.first().stringNumber == marker.stringNumber }
                exact.ifEmpty { strings }
            } else strings
            fun matchesArcSpan(from: RawNote, to: RawNote): Boolean =
                to.x - from.x <= spacing * 5.6f &&
                    abs(from.x - marker.x) <= spacing * 1.25f &&
                    abs(to.x - endX) <= spacing * 1.25f
            val candidatePool = preferredRows.flatMap { it.zipWithNext() }
                .filter { (from, to) -> matchesArcSpan(from, to) }
                .ifEmpty {
                    strings.flatMap { it.zipWithNext() }.filter { (from, to) -> matchesArcSpan(from, to) }
                }
            val pair = candidatePool.minByOrNull { (from, to) ->
                abs(from.x - marker.x) + abs(to.x - endX)
            } ?: continue
            if (pair.second in applied) continue
            applied[pair.second] = when {
                pair.second.fret > pair.first.fret -> "HAMMER"
                pair.second.fret < pair.first.fret -> "PULL"
                else -> "LET_RING"
            }
        }

        // Pass 2: Bind vibrato markers (including span coverage)
        for (marker in sortedMarkers) {
            if (marker.art != "VIBRATO") continue
            val endX = marker.spanEndX
            val anchor = if (endX != null && endX > marker.x) {
                notes.filter { note ->
                    note.x >= marker.x - spacing * 2.5f && note.x <= endX
                }.minByOrNull { abs(marker.x - it.x) }
            } else {
                notes.filter { note ->
                    abs(marker.x - note.x) <= spacing * 2.5f
                }.minByOrNull { abs(marker.x - it.x) }
            }
            if (anchor != null && anchor !in applied) {
                applied[anchor] = "VIBRATO"
            }
        }

        // Pass 3: Bind multi-note spans (PALM_MUTE, LET_RING, TRILL, dashed HARMONIC) and individual bends / remaining techniques
        val spanArts = setOf("PALM_MUTE", "LET_RING", "TRILL", "HARMONIC")
        val bendArts = setOf("BEND_UP", "BEND_UP_REL", "BEND_HOLD_UP", "PREBEND_REL", "BEND_HALF_UP", "BEND_QUARTER", "VIB_BEND_TAIL")
        val skipArts = setOf("HAMMER", "PULL", "SLIDE", "SLIDE_IN", "SLIDE_OUT", "SLUR_ARC", "VIBRATO", "SPAN_DASH")
        for (marker in sortedMarkers) {
            if (marker.art in skipArts) continue
            val endX = marker.spanEndX
            if (marker.art in spanArts && endX != null && endX > marker.x + spacing * 1.5f) {
                notes.filter { note ->
                    note !in applied && note.x >= marker.x - spacing * 0.90f && note.x <= endX + spacing * 0.65f
                }.forEach { note -> applied[note] = marker.art }
                continue
            }
            if (marker.art == "HARMONIC") continue
            val isBend = marker.art in bendArts
            val maxRightSpan = if (isBend && endX != null) maxOf(spacing * 5.0f, endX - marker.x + spacing) else spacing * 5.0f
            val anchor = notes.filter { note ->
                val delta = marker.x - note.x
                val inRange = if (isBend) {
                    delta >= -spacing * 0.65f && delta <= maxRightSpan
                } else {
                    abs(delta) <= spacing * 1.5f
                }
                val alreadyBend = applied[note] in bendArts
                inRange && !(isBend && alreadyBend)
            }.minByOrNull { note ->
                val dist = abs(marker.x - note.x)
                if (applied[note] == null || applied[note] == "VIBRATO") dist else dist + spacing * 2f
            }
            if (anchor != null) {
                val existing = applied[anchor]
                applied[anchor] = if (existing == "VIBRATO" && marker.art in setOf("BEND_UP", "BEND_HOLD_UP", "VIB_BEND_TAIL")) {
                    "VIB_BEND_TAIL"
                } else {
                    marker.art
                }
            }
        }
        return notes.map { note -> note.copy(art = applied[note] ?: "PICK") }
    }

    private fun normalizeSpanMarkers(
        rawMarkers: List<TechniqueMarker>,
        notes: List<RawNote>,
        spacing: Float
    ): List<TechniqueMarker> {
        val bendArts = setOf("BEND_UP", "BEND_UP_REL", "BEND_HOLD_UP", "PREBEND_REL", "BEND_HALF_UP", "BEND_QUARTER", "VIB_BEND_TAIL")
        val result = rawMarkers.toMutableList()
        val consumedIndices = HashSet<Int>()

        // Expand PALM_MUTE / LET_RING / TRILL spans to trailing dashed lines
        for ((dIdx, dash) in result.withIndex()) {
            if (dash.art != "SPAN_DASH") continue
            val endX = dash.spanEndX ?: continue
            val ownerIdx = result.indices.firstOrNull { idx ->
                val m = result[idx]
                m.art in setOf("PALM_MUTE", "LET_RING", "TRILL", "HARMONIC") &&
                    m.x >= dash.x - spacing * 3.5f && m.x <= endX + spacing * 0.5f
            }
            if (ownerIdx != null) {
                val owner = result[ownerIdx]
                result[ownerIdx] = owner.copy(spanEndX = maxOf(owner.spanEndX ?: owner.x, endX))
            }
            consumedIndices += dIdx
        }

        // Reconcile bend tip OCR labels ('full', '1/2', '1/4') with geometric bend-arrow roots
        for (cIdx in result.indices) {
            if (cIdx in consumedIndices) continue
            val curve = result[cIdx]
            if (curve.art !in bendArts || curve.spanEndX == null) continue
            var refinedArt = curve.art
            for (lIdx in result.indices) {
                if (lIdx == cIdx || lIdx in consumedIndices) continue
                val lbl = result[lIdx]
                if (lbl.art in bendArts && lbl.spanEndX == null &&
                    lbl.x >= curve.x - spacing * 0.65f && lbl.x <= curve.spanEndX + spacing * 1.15f
                ) {
                    if (lbl.art == "BEND_HALF_UP" || lbl.art == "BEND_QUARTER") {
                        refinedArt = lbl.art
                    }
                    consumedIndices += lIdx
                }
            }
            result[cIdx] = curve.copy(art = refinedArt)
        }

        // Fuse long vibrato tails abutting a right-end bend peak into VIB_BEND_TAIL
        for (vIdx in result.indices) {
            if (vIdx in consumedIndices) continue
            val vib = result[vIdx]
            if (vib.art != "VIBRATO") continue
            val vibEnd = vib.spanEndX ?: vib.x
            val bIdx = result.indices.firstOrNull { idx ->
                idx !in consumedIndices && result[idx].art in bendArts &&
                    result[idx].x >= vib.x && result[idx].x <= vibEnd + spacing * 2.5f
            } ?: continue
            val bend = result[bIdx]
            val intermediateNote = notes.any { it.x > vib.x + spacing * 0.8f && it.x < bend.x - spacing * 0.45f }
            if (!intermediateNote) {
                result[vIdx] = vib.copy(art = "VIB_BEND_TAIL")
                consumedIndices += bIdx
            }
        }

        return result.filterIndexed { idx, _ -> idx !in consumedIndices }
    }

    private data class RawNote(
        val measureIndex: Int,
        val tick: Int,
        val x: Float,
        val stringNumber: Int,
        val fret: Int,
        val lineSpacing: Float,
        val art: String = "PICK"
    )

    private data class TechniqueMarker(
        val measureIndex: Int,
        val x: Float,
        val art: String,
        val stringNumber: Int? = null,
        val spanEndX: Float? = null
    )
}

private fun completeMeasures(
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
