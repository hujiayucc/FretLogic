package com.hujiayucc.fretlogic

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.model.PerformanceMode
import com.hujiayucc.fretlogic.core.theory.model.PlaybackTick
import com.hujiayucc.fretlogic.data.BottomNavigationAppearance
import com.hujiayucc.fretlogic.data.BottomNavigationStyle
import com.hujiayucc.fretlogic.debug.DebugLaunchConfig
import com.hujiayucc.fretlogic.ui.components.TablatureScoreCanvas
import com.hujiayucc.fretlogic.ui.workbench.FretWorkbench
import com.hujiayucc.fretlogic.workbench.ScoreContent
import com.hujiayucc.fretlogic.workbench.ScoreDocument
import com.hujiayucc.fretlogic.workbench.WorkbenchPage
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ScoreNavigationInsetsTest {
    @get:Rule val compose = createScoresActivityComposeRule()

    @Test
    fun playbackFollowsRowsPartiallyHiddenByEitherBar() {
        val activity = compose.activity
        val score = TablatureScore(96, 4, 4, 4f, 8, 32, 12, emptyList(), (1..12).toList())
        val tick = mutableStateOf<PlaybackTick?>(null)
        val padding = PaddingValues(top = 64.dp, bottom = 80.dp)
        compose.activity.setContent {
            DefaultTestTheme {
                Box(Modifier.height(500.dp)) {
                    TablatureScoreCanvas(score, tick.value, "staff", contentPadding = padding)
                }
            }
        }
        val list = compose.onNodeWithContentDescription("staff")
        fun row(measure: Int) = compose.onNodeWithContentDescription(
            activity.getString(R.string.score_import_tab_measure, measure),
            useUnmergedTree = true
        )
        val viewport = list.fetchSemanticsNode().boundsInRoot
        val safeTop = viewport.top + with(compose.density) { 64.dp.toPx() }
        val safeBottom = viewport.bottom - with(compose.density) { 80.dp.toPx() }
        fun follow(measure: Int) {
            compose.runOnUiThread { tick.value = PlaybackTick(measure - 1, 0, emptySet()) }
            val bounds = row(measure).fetchSemanticsNode().boundsInRoot
            assertTrue("Playing row $measure must clear both bars", bounds.top >= safeTop - 1 && bounds.bottom <= safeBottom + 1)
        }
        assertTrue(row(3).fetchSemanticsNode().boundsInRoot.bottom > safeBottom)
        follow(3)
        assertTrue(row(2).fetchSemanticsNode().boundsInRoot.top < safeTop)
        follow(2)
    }

    @Test
    fun importedScoreContentClearsWorkbenchBarsForEveryNavigationStyle() {
        val activity = compose.activity
        val container = (activity.application as FretLogicApplication).container
        compose.waitUntil(10_000) { container.ready }
        val session = container.session
        val previousPreferences = container.preferences
        val previousDebug = container.appliedDebugConfig
        val originalEditor = session.scores.value
        val previousPage = session.page
        val score = TablatureScore(96, 4, 4, 4f, 8, 32, 40, emptyList(), (2..40 step 2).toList())
        val debug = DebugLaunchConfig(tab = "scores")
        try {
            compose.runOnUiThread {
                container.appliedDebugConfig = null
                session.scores.replace(ScoreDocument(ScoreContent.Tab(score), startBar = 0))
                session.page = WorkbenchPage.SCORES
                container.applyPreviewPreferences {
                    it.copy(bottomNavigationAppearance = BottomNavigationAppearance.FLAT,
                        performance = PerformanceMode.POWER_SAVER)
                }
            }
            compose.activity.setContent { FretWorkbench(debug, container, {}, {}) }

            compose.waitForIdle()

            val toolbar = compose.onNodeWithContentDescription(activity.getString(R.string.label_settings))
            val navigation = compose.onNode(hasText(activity.getString(R.string.tab_scores)) and isSelectable())
            val practiceButton = compose.onNodeWithText(activity.getString(R.string.practice_title))
            val list = compose.onNodeWithContentDescription(activity.getString(R.string.view_tab))
            val firstSystem = compose.onNodeWithContentDescription(activity.getString(R.string.score_measure_range, 1, 2))
            val lastSystem = compose.onNodeWithContentDescription(activity.getString(R.string.score_measure_range, 39, 40))

            for (style in BottomNavigationStyle.entries) {
                compose.runOnUiThread {
                    container.applyPreviewPreferences { it.copy(bottomNavigationStyle = style) }
                }
                compose.waitForIdle()
                list.performScrollToIndex(0)
                val rail = compose.onRoot().fetchSemanticsNode().size.width >= with(compose.density) { 600.dp.roundToPx() }
                val toolbarBounds = toolbar.fetchSemanticsNode().boundsInRoot
                val navigationBounds = navigation.fetchSemanticsNode().boundsInRoot
                practiceButton.assertIsDisplayed()
                val practiceBounds = practiceButton.fetchSemanticsNode().boundsInRoot
                assertTrue("$style practice controls overlap the toolbar", practiceBounds.top >= toolbarBounds.bottom - 1)
                if (rail) {
                    assertTrue("$style practice controls overlap the rail", practiceBounds.left >= navigationBounds.right - 1)
                } else {
                    assertTrue("$style practice controls overlap navigation", practiceBounds.bottom <= navigationBounds.top + 1)
                }

                // Each staff row is keyed by the zero-based index of its first measure.
                // The tool panel is a list header on phones and a separate column on tablets.
                list.performScrollToKey(0)
                firstSystem.assertIsDisplayed()
                val firstBounds = firstSystem.fetchSemanticsNode().boundsInRoot
                assertTrue("$style first system overlaps the toolbar", firstBounds.top >= toolbarBounds.bottom - 1)

                list.performScrollToKey(38)
                lastSystem.assertIsDisplayed()
                val finalBounds = lastSystem.fetchSemanticsNode().boundsInRoot
                assertTrue("$style final system overlaps the toolbar", finalBounds.top >= toolbarBounds.bottom - 1)
                if (rail) {
                    assertTrue("$style final system overlaps the rail", finalBounds.left >= navigationBounds.right - 1)
                } else {
                    assertTrue("$style final system overlaps navigation", finalBounds.bottom <= navigationBounds.top + 1)
                }
            }
        } finally {
            compose.runOnUiThread {
                session.scores.update { originalEditor }
                session.page = previousPage
                container.appliedDebugConfig = previousDebug
                container.applyPreviewPreferences { previousPreferences }
            }
        }
    }
}
