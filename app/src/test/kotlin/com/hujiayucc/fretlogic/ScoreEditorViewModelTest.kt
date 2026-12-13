package com.hujiayucc.fretlogic

import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import com.hujiayucc.fretlogic.core.transcribe.api.*
import com.hujiayucc.fretlogic.workbench.*
import com.hujiayucc.fretlogic.ui.pages.ScoreMeasureActions
import com.hujiayucc.fretlogic.ui.pages.ScoreCellActions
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
        val cells = ScoreCellActions(editor, base, 22, emptyList(), null, {}, {}, {}, { fail("Edit failed") }, editor::edit)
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
