package com.hujiayucc.fretlogic

import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.model.InstrumentId.*
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import com.hujiayucc.fretlogic.core.transcribe.api.*
import com.hujiayucc.fretlogic.workbench.*
import com.hujiayucc.fretlogic.ui.pages.reviewState
import com.hujiayucc.fretlogic.transcribe.SyncReviewUiState
import com.hujiayucc.fretlogic.ui.pages.ScoreMeasureActions
import com.hujiayucc.fretlogic.ui.pages.ScoreCellActions
import com.hujiayucc.fretlogic.ui.pages.auditionMeasure
import com.hujiayucc.fretlogic.ui.shared.instrumentFretLimits
import com.hujiayucc.fretlogic.ui.pages.TablatureCellPosition
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class ScoreEditorViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val config = TranscriptionConfig(manualBpm = 120f)
    private val raw = RawTranscription("original", "file:///song.wav", 4.0, 120f, 0.0, emptyList())
    private val note = TablatureNoteEvent(1, 0, durationTicks = 2)
    private val base = TablatureScore(120, 4, 4, 4f, 4, 16, 2, emptyList(), listOf(2))
        .withNoteAt(1, 4, 1, note).getOrThrow()
    private val origin = listOf(NoteOrigin(1, 4, 1, listOf(0)))
    private val history = TranscriptionEditHistory(config = config, score = base, origins = origin)
    private val doc = ScoreDocument(ScoreContent.Tab(base), Tuning("standard", openMidiNotes = config.tuningMidi),
        0, draft = AudioDraft(raw, config, history)).select(1)
    private val store = ScoreEditorStore()
    private var calls = 0
    private var now = 0L
    private val editor = ScoreEditorViewModel(store, { source, cfg ->
        calls++
        if (cfg.manualBpm == 217f) error("test failure")
        DraftTranscriptionResult(source, base.copy(bpm = cfg.manualBpm!!.toInt()), origins = origin)
    }, dispatcher, clock = { now })

    @BeforeTest fun setup() {
        Dispatchers.setMain(dispatcher)
        editor.replace(doc)
    }
    @AfterTest fun cleanup() = Dispatchers.resetMain()

    @Test fun detachedDraftControlsUseItsOwnGridAndEstimatedTempo() = runTest(dispatcher) {
        val settings = config.copy(manualBpm = null, gridOffsetSec = 0.35,
            cleanerMinConfidence = .25f, timeSignatureNum = 3)
        val draft = AudioDraft(raw.copy(sourceUri = "", estimatedBpm = 140f), settings, history)
        editor.replace(doc.copy(draft = draft))
        val panel = SyncReviewUiState().reviewState(draft, null)
        assertEquals(140f, panel.estimatedBpm)
        assertEquals(settings, panel.requestedConfig)
        editor.recompute { it.copy(manualBpm = (it.manualBpm ?: panel.estimatedBpm) + 1) }
        val requested = panel.reviewState(draft, store.value.requested).requestedConfig
        assertEquals(settings.copy(manualBpm = 141f), requested)
        advanceUntilIdle()
        assertEquals(1, calls)
    }

    @Test fun sourceFailuresPreserveLinksAndRejectStaleResults() {
        assertEquals(AudioAvailability.CHECKING, store.value.audioAvailability)
        editor.sourceChecked(raw, false)
        assertEquals(AudioAvailability.UNAVAILABLE, store.value.audioAvailability)
        assertEquals(raw.sourceUri, store.value.document.draft?.raw?.sourceUri)
        editor.retrySource()
        assertEquals(AudioAvailability.CHECKING, store.value.audioAvailability)
        editor.sourceChecked(raw, true)
        assertEquals(AudioAvailability.AVAILABLE, store.value.audioAvailability)
        editor.relink("content://replaced")
        editor.sourceChecked(raw, false)
        assertEquals(AudioAvailability.CHECKING, store.value.audioAvailability)
        val linked = requireNotNull(editor.doc.draft).raw
        assertEquals("content://replaced", linked.sourceUri)
        editor.sourceChecked(linked, true)
        assertEquals(AudioAvailability.AVAILABLE, store.value.audioAvailability)
        editor.replace(doc.copy(draft = doc.draft!!.copy(raw = raw.copy(sourceUri = ""))))
        editor.sourceChecked(linked, false)
        assertEquals(AudioAvailability.UNLINKED, store.value.audioAvailability)
    }

    @Test fun explicitSelectionsControlFretLimitsAndPreviewWithoutChangingTheScore() {
        val score = base.withMeasureInstruments(setOf(2), listOf(ELECTRIC_CLEAN, NYLON_CLASSICAL))
        assertEquals(mapOf(2 to 17), score.instrumentFretLimits(2))
        val audition = score.auditionMeasure(1, listOf(ACOUSTIC_STEEL, FINGERSTYLE_BASS))
        assertEquals(1, audition.measureCount)
        assertEquals(listOf(ACOUSTIC_STEEL, FINGERSTYLE_BASS), audition.instrumentsAt(1))
        assertTrue(score.instrumentsAt(1).isEmpty())
        val rest = score.auditionMeasure(2, emptyList())
        assertTrue(rest.events.any { it.notes.isNotEmpty() })
        assertTrue(rest.measureInstruments.isEmpty())
    }

    @Test fun instrumentBatchIsOneUndoableEditAndNewEditsInvalidateRedo() = runTest(dispatcher) {
        val both = setOf(1, 2)
        editor.select(both)
        val before = editor.doc
        editor.setMeasureInstruments(both, listOf(ELECTRIC_CLEAN, FINGERSTYLE_BASS))
        assertEquals(1, store.value.undo.size)
        val after = editor.doc
        assertNull(after.selection)
        assertEquals(2, after.tab!!.measureInstruments.size)
        assertNull(after.draft!!.history!!.structureChangedAt)
        editor.undo()
        assertEquals(before, editor.doc)
        editor.setMeasureInstruments(both, emptyList())
        assertEquals(1, store.value.redo.size)
        editor.setTempo(140)
        editor.redo()
        advanceUntilIdle()
        assertEquals(after, editor.doc)
        editor.setMeasureInstruments(both, emptyList())
        assertTrue(editor.doc.tab!!.measureInstruments.isEmpty())
        editor.undo()
        editor.setMeasureInstruments(setOf(1), listOf(ACOUSTIC_STEEL))
        assertTrue(store.value.redo.isEmpty())
        assertEquals(0, calls)
        repeat(34) { editor.setMeasureInstruments(both, listOf(if (it % 2 == 0) NYLON_CLASSICAL else ELECTRIC_CLEAN)) }
        assertEquals(30, store.value.undo.size)
        repeat(30) { editor.undo() }
        assertEquals(30, store.value.redo.size)
        editor.resetControls()
        assertTrue(store.value.redo.isEmpty())
    }

    @Test fun onlyLatestRequestSurvivesAndUndoRestoresSelectionAndTempo() = runTest(dispatcher) {
        editor.select(setOf(1, 2))
        val previous = editor.doc
        editor.setTempo(121)
        editor.setTempo(122)
        advanceUntilIdle()
        assertEquals(1, calls)
        assertEquals(122, editor.doc.tab?.bpm)
        assertEquals(122f, editor.doc.draft?.config?.manualBpm)
        editor.undo()
        assertEquals(previous, editor.doc)
    }

    @Test fun deletionSurvivesRepeatedRecomputeAndRecreation() = runTest(dispatcher) {
        val edited = base.withNoteAt(1, 4, 1, null).getOrThrow()
        editor.edit(edited, 1)
        editor.setTempo(122)
        advanceUntilIdle()
        editor.setTempo(140)
        advanceUntilIdle()
        assertTrue(editor.doc.tab!!.events.all { it.notes.isEmpty() })
        val recreated = ScoreEditorViewModel(store, { _, _ -> error("not expected") }, dispatcher)
        assertEquals(editor.doc, recreated.doc)
        recreated.undo()
        assertEquals(edited, recreated.doc.tab)
        recreated.undo()
        assertEquals(doc, recreated.doc)
    }

    @Test fun editsAndReplacementInvalidateRunningJobs() = runTest(dispatcher) {
        editor.setTempo(125)
        runCurrent()
        val edited = base.withNoteAt(1, 4, 1, note.copy(fret = 5)).getOrThrow()
        editor.edit(edited, 1)
        advanceUntilIdle()
        assertEquals(edited, editor.doc.tab)
        editor.setTempo(126)
        runCurrent()
        editor.replace()
        advanceUntilIdle()
        assertEquals(ScoreContent.Blank, editor.doc.content)
        assertNull(store.value.pending)
        assertNull(store.value.requested)
    }

    @Test fun failedRequestDoesNotChangeScoreOrInstrument() = runTest(dispatcher) {
        editor.instrument(capo = 2)
        editor.setTempo(217)
        advanceUntilIdle()
        assertTrue(store.value.error)
        assertEquals(doc, editor.doc)
        assertNull(store.value.requested)
        assertTrue(store.value.undo.isEmpty())
    }

    @Test fun structuralChangesAndUnknownHistoryRequireExplicitAcceptance() = runTest(dispatcher) {
        val edited = base.withoutMeasure(1).getOrThrow()
        editor.edit(edited, 1, structure = 1)
        val prior = editor.doc
        editor.instrument(capo = 1)
        advanceUntilIdle()
        assertNotNull(store.value.pending)
        assertEquals(prior, editor.doc)
        editor.resolve(false)
        assertEquals(prior, editor.doc)
        assertNull(store.value.pending)
        editor.instrument(capo = 1)
        advanceUntilIdle()
        editor.resolve(true)
        assertEquals(1, editor.doc.capo)
        editor.undo()
        assertEquals(prior, editor.doc)
        editor.replace(doc.copy(draft = AudioDraft(raw, config, null)))
        editor.setTempo(127)
        advanceUntilIdle()
        assertNotNull(store.value.pending)
        assertEquals(120, editor.doc.tab?.bpm)
        editor.resolve(false)
        assertNull(editor.doc.draft?.history)
    }

    @Test fun undoStackIsBoundedAndDraftReplacementClearsPriorHistory() {
        repeat(35) { editor.edit(base.copy(bpm = 120 + it), 1) }
        assertEquals(30, store.value.undo.size)
        editor.replace()
        assertTrue(store.value.undo.isEmpty())
        assertNull(editor.doc.tab)
        assertNull(editor.doc.draft)
    }

    @Test fun clipboardCutPasteAndConflictUndoRestoreWholeSelection() = runTest(dispatcher) {
        val actions = ScoreMeasureActions(editor, base, { _, _ -> }, { fail("Paste failed") }, editor::edit)
        editor.select(setOf(1, 2))
        val selected = editor.doc
        actions.cutSelectedMeasures()
        assertEquals(2, store.value.clipboard?.slices?.size)
        assertNull(editor.doc.selection)
        editor.undo()
        assertEquals(selected, editor.doc)
        actions.pasteMeasuresAfter(1)
        val pasted = editor.doc
        assertEquals(4, pasted.tab?.measureCount)
        editor.setTempo(133)
        advanceUntilIdle()
        assertNotNull(store.value.pending)
        assertEquals(pasted, editor.doc)
        editor.resolve(true)
        assertEquals(2, editor.doc.tab?.measureCount)
        editor.undo()
        assertEquals(pasted, editor.doc)
    }

    @Test fun samePitchStringSwitchAndTechniqueSurviveRecompute() = runTest(dispatcher) {
        val cells = ScoreCellActions(editor, base, { 22 }, emptyList(), null, {}, {}, {}, { fail("Edit failed") }, editor::edit)
        cells.saveCellNote(TablatureCellPosition(1, 4, 1), note, 4, 2, 5, "VIBRATO", false, 2)
        editor.setTempo(121)
        advanceUntilIdle()
        val moved = editor.doc.tab!!.events.flatMap { it.notes }.single()
        assertEquals(2, moved.stringNumber)
        assertEquals(5, moved.fret)
        assertEquals("VIBRATO", moved.art)
        assertEquals(2, moved.durationTicks)
        assertNull(store.value.pending)
    }

    @Test fun chordInstrumentEditsAreUndoableWithoutChangingVoicingsOrTheClipboard() {
        val progression = ChordSheetTextImporter.parse("C | G | F").getOrThrow().progression
        editor.replace(ScoreDocument(ScoreContent.Chords(progression)))
        editor.clipboard(base.copyMeasures(setOf(1)).getOrThrow())
        editor.setMeasureInstruments(setOf(1, 3), listOf(ELECTRIC_CLEAN, NYLON_CLASSICAL))
        val assigned = listOf(NYLON_CLASSICAL, ELECTRIC_CLEAN)
        assertEquals(listOf(assigned, emptyList(), assigned), editor.doc.chords!!.bars.map { it.instruments })
        editor.undo()
        assertEquals(progression, editor.doc.chords)
        editor.redo()
        assertEquals(assigned, editor.doc.chords!!.bars.last().instruments)
        assertNotNull(store.value.clipboard)
        assertEquals(progression.bars.map { it.chord }, editor.doc.chords!!.bars.map { it.chord })
    }

    @Test fun importedChordSheetOverridesGlobalInstrumentAndTempoForPlayback() {
        val progression = ChordSheetTextImporter.parse("C | G").getOrThrow().progression
        val tuning = Tuning("dropD", openMidiNotes = listOf(38, 45, 50, 55, 59, 64))
        editor.replace(ScoreDocument(ScoreContent.Chords(progression), tuning, capo = 2, tempo = 110))
        val defaultTuning = requireNotNull(doc.tuning)
        val playback = editor.doc.voicings(defaultTuning, 0)
        assertEquals(2, playback.size)
        assertTrue(playback.all { it.tuning == tuning && it.capo == 2 })
        assertEquals(110, editor.doc.bpm(96))
        editor.instrument(capo = 4)
        assertTrue(editor.doc.voicings(defaultTuning, 0).all { it.capo == 4 })
        editor.undo()
        assertEquals(2, editor.doc.capo)
    }

    @Test fun separateGesturesRetainIndependentUndoSnapshots() = runTest(dispatcher) {
        editor.setTempo(125)
        advanceUntilIdle()
        now += 1_000_000_000L
        editor.setTempo(130)
        advanceUntilIdle()
        assertEquals(2, store.value.undo.size)
        editor.undo()
        assertEquals(125, editor.doc.tab?.bpm)
        editor.undo()
        assertEquals(doc, editor.doc)
    }
}
