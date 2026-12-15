package com.hujiayucc.fretlogic

import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.ui.pages.scoreToolWidth
import com.hujiayucc.fretlogic.ui.score.durationResources
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.ui.components.nextEmptyStep
import com.hujiayucc.fretlogic.ui.workbench.playbackFraction
import kotlin.test.*

class ScoreInteractionTest {
    private val score = TablatureScore(90, 4, 4, 4f, 4, 16, 2, emptyList(), listOf(1, 2))

    @Test fun quickEntryCrossesBarsButNeverOverwritesTheFollowingNote() {
        assertNull(score.nextEmptyStep(1, 0, 1, -2))
        assertNull(score.nextEmptyStep(2, 15, 1, 1))
        assertEquals(2 to 0, score.nextEmptyStep(1, 14, 2, 2))
        assertEquals(1 to 12, score.nextEmptyStep(2, 0, 2, -4))
        val withNote = score.withNoteAt(2, 0, 2, TablatureNoteEvent(2, 7)).getOrThrow()
        assertNull(withNote.nextEmptyStep(1, 14, 2, 2))
        assertEquals(2 to 0, withNote.nextEmptyStep(1, 14, 1, 2))
        assertNull(withNote.nextEmptyStep(1, 14, 1, 0))
    }

    @Test fun wideToolsLeaveRoomForTheScoreAndRespectLargeText() {
        assertEquals(0.dp, scoreToolWidth(340.dp, 1f))
        assertEquals(0.dp, scoreToolWidth(879.dp, 1f))
        assertEquals(336.dp, scoreToolWidth(880.dp, 1f))
        assertEquals(0.dp, scoreToolWidth(880.dp, 1.4f))
        assertEquals(420.dp, scoreToolWidth(1100.dp, 1.4f))
    }

    @Test fun noteValuesDoNotRoundToTheWrongDurationOrExtendPastTheBar() {
        assertEquals(listOf(1 to R.string.score_note_duration_eighth), durationResources(2, 1))
        assertEquals(listOf(1 to R.string.score_note_duration_triplet_eighth), durationResources(3, 1))
        assertEquals(listOf(3, 2, 1), durationResources(4, 3).map { it.first })
        assertEquals(emptyList(), durationResources(6, 1))
        assertEquals(listOf(3, 2), durationResources(6, 4).map { it.first })
    }

    @Test fun playbackProgressIsBoundedEvenDuringCountInAndSourceChanges() {
        assertEquals(0f, playbackFraction(-1, 4, 12, 16))
        assertEquals(0f, playbackFraction(0, 1, 0, 0))
        assertEquals(0.75f, playbackFraction(1, 8, 2, 16))
        assertEquals(1f, playbackFraction(10, 8, 2, 16))
    }
}
