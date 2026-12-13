package com.hujiayucc.fretlogic.core.transcribe

import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.model.InstrumentId.*
import com.hujiayucc.fretlogic.core.transcribe.api.*
import com.hujiayucc.fretlogic.core.transcribe.mapping.RecomputeConflictReason
import com.hujiayucc.fretlogic.core.transcribe.mapping.ScoreRebaseResult
import com.hujiayucc.fretlogic.core.transcribe.mapping.TranscriptionScoreRebaser
import com.hujiayucc.fretlogic.core.transcribe.mapping.ViterbiTabMapper
import com.hujiayucc.fretlogic.core.transcribe.postprocess.DefaultGuitarNoteCleaner
import com.hujiayucc.fretlogic.core.transcribe.rhythm.DefaultRhythmQuantizer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class TranscriptionScoreRebaserTest {
    private val standard = TranscriptionConfig()
    private val halfStepDown = standard.copy(tuningMidi = listOf(39, 44, 49, 54, 58, 63))
    private fun score(
        note: TablatureNoteEvent? = TablatureNoteEvent(1, 0, durationTicks = 3),
        measures: Int = 1,
        startTick: Int = 0
    ): TablatureScore {
        val basic = TablatureScore(120, 4, 4, 4f, 4, 16, measures, emptyList(), listOf(measures))
        val events = note?.let { listOf(TablatureScoreEvent(1, startTick, 3, it.art, listOf(it))) }.orEmpty()
        return basic.withEditedEvents(events).getOrThrow()
    }
    private fun merge(
        base: TablatureScore,
        edited: TablatureScore,
        config: TranscriptionConfig = standard,
        generated: TablatureScore = base,
        next: TranscriptionConfig = config
    ) = TranscriptionScoreRebaser.rebase(base, edited, config, generated, next)

    @Test fun measureInstrumentsFollowMusicalTimeAndReportCollisions() {
        val base = score(measures = 4)
        val edited = base.withMeasureInstruments(setOf(2), listOf(ELECTRIC_CLEAN, FINGERSTYLE_BASS))
        val unchanged = assertIs<ScoreRebaseResult.Merged>(merge(base, edited))
        assertEquals(edited.measureInstruments, unchanged.score.measureInstruments)
        val faster = assertIs<ScoreRebaseResult.Merged>(merge(base, edited, generated = base.copy(bpm = 240)))
        assertEquals(edited.instrumentsAt(2), faster.score.instrumentsAt(3))
        val collision = merge(base, edited.withMeasureInstruments(setOf(1), listOf(NYLON_CLASSICAL)),
            generated = base.copy(bpm = 60))
        assertTrue(assertIs<ScoreRebaseResult.Conflicts>(collision).conflicts.any {
            it.reason == RecomputeConflictReason.EDIT_COLLISION
        })
    }

    @Test fun techniqueEndpointsFollowNoteIdentitiesAndAmbiguityIsReported() {
        val base = score().withNoteAt(1, 4, 1, TablatureNoteEvent(1, 5)).getOrThrow()
        val start = TablaturePosition(1, 0, 1)
        val span = TablatureTechniqueSpan("HAMMER", start, start.copy(tick = 4))
        val region = TablatureTechniqueSpan("LET_RING", TablaturePosition(1, 0), TablaturePosition(1, 6))
        val edited = base.copy(techniqueSpans = listOf(span, region))
        val old = TranscriptionEditHistory(config = standard, score = base,
            origins = listOf(NoteOrigin(1, 0, 1, listOf(0)), NoteOrigin(1, 4, 1, listOf(1))))
        val fresh = old.copy(score = base.withMovedNote(1, 4, 1, 1, 7, TablatureNoteEvent(1, 5)).getOrThrow(),
            origins = listOf(old.origins.first(), NoteOrigin(1, 7, 1, listOf(1))))
        val result = assertIs<ScoreRebaseResult.Merged>(TranscriptionScoreRebaser.merge(old, edited, fresh))
        assertTrue(span.copy(end = start.copy(tick = 7)) in result.score.techniqueSpans)
        assertTrue(region in result.score.techniqueSpans)
        val missing = fresh.copy(origins = fresh.origins.take(1))
        assertIs<ScoreRebaseResult.Conflicts>(TranscriptionScoreRebaser.merge(old, edited, missing))
    }

    @Test fun manualDeletionSurvivesTempoGridOffsetAndTimeSignatureRecompute() {
        val base = score()
        val edited = base.withNoteAt(1, 0, 1, null).getOrThrow()
        val nextConfig = standard.copy(manualBpm = 90f, gridOffsetSec = 0.02, timeSignatureNum = 3)
        val nextBase = score().copy(bpm = 90, timeSignatureNumerator = 3, beatsPerBar = 3f, measureTicks = 12)
        val merged = assertIs<ScoreRebaseResult.Merged>(
            merge(base, edited, standard, nextBase, nextConfig)
        )
        assertTrue(merged.score.events.none { it.notes.isNotEmpty() })
    }

    @Test fun unchangedNotesFollowFreshInferenceWithoutAFalseEdit() {
        val old = score()
        val manual = old.withNoteAt(1, 0, 2, TablatureNoteEvent(2, 2, durationTicks = 3)).getOrThrow()
        val fresh = score(TablatureNoteEvent(1, 3, durationTicks = 3), startTick = 3).copy(bpm = 90)
        val result = assertIs<ScoreRebaseResult.Merged>(merge(old, manual, standard, fresh, standard.copy(manualBpm = 90f)))
        assertEquals(setOf(1 to 3, 2 to 0), result.score.events
            .filter { it.notes.isNotEmpty() }.flatMap { event -> event.notes.map { it.stringNumber to event.startTick } }.toSet())
    }

    @Test fun handEditedFretKeepsItsSoundingPitchAfterTuningChanges() {
        val base = score(TablatureNoteEvent(6, 3, durationTicks = 3))
        val edited = base.withNoteAt(1, 0, 6, TablatureNoteEvent(6, 5, durationTicks = 3)).getOrThrow()
        val fresh = score(TablatureNoteEvent(6, 4, durationTicks = 3))
        val result = assertIs<ScoreRebaseResult.Merged>(
            merge(base, edited, standard, fresh, halfStepDown)
        )
        val note = result.score.events.first { it.notes.isNotEmpty() }.notes.single()
        assertEquals(6, note.stringNumber)
        assertEquals(6, note.fret)
        assertEquals(45, halfStepDown.tuningMidi.first() + halfStepDown.capoFret + note.fret)
    }

    @Test fun outOfRangeManualPitchProducesConflictAndRetainsEditableCandidate() {
        val base = score(TablatureNoteEvent(6, 0, durationTicks = 3))
        val edited = base.withNoteAt(1, 0, 6, TablatureNoteEvent(6, 22, durationTicks = 3)).getOrThrow()
        val closedTuning = standard.copy(tuningMidi = List(6) { 64 })
        val generated = score(TablatureNoteEvent(6, 22, durationTicks = 3))
        val result = assertIs<ScoreRebaseResult.Conflicts>(
            merge(base, edited, standard, generated, closedTuning)
        )
        assertTrue(result.conflicts.any { it.reason == RecomputeConflictReason.FINGERING_UNAVAILABLE })
        assertTrue(result.score.events.isNotEmpty())
    }

    @Test fun structuralEditsRequireWholeScoreReview() {
        val base = score()
        val edited = score(note = null, measures = 2)
        val result = assertIs<ScoreRebaseResult.Conflicts>(merge(base, edited))
        assertEquals(RecomputeConflictReason.MEASURE_STRUCTURE_CHANGED, result.conflicts.single().reason)
    }

    @Test fun editedChordAndNumberedMarksAreMappedByAudioTime() {
        val base = score(note = null)
        val generated = base.copy(bpm = 90)
        val edited = base.copy(
            chordMarks = listOf(TablatureChordMark(1, 4, "Am")),
            numberedNotationMarks = listOf(NumberedNotationScoreMark(1, 8, NumberedNotationMarkKind.ACCENT))
        )
        val config = standard.copy(manualBpm = 90f)
        val merged = assertIs<ScoreRebaseResult.Merged>(merge(base, edited, standard, generated, config)).score
        assertEquals("Am", merged.chordMarks.single().chordSymbol)
        assertEquals(3, merged.chordMarks.single().startTick)
        assertEquals(6, merged.numberedNotationMarks.single().startTick)
    }

    @Test fun cacheIdsCannotEscapeRawTranscriptionDirectory() {
        assertEquals(false, com.hujiayucc.fretlogic.core.transcribe.cache.TranscriptionEditHistoryStore.isCacheId("../../shared_prefs/score"))
        assertEquals(true, com.hujiayucc.fretlogic.core.transcribe.cache.TranscriptionEditHistoryStore.isCacheId("550e8400-e29b-41d4-a716-446655440000"))
    }

    @Test fun deletionFollowsRawIdentityAcrossGridAndFingeringChanges() {
        val base = score(startTick = 2)
        val edited = base.withNoteAt(1, 2, 1, null).getOrThrow()
        val original = TranscriptionEditHistory(config = standard, score = base,
            origins = listOf(NoteOrigin(1, 2, 1, listOf(7))))
        val next = score(TablatureNoteEvent(2, 5), startTick = 4)
            .withNoteAt(1, 2, 1, TablatureNoteEvent(1, 0)).getOrThrow()
        val new = TranscriptionEditHistory(config = standard, score = next, origins = listOf(
            NoteOrigin(1, 4, 2, listOf(7)), NoteOrigin(1, 2, 1, listOf(8))
        ))
        val merged = assertIs<ScoreRebaseResult.Merged>(TranscriptionScoreRebaser.merge(original, edited, new))
        assertEquals(2, merged.score.events.single { it.notes.isNotEmpty() }.startTick)
        val filtered = TranscriptionEditHistory(config = standard, score = score(null))
        val noNotes = TranscriptionScoreRebaser.merge(merged.history, merged.score, filtered)
        val restored = TranscriptionScoreRebaser.merge(noNotes.history, noNotes.score, new)
        assertEquals(merged.score, restored.score)
    }

    @Test fun originIdsSurviveCleanQuantizeAndCrossBarTies() {
        val notes = listOf(
            RawNoteEvent(64, 1.75, 1.95, 0.9f, sourceIds = listOf(0)),
            RawNoteEvent(64, 1.96, 2.45, 0.9f, isOnsetAnchored = false, sourceIds = listOf(1))
        )
        val clean = DefaultGuitarNoteCleaner().clean(notes, standard)
        val sequence = DefaultRhythmQuantizer().quantize(clean, 120f, standard)
        val origins = mutableListOf<NoteOrigin>()
        val base = ViterbiTabMapper().mapWithOrigins(sequence, standard) { origins.add(it) }
        assertEquals(listOf(1, 2), origins.map { it.measure })
        assertTrue(origins.all { it.ids == listOf(0, 1) })
        val old = TranscriptionEditHistory(config = standard, score = base, origins = origins)
        val edited = base.withNoteAt(1, 14, origins.first().stringNumber, null).getOrThrow()
        val result = TranscriptionScoreRebaser.merge(old, edited, old)
        assertTrue(result.score.events.all { it.notes.isEmpty() })
        val raw = RawTranscription("a", "test", 3.0, 120f, 0.0, notes)
        val saved = Json.encodeToString(raw)
        assertTrue("sourceIds" !in saved)
        assertEquals(emptyList(), Json.decodeFromString<RawTranscription>(saved).notes.first().sourceIds)
    }

    @Test fun manualNotesDoNotDriftOnSuccessiveGridChanges() {
        val empty = score(null)
        val history = TranscriptionEditHistory(config = standard, score = empty)
        val manual = TablatureNoteEvent(2, 3, art = "VIBRATO", durationTicks = 3)
        val edited = empty.withNoteAt(1, 3, 2, manual).getOrThrow()
            .withNoteAt(1, 3, 3, manual.copy(stringNumber = 3, fret = 2)).getOrThrow()
            .withNumberedNotationMark(NumberedNotationScoreMark(1, 3, NumberedNotationMarkKind.ACCENT)).getOrThrow()
        val coarse = history.copy(score = empty.copy(ticksPerBeat = 2, measureTicks = 8),
            config = standard.copy(subdivision = GridSubdivision.EIGHTH))
        val first = assertIs<ScoreRebaseResult.Merged>(TranscriptionScoreRebaser.merge(history, edited, coarse))
        val saved = Json.decodeFromString<TranscriptionEditHistory>(Json.encodeToString(first.history))
        val final = assertIs<ScoreRebaseResult.Merged>(TranscriptionScoreRebaser.merge(saved, first.score, history))
        assertEquals(edited, final.score)
    }

    @Test fun keepOriginalStringOrRequireUniqueAlternative() {
        val blank = score(null)
        val edited = score(TablatureNoteEvent(1, 0, durationTicks = 1))
        val next = standard.copy(capoFret = 2)
        assertIs<ScoreRebaseResult.Conflicts>(merge(blank, edited, standard, blank, next))
        val unique = merge(blank, edited, standard, blank, next.copy(tuningMidi = listOf(20, 21, 22, 23, 59, 64)))
        val placed = assertIs<ScoreRebaseResult.Merged>(unique).score.events.flatMap { it.notes }.single()
        assertEquals(2, placed.stringNumber)
        assertEquals(3, placed.fret)
    }

    @Test fun manualChordReferencesResolveAgainstNewlyMergedMarks() {
        val blank = score(null)
        val edited = score(TablatureNoteEvent(1, 0, chordReference = true, durationTicks = 1))
            .copy(chordMarks = listOf(TablatureChordMark(1, 0, "C")))
        val merged = assertIs<ScoreRebaseResult.Merged>(merge(blank, edited))
        assertTrue(merged.score.events.first().notes.single().chordReference)
        assertIs<ScoreRebaseResult.Conflicts>(merge(blank, edited.copy(chordMarks = emptyList())))
    }

    @Test fun uncertainMappingKeepsIndependentEditsInCandidate() {
        val blank = score(null)
        val edited = blank.withNoteAt(1, 0, 1, TablatureNoteEvent(1, 0)).getOrThrow()
            .withNoteAt(1, 4, 6, TablatureNoteEvent(6, 4)).getOrThrow()
        val result = assertIs<ScoreRebaseResult.Conflicts>(
            merge(blank, edited, standard, blank, standard.copy(capoFret = 2))
        )
        val preserved = result.score.events.flatMap { it.notes }.single()
        assertEquals(6, preserved.stringNumber)
        assertEquals(2, preserved.fret)
        val again = TranscriptionScoreRebaser.merge(result.history, result.score, result.history)
        assertEquals(result.score, again.score)
    }

    @Test fun oneDeletedSourceCannotEraseAnotherWhenGridCombinesOnsets() {
        val base = score().withNoteAt(1, 1, 1, TablatureNoteEvent(1, 0)).getOrThrow()
        val edited = base.withNoteAt(1, 0, 1, null).getOrThrow()
        val old = TranscriptionEditHistory(config = standard, score = base,
            origins = listOf(NoteOrigin(1, 0, 1, listOf(0)), NoteOrigin(1, 1, 1, listOf(1))))
        val fresh = old.copy(score = score(), origins = listOf(NoteOrigin(1, 0, 1, listOf(0, 1))))
        val conflict = assertIs<ScoreRebaseResult.Conflicts>(TranscriptionScoreRebaser.merge(old, edited, fresh))
        assertEquals(fresh.score, conflict.score)
        assertEquals(RecomputeConflictReason.NOTE_POSITION_AMBIGUOUS, conflict.conflicts.single().reason)
    }

    @Test fun syncopationAndRestsAreTimedRelativeToFirstBeat() {
        val notes = listOf(RawNoteEvent(52, 0.475, 0.725, 0.92f), RawNoteEvent(57, 1.475, 1.725, 0.92f))
        val cfg = standard.copy(gridOffsetSec = 0.1, manualBpm = 120f)
        val quantized = DefaultRhythmQuantizer().quantize(notes, 120f, cfg)
        val tab = ViterbiTabMapper().mapToTablatureScore(quantized, cfg)
        assertEquals(listOf(3, 11), tab.events.filter { it.notes.isNotEmpty() }.map { it.startTick })
        assertEquals("REST", tab.events.first().art)
        assertEquals(3, tab.events.first().durationTicks)
        assertTrue(tab.events.flatMap { it.notes }.all { it.durationTicks == 2 })
    }
}
