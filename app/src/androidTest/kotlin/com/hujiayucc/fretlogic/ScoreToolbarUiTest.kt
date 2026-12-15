package com.hujiayucc.fretlogic

import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.theory.model.PerformanceMode
import com.hujiayucc.fretlogic.debug.DebugLaunchConfig
import com.hujiayucc.fretlogic.ui.workbench.FretWorkbench
import com.hujiayucc.fretlogic.workbench.ScoreContent
import com.hujiayucc.fretlogic.workbench.ScoreDocument
import com.hujiayucc.fretlogic.workbench.ScoreEditorStore
import com.hujiayucc.fretlogic.workbench.WorkbenchPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ScoreToolbarUiTest {
    @get:Rule val compose = createScoresActivityComposeRule()

    private fun label(id: Int) = compose.activity.getString(id)
    private fun button(id: Int) = compose.onNodeWithContentDescription(label(id))
    private fun mode(id: Int) = compose.onNode(hasText(label(id)) or hasContentDescription(label(id)))

    @OptIn(ExperimentalTestApi::class)
    private fun withScore(size: DpSize? = null, check: (ScoreEditorStore) -> Unit) {
        val activity = compose.activity
        val container = (activity.application as FretLogicApplication).container
        compose.waitUntil(10_000) { container.ready }
        val session = container.session
        val oldScore = session.scores.value
        val oldPage = session.page
        val oldPreferences = container.preferences
        val oldDebug = container.appliedDebugConfig
        val events = (1..8).map { bar ->
            TablatureScoreEvent(bar, 0, 4, "PICK", listOf(TablatureNoteEvent(1, bar)))
        }
        val score = TablatureScore(92, 4, 4, 4f, 4, 16, 8, events, (1..8).toList())
        val debug = DebugLaunchConfig(tab = "scores")
        try {
            compose.runOnUiThread {
                container.appliedDebugConfig = null
                container.applyPreviewPreferences { it.copy(performance = PerformanceMode.POWER_SAVER) }
                session.scores.replace(ScoreDocument(ScoreContent.Tab(score), startBar = 0))
                session.page = WorkbenchPage.SCORES
            }
            activity.setContent {
                if (size == null) FretWorkbench(debug, container, {}, {})
                else DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(size)) {
                    // ForcedSize changes the layout constraints, but the host window may be wider.
                    val host = LocalWindowInfo.current
                    val density = LocalDensity.current
                    val window = remember(host, size, density) {
                        object : WindowInfo by host {
                            override val containerSize = with(density) {
                                IntSize(size.width.roundToPx(), size.height.roundToPx())
                            }
                        }
                    }
                    CompositionLocalProvider(LocalWindowInfo provides window) {
                        FretWorkbench(debug, container, {}, {})
                    }
                }
            }
            compose.waitForIdle()
            check(session.scores)
        } finally {
            compose.runOnUiThread {
                session.scores.update { oldScore }
                session.page = oldPage
                container.appliedDebugConfig = oldDebug
                container.applyPreviewPreferences { oldPreferences }
            }
        }
    }

    @Test fun historyStaysPinnedAcrossScrollingFocusAndPerformance() = withScore { store ->
        val undo = button(R.string.score_undo)
        val redo = button(R.string.score_redo)
        val staff = button(R.string.view_tab)
        val horizontal = SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange)
        fun bounds() = listOf(undo, redo).map {
            it.assertIsDisplayed().assert(!hasAnyAncestor(horizontal)).fetchSemanticsNode().boundsInRoot
        }
        val original = bounds()
        undo.assertIsNotEnabled()
        redo.assertIsNotEnabled()
        val originalDocument = store.value.document
        compose.runOnIdle { store.commit(originalDocument.copy(capo = 1)) }
        staff.performScrollToKey(7)
        undo.assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(originalDocument.capo, store.value.document.capo) }
        assertEquals(original, bounds())
        staff.performScrollToIndex(0)
        button(R.string.ui_focus).performScrollTo().performClick()
        button(R.string.ui_exit_focus).assertIsDisplayed()
        redo.assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, store.value.document.capo) }
        button(R.string.ui_zoom_in).performScrollTo().performClick()
        button(R.string.ui_zoom_reset).assertTextContains("110%")
        assertEquals(original, bounds())
        mode(R.string.ui_perform_score).performScrollTo().performClick()
        undo.assertDoesNotExist()
        redo.assertDoesNotExist()
        mode(R.string.ui_edit_score).performScrollTo().performClick()
        assertEquals(original, bounds())
        button(R.string.ui_exit_focus).performClick()
        assertEquals(original, bounds())
    }

    @Test fun twoFingerZoomLeavesTheScoreAndEditingStateAlone() = withScore { store ->
        val document = store.value.document
        button(R.string.ui_focus).performScrollTo().performClick()
        button(R.string.view_tab).performTouchInput {
            pinch(Offset(width * 0.4f, height * 0.55f), Offset(width * 0.6f, height * 0.55f),
                Offset(width * 0.32f, height * 0.55f), Offset(width * 0.68f, height * 0.55f), 460)
        }
        button(R.string.ui_zoom_reset).assert(!hasText("100%")).performScrollTo().performClick()
        button(R.string.ui_zoom_reset).assertTextContains("100%")
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        compose.runOnIdle { assertEquals(document.tab, store.value.document.tab) }
    }

    @Test fun narrowProjectMenuProvidesExportWithoutAClippedToolbarButton() =
        withScore(DpSize(280.dp, 640.dp)) {
            button(R.string.score_export_menu).assertDoesNotExist()
            button(R.string.ui_project).assertIsDisplayed().performClick()
            compose.onNodeWithText(label(R.string.ui_export)).performScrollTo().performClick()
            compose.onNodeWithText("MIDI").assertIsDisplayed()
            compose.onNodeWithText("MusicXML").assertIsDisplayed()
        }

    @Test fun tabletKeepsZoomInTheSidebarAndTheFifthsWheelSquare() =
        withScore(DpSize(1024.dp, 768.dp)) {
            val staff = button(R.string.view_tab).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            listOf(R.string.ui_focus, R.string.ui_zoom_out, R.string.ui_zoom_reset, R.string.ui_zoom_in).forEach {
                val control = button(it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                assertTrue("Side controls overlap the staff", control.right <= staff.left)
            }
            compose.onNodeWithText(label(R.string.tab_harmony)).performClick()
            val circle = compose.onNode(hasContentDescription(label(R.string.label_fifths), substring = true))
                .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertEquals(circle.width, circle.height, 1f)
        }
}
