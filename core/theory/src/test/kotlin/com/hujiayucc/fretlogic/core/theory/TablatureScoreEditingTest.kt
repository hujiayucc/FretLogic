package com.hujiayucc.fretlogic.core.theory

import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureChordMark
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationMarkKind
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationScoreMark
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TablatureScoreEditingTest {
    @Test
    fun deletingANonFinalMeasureRemovesItsNotesAndShiftsFollowingMeasures() {
        val score = TablatureScore(
            bpm = 96,
            timeSignatureNumerator = 4,
            beatUnit = 4,
            beatsPerBar = 4f,
            ticksPerBeat = 4,
            measureTicks = 16,
            measureCount = 4,
            events = (1..4).map { measure ->
                TablatureScoreEvent(
                    measure = measure,
                    startTick = 0,
                    durationTicks = 16,
                    art = "PICK",
                    notes = listOf(TablatureNoteEvent(stringNumber = 1, fret = measure))
                )
            },
            systemEndMeasures = listOf(2, 4),
            numberedNotationMarks = listOf(
                NumberedNotationScoreMark(2, 4, NumberedNotationMarkKind.REPEAT_START),
                NumberedNotationScoreMark(3, 8, NumberedNotationMarkKind.DYNAMIC_F)
            )
        )

        val updated = score.withoutMeasure(2).getOrThrow()

        assertEquals(3, updated.measureCount)
        assertEquals(listOf(1 to 1, 2 to 3, 3 to 4), updated.events
            .filter { it.notes.isNotEmpty() }
            .map { it.measure to it.notes.single().fret })
        assertEquals(listOf(1, 3), updated.systemEndMeasures)
        assertEquals(listOf(NumberedNotationScoreMark(2, 8, NumberedNotationMarkKind.DYNAMIC_F)), updated.numberedNotationMarks)
        assertEquals(listOf(16, 16, 16), updated.events.groupBy { it.measure }
            .toSortedMap().values.map { measure -> measure.sumOf { it.durationTicks } })
    }

    @Test
    fun deletingTheOnlyMeasureLeavesOneBlankMeasure() {
        val score = TablatureScore(
            bpm = 96,
            timeSignatureNumerator = 4,
            beatUnit = 4,
            beatsPerBar = 4f,
            ticksPerBeat = 4,
            measureTicks = 16,
            measureCount = 1,
            events = listOf(noteEvent(1, 0, 1, 3)),
            systemEndMeasures = listOf(1)
        )

        val updated = score.withoutMeasure(1).getOrThrow()
        assertEquals(1, updated.measureCount)
        assertEquals(listOf(1), updated.systemEndMeasures)
        assertEquals(1, updated.events.size)
        assertTrue(updated.events.single().notes.isEmpty())
        assertEquals(16, updated.events.single().durationTicks)
    }

    @Test
    fun beatPositionsStopAtTheNumeratorForEachTimeSignature() {
        val score = TablatureScore(
            bpm = 96,
            timeSignatureNumerator = 4,
            beatUnit = 8,
            beatsPerBar = 2f,
            ticksPerBeat = 4,
            measureTicks = 8,
            measureCount = 1,
            events = emptyList()
        )

        assertEquals(listOf(0, 2, 4, 6), score.beatStartTicks())
    }

    @Test
    fun beatPositionSubdivisionsCanBeSelectedButStopAtTheLastBeat() {
        val score = TablatureScore(
            bpm = 96,
            timeSignatureNumerator = 4,
            beatUnit = 4,
            beatsPerBar = 4f,
            ticksPerBeat = 4,
            measureTicks = 16,
            measureCount = 1,
            events = emptyList()
        )

        assertEquals((0..12).toList(), score.beatPositionTicks())
        assertEquals("1.25", score.beatPositionLabel(1))
        assertEquals("4", score.beatPositionLabel(score.lastSelectableBeatTick()))
        assertEquals(12, score.lastSelectableBeatTick())
    }

    @Test
    fun oneMeasureCanHoldSeveralChordMarksAndTheyFollowMeterChanges() {
        val score = scoreWithNotes(measureCount = 1, measureTicks = 16, events = emptyList())
            .withChordMark(TablatureChordMark(1, 0, "C"))
            .getOrThrow()
            .withChordMark(TablatureChordMark(1, 8, "Am"))
            .getOrThrow()

        assertEquals(listOf(0, 8), score.chordMarks.map { it.startTick })
        val changed = score.withTimeSignature(4, 8).getOrThrow()
        assertEquals(listOf(0, 4), changed.chordMarks.map { it.startTick })
        assertEquals("Am", changed.chordMarks.last().chordSymbol)
    }

    @Test
    fun numberedNotationMarksFollowMeasureClipboardAndTimeSignatureChanges() {
        val score = scoreWithNotes(measureCount = 2, measureTicks = 16, events = emptyList())
            .withNumberedNotationMark(NumberedNotationScoreMark(1, 0, NumberedNotationMarkKind.FIRST_ENDING)).getOrThrow()
            .withNumberedNotationMark(NumberedNotationScoreMark(2, 8, NumberedNotationMarkKind.TEMPO, "120")).getOrThrow()

        val clipboard = score.copyMeasures(setOf(2)).getOrThrow()
        assertEquals(listOf(NumberedNotationScoreMark(0, 8, NumberedNotationMarkKind.TEMPO, "120")), clipboard.slices.single().numberedNotationMarks)
        val inserted = score.withInsertedMeasuresAfter(0, clipboard).getOrThrow()
        assertEquals(
            listOf(
                NumberedNotationScoreMark(1, 8, NumberedNotationMarkKind.TEMPO, "120"),
                NumberedNotationScoreMark(2, 0, NumberedNotationMarkKind.FIRST_ENDING),
                NumberedNotationScoreMark(3, 8, NumberedNotationMarkKind.TEMPO, "120")
            ),
            inserted.numberedNotationMarks
        )
        val changedMeter = inserted.withTimeSignature(2, 4).getOrThrow()
        assertEquals(listOf(4, 0, 4), changedMeter.numberedNotationMarks.map { it.startTick })
    }

    @Test
    fun deletingTheFirstBeatKeepsMeasureBoundaryNotationMarks() {
        val score = scoreWithNotes(measureCount = 1, measureTicks = 16, events = emptyList())
            .withNumberedNotationMark(NumberedNotationScoreMark(1, 0, NumberedNotationMarkKind.REPEAT_START)).getOrThrow()
            .withNumberedNotationMark(NumberedNotationScoreMark(1, 0, NumberedNotationMarkKind.FINAL_BARLINE)).getOrThrow()

        val updated = score.withoutBeat(1, 0).getOrThrow()

        assertEquals(
            listOf(
                NumberedNotationScoreMark(1, 0, NumberedNotationMarkKind.REPEAT_START),
                NumberedNotationScoreMark(1, 0, NumberedNotationMarkKind.FINAL_BARLINE)
            ),
            updated.numberedNotationMarks
        )
    }

    @Test
    fun chordReferenceUsesTheOnlyOrNearestEarlierChordInItsMeasure() {
        val score = scoreWithNotes(measureCount = 1, measureTicks = 16, events = emptyList())
            .withChordMark(TablatureChordMark(1, 8, "Am"))
            .getOrThrow()

        assertEquals("Am", score.chordMarkFor(1, 0)?.chordSymbol)

        val changed = score.withChordMark(TablatureChordMark(1, 12, "F")).getOrThrow()
        assertEquals("Am", changed.chordMarkFor(1, 10)?.chordSymbol)
        assertEquals("F", changed.chordMarkFor(1, 12)?.chordSymbol)
        assertEquals(null, changed.chordMarkFor(2, 0))
    }

    @Test
    fun effectiveChordMarkCarriesAcrossMeasuresUntilReplaced() {
        val score = scoreWithNotes(measureCount = 3, measureTicks = 16, events = emptyList())
            .withChordMark(TablatureChordMark(1, 0, "C"))
            .getOrThrow()
            .withChordMark(TablatureChordMark(3, 8, "G"))
            .getOrThrow()

        assertEquals(null, score.chordMarkFor(2, 0))
        assertEquals("C", score.effectiveChordMarkFor(1, 0)?.chordSymbol)
        assertEquals("C", score.effectiveChordMarkFor(2, 0)?.chordSymbol)
        assertEquals("C", score.effectiveChordMarkFor(2, 12)?.chordSymbol)
        assertEquals("G", score.effectiveChordMarkFor(3, 8)?.chordSymbol)
    }

    @Test
    fun movingAddingAndRescalingMultipleChordsInsideOneMeasurePreservesOrder() {
        val empty = scoreWithNotes(measureCount = 1, measureTicks = 16, events = emptyList())
        assertEquals(0, empty.nextAvailableChordTick(1))

        val withFirst = empty.withChordMark(TablatureChordMark(1, 0, " C ")).getOrThrow()
        assertEquals("C", withFirst.chordMarks.single().chordSymbol)
        assertEquals(8, withFirst.nextAvailableChordTick(1))

        val withTwo = withFirst.withMovedChordMark(1, fromTick = null, toTick = 8, chordSymbol = "G").getOrThrow()
        assertEquals(listOf(0 to "C", 8 to "G"), withTwo.chordMarksInMeasure(1).map { it.startTick to it.chordSymbol })
        assertEquals(4, withTwo.nextAvailableChordTick(1))

        val withThree = withTwo.withMovedChordMark(1, fromTick = null, toTick = 4, chordSymbol = "Am").getOrThrow()
        assertEquals(12, withThree.nextAvailableChordTick(1))

        val movedSecond = withThree.withMovedChordMark(1, fromTick = 8, toTick = 12, chordSymbol = "F").getOrThrow()
        assertEquals(
            listOf(0 to "C", 4 to "Am", 12 to "F"),
            movedSecond.chordMarksInMeasure(1).map { it.startTick to it.chordSymbol }
        )

        val closeChords = empty
            .withChordMark(TablatureChordMark(1, 14, "C")).getOrThrow()
            .withChordMark(TablatureChordMark(1, 15, "G")).getOrThrow()
        val rescaled = closeChords.withTimeSignature(2, 4).getOrThrow()
        assertEquals(listOf(6 to "C", 7 to "G"), rescaled.chordMarksInMeasure(1).map { it.startTick to it.chordSymbol })
        assertTrue(empty.withChordMark(TablatureChordMark(1, 15, "G")).getOrThrow().withInsertedBeat(1, 0).isFailure)
    }

    @Test
    fun copyCutPasteAndClearMultipleMeasuresWithChordInheritanceAndMeterScaling() {
        val base = TablatureScore(
            bpm = 100,
            timeSignatureNumerator = 4,
            beatUnit = 4,
            beatsPerBar = 4f,
            ticksPerBeat = 4,
            measureTicks = 16,
            measureCount = 4,
            events = listOf(
                noteEvent(1, 0, 1, 0),
                TablatureScoreEvent(2, 0, 16, "PICK", listOf(TablatureNoteEvent(2, 0, chordReference = true))),
                noteEvent(3, 8, 1, 3),
                noteEvent(4, 0, 1, 5)
            ),
            systemEndMeasures = listOf(2, 4),
            chordMarks = listOf(
                TablatureChordMark(1, 0, "C"),
                TablatureChordMark(3, 0, "Am"),
                TablatureChordMark(3, 12, "G")
            )
        ).let { it.withEditedEvents(it.events).getOrThrow() }

        val copiedNonContiguous = base.copyMeasures(setOf(2, 4)).getOrThrow()
        assertEquals(2, copiedNonContiguous.slices.size)
        assertEquals(listOf(0 to "C"), copiedNonContiguous.slices[0].chordMarks.map { it.startTick to it.chordSymbol })
        assertTrue(copiedNonContiguous.slices[1].chordMarks.isEmpty())

        val inserted = base.withInsertedMeasuresAfter(2, copiedNonContiguous).getOrThrow()
        assertEquals(6, inserted.measureCount)
        assertEquals(listOf(2, 6), inserted.systemEndMeasures)
        assertTrue(inserted.events.any { it.measure == 3 && it.notes.any { n -> n.chordReference } })
        assertEquals(5, inserted.events.first { it.measure == 4 && it.notes.isNotEmpty() }.notes.single().fret)
        assertEquals(listOf("Am", "G"), inserted.chordMarksInMeasure(5).map { it.chordSymbol })

        val replacedPastEnd = base.withReplacedMeasuresFrom(4, copiedNonContiguous).getOrThrow()
        assertEquals(5, replacedPastEnd.measureCount)
        assertEquals(listOf(2, 5), replacedPastEnd.systemEndMeasures)
        assertEquals(5, replacedPastEnd.events.first { it.measure == 5 && it.notes.isNotEmpty() }.notes.single().fret)

        val cleared = base.withClearedMeasures(setOf(1, 3)).getOrThrow()
        assertEquals(4, cleared.measureCount)
        assertTrue(cleared.events.filter { it.measure in setOf(1, 3) }.all { it.notes.isEmpty() })
        assertTrue(cleared.chordMarksInMeasure(1).isEmpty() && cleared.chordMarksInMeasure(3).isEmpty())
        assertEquals(5, cleared.events.first { it.measure == 4 && it.notes.isNotEmpty() }.notes.single().fret)

        val deletedSome = base.withoutMeasures(setOf(2, 4)).getOrThrow()
        assertEquals(2, deletedSome.measureCount)
        assertEquals(listOf(1, 2), deletedSome.systemEndMeasures)
        assertEquals(0, deletedSome.events.first { it.measure == 1 && it.notes.isNotEmpty() }.notes.single().fret)
        assertEquals(3, deletedSome.events.first { it.measure == 2 && it.notes.isNotEmpty() }.notes.single().fret)

        val deletedAll = base.withoutMeasures(setOf(1, 2, 3, 4)).getOrThrow()
        assertEquals(1, deletedAll.measureCount)
        assertTrue(deletedAll.events.all { it.notes.isEmpty() })
        assertTrue(deletedAll.chordMarks.isEmpty())

        val copiedBarThree = base.copyMeasures(setOf(3)).getOrThrow()
        val threeFour = base.withTimeSignature(3, 4).getOrThrow()
        val pastedDifferentMeter = threeFour.withInsertedMeasuresAfter(4, copiedBarThree).getOrThrow()
        assertEquals(5, pastedDifferentMeter.measureCount)
        assertEquals(12, pastedDifferentMeter.measureTicks)
        assertEquals(listOf("Am", "G"), pastedDifferentMeter.chordMarksInMeasure(5).map { it.chordSymbol })
        assertTrue(pastedDifferentMeter.events.any { it.measure == 5 && it.notes.isNotEmpty() })
    }

    @Test
    fun chordReferenceNotesAreStoredAsXWithoutLosingTheEnteredFretModel() {
        val score = scoreWithNotes(measureCount = 1, measureTicks = 16, events = emptyList())
            .withChordMark(TablatureChordMark(1, 0, "C"))
            .getOrThrow()
            .withNoteAt(1, 4, 2, TablatureNoteEvent(2, 0, chordReference = true))
            .getOrThrow()

        val reference = score.events.single { it.startTick == 4 }.notes.single()
        assertTrue(reference.chordReference)
        assertEquals(0, reference.fret)
        assertEquals("C", score.chordMarks.single().chordSymbol)
    }

    @Test
    fun changingFromFourFourToFourEightShortensEachMeasureAndRescalesItsNotes() {
        val score = TablatureScore(
            bpm = 96,
            timeSignatureNumerator = 4,
            beatUnit = 4,
            beatsPerBar = 4f,
            ticksPerBeat = 4,
            measureTicks = 16,
            measureCount = 2,
            events = listOf(
                noteEvent(measure = 1, tick = 4, stringNumber = 1, fret = 3),
                noteEvent(measure = 1, tick = 12, stringNumber = 2, fret = 5),
                noteEvent(measure = 2, tick = 8, stringNumber = 1, fret = 7)
            )
        )

        val updated = score.withTimeSignature(4, 8).getOrThrow()

        assertEquals(4, updated.timeSignatureNumerator)
        assertEquals(8, updated.beatUnit)
        assertEquals(2f, updated.beatsPerBar)
        assertEquals(8, updated.measureTicks)
        assertEquals(listOf(1 to 2, 1 to 6, 2 to 4), updated.events
            .filter { it.notes.isNotEmpty() }
            .map { it.measure to it.startTick })
        assertEquals(listOf(8, 8), updated.events.groupBy { it.measure }
            .toSortedMap().values.map { events -> events.sumOf { it.durationTicks } })
    }

    @Test
    fun meterChangeFailsIfTheNewMeasureCannotRepresentEveryStringNote() {
        val score = TablatureScore(
            bpm = 96,
            timeSignatureNumerator = 4,
            beatUnit = 4,
            beatsPerBar = 4f,
            ticksPerBeat = 4,
            measureTicks = 16,
            measureCount = 1,
            events = listOf(
                noteEvent(1, 1, 1, 1),
                noteEvent(1, 4, 1, 2)
            )
        )

        assertTrue(score.withTimeSignature(1, 16).isFailure)
    }

    @Test
    fun addingANotePastTheLastTickRequiresAddingAMeasureFirst() {
        val score = TablatureScore(
            bpm = 96,
            timeSignatureNumerator = 4,
            beatUnit = 4,
            beatsPerBar = 4f,
            ticksPerBeat = 4,
            measureTicks = 16,
            measureCount = 1,
            events = emptyList(),
            systemEndMeasures = listOf(1)
        )

        assertTrue(score.withNoteAt(1, 16, 1, TablatureNoteEvent(1, 5)).isFailure)
    }

    @Test
    fun changingOneChordToneValueKeepsOtherNotesAtThatOnset() {
        val score = scoreWithNotes(
            measureCount = 1,
            measureTicks = 16,
            events = listOf(
                TablatureScoreEvent(
                    measure = 1,
                    startTick = 2,
                    durationTicks = 14,
                    art = "CHORD",
                    notes = listOf(TablatureNoteEvent(1, 3), TablatureNoteEvent(2, 5))
                ),
                noteEvent(1, 10, 3, 7)
            )
        )

        val updated = score.withNoteDuration(1, 2, 1, 2).getOrThrow()

        val chord = updated.events.single { it.measure == 1 && it.startTick == 2 }
        val selectedTone = chord.notes.single { it.stringNumber == 1 }
        val otherTone = chord.notes.single { it.stringNumber == 2 }
        val following = updated.events.single { it.measure == 1 && it.startTick == 10 }
        assertEquals(2, selectedTone.durationTicks)
        assertEquals(null, otherTone.durationTicks)
        assertEquals(2, chord.startTick)
        assertEquals(10, following.startTick)
    }

    @Test
    fun editingOneStringKeepsOtherNotesAtTheSameBeat() {
        val score = scoreWithNotes(
            measureCount = 1,
            measureTicks = 8,
            events = listOf(
                TablatureScoreEvent(
                    measure = 1,
                    startTick = 2,
                    durationTicks = 6,
                    art = "CHORD",
                    notes = listOf(
                        TablatureNoteEvent(stringNumber = 1, fret = 3),
                        TablatureNoteEvent(stringNumber = 2, fret = 5)
                    )
                ),
                noteEvent(measure = 1, tick = 5, stringNumber = 3, fret = 9)
            )
        )

        val edited = score.withNoteAt(1, 2, 1, TablatureNoteEvent(1, 7, "HAMMER")).getOrThrow()
        val editedNotes = edited.events.single { it.startTick == 2 }.notes
        assertEquals(listOf(1 to 7, 2 to 5), editedNotes.map { it.stringNumber to it.fret })
        assertEquals(5, edited.events.single { it.notes.any { note -> note.stringNumber == 3 } }.startTick)

        val remaining = edited.withNoteAt(1, 2, 1, null).getOrThrow()
        assertEquals(listOf(2 to 5), remaining.events.single { it.startTick == 2 }.notes
            .map { it.stringNumber to it.fret })
    }

    @Test
    fun insertingAndDeletingBeatSlotsShiftsFollowingNotes() {
        val score = scoreWithNotes(
            measureCount = 1,
            measureTicks = 8,
            events = listOf(
                noteEvent(1, 2, 1, 1),
                noteEvent(1, 5, 2, 3)
            )
        )

        val inserted = score.withInsertedBeat(1, 2).getOrThrow()
        assertEquals(listOf(3, 6), inserted.events.filter { it.notes.isNotEmpty() }.map { it.startTick })

        val restored = inserted.withoutBeat(1, 2).getOrThrow()
        assertEquals(listOf(2, 5), restored.events.filter { it.notes.isNotEmpty() }.map { it.startTick })
        assertTrue(scoreWithNotes(1, 8, listOf(noteEvent(1, 7, 1, 0)))
            .withInsertedBeat(1, 0).isFailure)
        assertTrue(score.withInsertedBeat(1, 7).isFailure)
    }

    @Test
    fun insertingBeatsAndShorteningTimeSignatureClampNoteDurationsInsideMeasure() {
        val quarterAtBeatFour = TablatureScoreEvent(
            measure = 1,
            startTick = 12,
            durationTicks = 4,
            art = "PICK",
            notes = listOf(TablatureNoteEvent(1, 5, durationTicks = 4))
        )
        val fourFour = scoreWithNotes(measureCount = 1, measureTicks = 16, events = listOf(quarterAtBeatFour))

        val threeFour = fourFour.withTimeSignature(3, 4).getOrThrow()
        val threeFourNote = threeFour.events.single { it.notes.isNotEmpty() }.notes.single()
        assertEquals(12, threeFour.measureTicks)
        assertEquals(3, threeFourNote.durationTicks)

        val fourEight = fourFour.withTimeSignature(4, 8).getOrThrow()
        val fourEightEvent = fourEight.events.single { it.notes.isNotEmpty() }
        assertEquals(6, fourEightEvent.startTick)
        assertEquals(2, fourEightEvent.notes.single().durationTicks)

        val nearEnd = TablatureScoreEvent(
            measure = 1,
            startTick = 14,
            durationTicks = 2,
            art = "PICK",
            notes = listOf(TablatureNoteEvent(1, 3, durationTicks = 2))
        )
        val shifted = scoreWithNotes(1, 16, listOf(nearEnd)).withInsertedBeat(1, 14).getOrThrow()
        val shiftedEvent = shifted.events.single { it.notes.isNotEmpty() }
        assertEquals(15, shiftedEvent.startTick)
        assertEquals(1, shiftedEvent.notes.single().durationTicks)
    }

    @Test
    fun insertingAndDeletingBeatsMovesChordMarksTogetherWithNotes() {
        val score = scoreWithNotes(
            measureCount = 1,
            measureTicks = 16,
            events = listOf(
                noteEvent(1, 0, 1, 0),
                noteEvent(1, 8, 2, 1)
            )
        )
            .withChordMark(TablatureChordMark(1, 0, "C")).getOrThrow()
            .withChordMark(TablatureChordMark(1, 8, "Am")).getOrThrow()

        val inserted = score.withInsertedBeat(1, 4).getOrThrow()
        assertEquals(listOf(0, 9), inserted.chordMarks.map { it.startTick })
        assertEquals(listOf("C", "Am"), inserted.chordMarks.map { it.chordSymbol })

        val deletedMid = inserted.withoutBeat(1, 4).getOrThrow()
        assertEquals(listOf(0, 8), deletedMid.chordMarks.map { it.startTick })

        val deletedOnMark = deletedMid.withoutBeat(1, 8).getOrThrow()
        assertEquals(listOf(TablatureChordMark(1, 0, "C")), deletedOnMark.chordMarks)
    }

    private fun scoreWithNotes(
        measureCount: Int,
        measureTicks: Int,
        events: List<TablatureScoreEvent>
    ) = TablatureScore(
        bpm = 96,
        timeSignatureNumerator = 4,
        beatUnit = 4,
        beatsPerBar = 4f,
        ticksPerBeat = 4,
        measureTicks = measureTicks,
        measureCount = measureCount,
        events = events
    )

    private fun noteEvent(measure: Int, tick: Int, stringNumber: Int, fret: Int) =
        TablatureScoreEvent(
            measure = measure,
            startTick = tick,
            durationTicks = 1,
            art = "PICK",
            notes = listOf(TablatureNoteEvent(stringNumber, fret))
        )
}
