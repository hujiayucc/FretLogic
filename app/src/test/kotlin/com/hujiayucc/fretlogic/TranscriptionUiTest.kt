package com.hujiayucc.fretlogic

import com.hujiayucc.fretlogic.core.theory.codec.ScoreDocumentCodec
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.transcribe.AudioTranscribeWorker
import com.hujiayucc.fretlogic.transcribe.SyncReviewUiState
import com.hujiayucc.fretlogic.ui.pages.loopAt
import com.hujiayucc.fretlogic.ui.transcribe.TranscriptionParameters
import com.hujiayucc.fretlogic.ui.transcribe.formatTimeSec
import com.hujiayucc.fretlogic.ui.transcribe.transcriptionStage
import com.hujiayucc.fretlogic.workbench.toScoreDocument
import kotlin.test.*

class TranscriptionUiTest {
    @Test fun clipRespectsBoundsAndOptionalEndpointsIncludingLocalDecimalComma() {
        val input = TranscriptionParameters()
        assertTrue(input.validClip(null))
        input.clipStartText = "4,25"
        assertEquals(4.25, input.start)
        assertTrue(input.validClip(5.0))
        assertFalse(input.validClip(4.25))
        input.clipEndText = "4.25"
        assertFalse(input.validClip(null))
        input.clipEndText = "6.0"
        assertTrue(input.validClip(6.0))
        assertFalse(input.validClip(5.0))
        input.clipStartText = ""
        assertTrue(input.validClip(null))
        for (bad in listOf("NaN", "Infinity", "-1", "0", ".", "1.2.3")) {
            input.clipEndText = bad
            assertFalse(input.validClip(null), bad)
        }
    }

    @Test fun tempoValidationMatchesTheEnginesSupportedRange() {
        val input = TranscriptionParameters()
        for (value in listOf("", "40", "95", "240")) {
            input.bpmText = value
            assertTrue(input.validBpm, value)
        }
        for (value in listOf("39", "0", "241", "999")) {
            input.bpmText = value
            assertFalse(input.validBpm, value)
        }
    }

    @Test fun backgroundDraftKeepsRecordedInstrumentAndTempo() {
        val notes = listOf(38, 45, 50, 55, 59, 64)
        val score = TablatureScore(95, 4, 4, 4f, 4, 16, 1, emptyList(), listOf(1))
            .withNoteAt(1, 0, 2, TablatureNoteEvent(2, 7)).getOrThrow()
        val json = ScoreDocumentCodec.encodeTablature(score, "custom", notes, 3, score.bpm)
        val opened = ScoreDocumentCodec.decode(json).getOrThrow().toScoreDocument()
        assertEquals(notes, opened.tuning?.openMidiNotes)
        assertEquals(3, opened.capo)
        assertEquals(95, opened.tempo)
        assertEquals(1, opened.tab?.measureCount)
    }

    @Test fun progressLabelsAndPositionHandleBoundaryValues() {
        assertEquals(R.string.ui_queued, transcriptionStage(null))
        assertEquals(R.string.ui_decoding, transcriptionStage(AudioTranscribeWorker.STAGE_DECODING))
        assertEquals(R.string.ui_separating, transcriptionStage(AudioTranscribeWorker.STAGE_SEPARATING))
        assertEquals(R.string.ui_transcribing, transcriptionStage(AudioTranscribeWorker.STAGE_TRANSCRIBING))
        assertEquals(R.string.ui_mapping, transcriptionStage(AudioTranscribeWorker.STAGE_MAPPING))
        assertEquals("0:00.0", formatTimeSec(-1.0))
        assertEquals("0:59.9", formatTimeSec(59.94))
        assertEquals("1:00.0", formatTimeSec(59.96))
    }

    @Test fun loopSuggestionsAreOrderedAndStayInsideRecording() {
        val state = SyncReviewUiState(durationMs = 15_000, loopStartMs = 2_000, loopEndMs = 6_000)
        assertEquals(4_500L..6_000L, state.loopAt(4_500, true))
        assertEquals(2_000L..8_000L, state.loopAt(8_000, false))
        assertEquals(13_000L..15_000L, state.loopAt(13_000, true))
        assertEquals(0L..1_000L, state.loopAt(1_000, false))
        assertNull(state.loopAt(0, false))
        assertNull(state.loopAt(15_000, true))
        assertNull(SyncReviewUiState().loopAt(1, true))
    }
}
