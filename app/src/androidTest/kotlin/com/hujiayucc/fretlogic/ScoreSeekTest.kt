package com.hujiayucc.fretlogic

import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.model.RhythmPatternId
import com.hujiayucc.fretlogic.core.theory.model.TuningPresetId
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import com.hujiayucc.fretlogic.ui.pages.ScoresPage
import com.hujiayucc.fretlogic.workbench.ScoreContent
import com.hujiayucc.fretlogic.workbench.ScoreDocument
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ScoreSeekTest {
    @get:Rule val compose = createScoresActivityComposeRule()

    @Test fun tappingDifferentBarsSeeksPlaybackInBothScoreViews() {
        val activity = compose.activity
        val container = (activity.application as FretLogicApplication).container
        compose.waitUntil(10000) { container.ready }
        val session = container.session
        val audio = container.audio
        val prefs = container.preferences
        val originalEditor = session.scores.value
        val oldPlaybackPage = session.playbackPage
        val events = (1..4).map { bar -> TablatureScoreEvent(bar, 0, 32, "PICK", listOf(TablatureNoteEvent(bar, bar))) }
        val tab = TablatureScore(80, 4, 4, 4f, 8, 32, 4, events, listOf(2, 4))
        val chords = ChordSheetTextImporter.parse("C | Am | F | G").getOrThrow().progression
        fun row(start: Int) = compose.onNodeWithContentDescription(activity.getString(R.string.score_measure_range, start, start + 1), useUnmergedTree = true)
        fun tap(start: Int, proportion: Float) = row(start).performTouchInput { click(Offset(width * proportion, height / 2f)) }
        fun play() {
            val label = activity.getString(R.string.label_play)
            compose.waitUntil(5_000) {
                compose.onAllNodes(hasText(label) and isEnabled()).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText(label).performClick()
        }
        fun awaitMovingBar(index: Int) {
            compose.waitUntil(7_000) {
                audio.playbackPosition.value?.let { it.barIndex == index && it.stepIndex > 0 } == true
            }
            val position = audio.playbackPosition.value
            assertTrue(
                "Expected moving bar $index, selected=${session.scores.value.document.startBar}, position=$position, playing=${audio.isPlaying.value}",
                position?.let { it.barIndex == index && it.stepIndex > 0 } == true
            )
        }
        try {
            compose.runOnUiThread {
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                if (android.os.Build.VERSION.SDK_INT >= 27) {
                    activity.setShowWhenLocked(true)
                    activity.setTurnScreenOn(true)
                }
                audio.stop()
                container.applyPreviewPreferences { it.copy(countIn = false, loop = false, rhythm = RhythmPatternId.FOLK_STRUM) }
                session.scores.replace(ScoreDocument(ScoreContent.Tab(tab)))
            }
            compose.activity.setContent {
                DefaultTestTheme {
                    Column { ScoresPage(container, TuningCatalog.get(TuningPresetId.STANDARD), null) }
                }
            }
            val firstBounds = row(1).fetchSemanticsNode().boundsInRoot
            val secondBounds = row(3).fetchSemanticsNode().boundsInRoot
            assertTrue(secondBounds.top >= firstBounds.bottom)
            // A string tap while stopped opens fret entry. Select the measure number instead.
            row(3).performTouchInput { click(Offset(24.dp.toPx(), 10.dp.toPx())) }
            compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
            compose.runOnIdle { assertEquals(2, session.scores.value.document.startBar); assertFalse(audio.isPlaying.value) }
            play()
            awaitMovingBar(2)
            tap(1, 0.75f)
            awaitMovingBar(1)
            tap(3, 0.75f)
            awaitMovingBar(3)
            compose.runOnUiThread {
                audio.stop()
                session.scores.replace(ScoreDocument(ScoreContent.Chords(chords)))
            }
            compose.onNodeWithText("3 · F").performClick()
            compose.runOnIdle { assertEquals(2, session.scores.value.document.startBar); assertFalse(audio.isPlaying.value) }
            play()
            awaitMovingBar(2)
            compose.onNodeWithText("1 · C").performClick()
            awaitMovingBar(0)
        } finally {
            compose.runOnUiThread {
                audio.stop()
                session.scores.update { originalEditor }
                session.playbackPage = oldPlaybackPage
                container.applyPreviewPreferences { it.copy(countIn = prefs.countIn, loop = prefs.loop, rhythm = prefs.rhythm) }
            }
        }
    }
}
