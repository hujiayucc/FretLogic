package com.hujiayucc.fretlogic

import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.*
import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.model.InstrumentId.*
import com.hujiayucc.fretlogic.core.theory.model.TuningPresetId
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import com.hujiayucc.fretlogic.ui.pages.ScoresPage
import com.hujiayucc.fretlogic.ui.theme.FretLogicTheme
import com.hujiayucc.fretlogic.workbench.ScoreContent
import com.hujiayucc.fretlogic.workbench.ScoreDocument
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ScoreInstrumentsUiTest {
    @get:Rule val compose = createScoresActivityComposeRule()

    @Test fun applyCancelBatchResetAndRedoKeepTheGlobalDefault() {
        val activity = compose.activity
        val container = (activity.application as FretLogicApplication).container
        compose.waitUntil(10000) { container.ready }
        val prefs = container.preferences
        val store = container.session.scores
        val old = store.value
        val page = container.session.playbackPage
        val tab = TablatureScore(120, 4, 4, 4f, 4, 16, 2, emptyList()).withEditedEvents(emptyList()).getOrThrow()
        fun click(id: Int) {
            compose.onAllNodesWithText(activity.getString(id)).onLast().performClick()
            compose.waitForIdle()
        }
        fun checkSelection(first: Int, second: Int) = compose.runOnIdle {
            val score = requireNotNull(store.value.document.tab)
            assertEquals(first, score.instrumentsAt(1).size)
            assertEquals(second, score.instrumentsAt(2).size)
            assertEquals(prefs.soundBank, container.preferences.soundBank)
        }
        try {
            compose.runOnUiThread {
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                if (android.os.Build.VERSION.SDK_INT >= 27) {
                    activity.setShowWhenLocked(true)
                    activity.setTurnScreenOn(true)
                }
                container.audio.stop()
                store.replace(ScoreDocument(ScoreContent.Tab(tab)).select(1))
            }
            activity.setContent {
                FretLogicTheme(prefs.theme, prefs.darkMode, prefs.performance) {
                    Column { ScoresPage(container, TuningCatalog.get(TuningPresetId.STANDARD), null) }
                }
            }
            compose.waitUntil(10000) {
                compose.onAllNodesWithText(activity.getString(R.string.score_instruments)).fetchSemanticsNodes().isNotEmpty()
            }
            click(R.string.score_instruments)
            click(R.string.sound_nylon)
            click(R.string.label_listen)
            compose.waitUntil(5000) { container.audio.isPlaying.value }
            click(R.string.label_cancel)
            compose.runOnIdle { assertFalse(container.audio.isPlaying.value) }
            checkSelection(0, 0)
            click(R.string.score_instruments)
            click(R.string.sound_electric)
            click(R.string.sound_bass)
            click(R.string.label_apply)
            checkSelection(2, 0)
            click(R.string.score_multi_select)
            compose.runOnIdle { assertEquals(setOf(1), store.value.document.selection) }
            click(R.string.score_multi_select_all)
            compose.runOnIdle { assertEquals(setOf(1, 2), store.value.document.selection) }
            click(R.string.score_instruments)
            compose.waitUntil(5000) {
                compose.onAllNodesWithText(activity.getString(R.string.score_instruments_mixed)).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText(activity.getString(R.string.label_apply)).assertIsNotEnabled()
            click(R.string.sound_steel)
            click(R.string.label_apply)
            checkSelection(1, 1)
            compose.runOnIdle { assertEquals(listOf(ACOUSTIC_STEEL), store.value.document.tab!!.instrumentsAt(1)) }
            click(R.string.score_undo)
            checkSelection(2, 0)
            click(R.string.score_redo)
            checkSelection(1, 1)
            click(R.string.score_multi_select)
            compose.runOnIdle { assertEquals(setOf(1), store.value.document.selection) }
            click(R.string.score_multi_select_all)
            compose.runOnIdle { assertEquals(setOf(1, 2), store.value.document.selection) }
            click(R.string.score_instruments)
            click(R.string.score_instruments_reset)
            checkSelection(0, 0)
            val progression = ChordSheetTextImporter.parse("C | G | F").getOrThrow().progression
            compose.runOnIdle { store.replace(ScoreDocument(ScoreContent.Chords(progression))) }
            click(R.string.score_multi_select)
            compose.onNodeWithText("3 · F").performClick()
            click(R.string.score_instruments)
            click(R.string.sound_nylon)
            click(R.string.sound_bass)
            click(R.string.label_apply)
            compose.runOnIdle {
                val bars = requireNotNull(store.value.document.chords).bars
                assertEquals(listOf(NYLON_CLASSICAL, FINGERSTYLE_BASS), bars[0].instruments)
                assertTrue(bars[1].instruments.isEmpty())
                assertEquals(bars[0].instruments, bars[2].instruments)
            }
            click(R.string.score_undo)
            compose.runOnIdle { assertEquals(progression, store.value.document.chords) }
        } finally {
            compose.runOnUiThread {
                container.audio.stop()
                store.update { old }
                container.session.playbackPage = page
            }
        }
    }
}
