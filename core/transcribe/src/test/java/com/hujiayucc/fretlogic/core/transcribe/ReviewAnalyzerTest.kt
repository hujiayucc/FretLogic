package com.hujiayucc.fretlogic.core.transcribe

import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.transcribe.api.*
import com.hujiayucc.fretlogic.core.transcribe.mapping.TranscriptionReviewAnalyzer
import kotlin.test.*

class ReviewAnalyzerTest {
    @Test fun mergedAndManualNotesAreNotFalseAlarms() {
        val raw = RawTranscription("a", "", 4.0, 120f, 0.0,
            listOf(.2f, .15f, .8f).map { RawNoteEvent(64, 0.0, .5, it) })
        val score = TablatureScore(120, 4, 4, 4f, 4, 16, 2, (1..2).map {
            TablatureScoreEvent(it, 0, 2, "PICK", listOf(TablatureNoteEvent(1, 0)))
        })
        val history = TranscriptionEditHistory(config = TranscriptionConfig(), score = score,
            origins = listOf(NoteOrigin(1, 0, 1, listOf(0, 2)), NoteOrigin(2, 0, 1, listOf(1))))
        val result = TranscriptionReviewAnalyzer.analyze(raw, history, score)
        assertEquals(setOf(1), result.single().sources)
        assertEquals(2, result.single().measure)
        assertTrue(TranscriptionReviewAnalyzer.analyze(raw, history.copy(removedSources = setOf(1)), score).isEmpty())
        assertTrue(TranscriptionReviewAnalyzer.analyze(raw, history, score.copy(events = emptyList())).isEmpty())
    }
}
