package com.hujiayucc.fretlogic

import com.hujiayucc.fretlogic.debug.DebugLaunchConfig
import com.hujiayucc.fretlogic.workbench.WorkbenchPage
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.model.PerformanceMode
import com.hujiayucc.fretlogic.core.theory.model.PlaybackTick
import com.hujiayucc.fretlogic.data.BottomNavigationStyle
import com.hujiayucc.fretlogic.ui.workbench.FretWorkbench
import com.hujiayucc.fretlogic.ui.components.TablatureScoreCanvas
import com.hujiayucc.fretlogic.ui.theme.AppThemeStyle
import com.hujiayucc.fretlogic.ui.theme.DarkModePreference
import com.hujiayucc.fretlogic.ui.theme.FretLogicTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ScoreNavigationInsetsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun playbackFollowsRowsPartiallyHiddenByEitherBar() {
        val activity = compose.activity
        val score = TablatureScore(96, 4, 4, 4f, 8, 32, 12, emptyList(), (1..12).toList())
        val tick = mutableStateOf<PlaybackTick?>(null)
        val padding = PaddingValues(top = 64.dp, bottom = 80.dp)
        compose.setContent {
            FretLogicTheme(AppThemeStyle.CLASSIC_STUDIO, DarkModePreference.LIGHT, PerformanceMode.POWER_SAVER) {
                Box(Modifier.height(380.dp)) {
                    TablatureScoreCanvas(score, tick.value, "staff", contentPadding = padding)
                }
            }
        }
        val list = compose.onNodeWithContentDescription("staff")
        fun row(n: Int) = compose.onNodeWithContentDescription(activity.getString(R.string.score_import_tab_measure, n))
        val viewport = list.fetchSemanticsNode().boundsInRoot
        val safeTop = viewport.top + with(compose.density) { 64.dp.toPx() }
        val safeBottom = viewport.bottom - with(compose.density) { 80.dp.toPx() }
        fun follow(n: Int) {
            compose.runOnUiThread { tick.value = PlaybackTick(n - 1, 0, emptySet()) }
            val bounds = row(n).fetchSemanticsNode().boundsInRoot
            assertTrue("Playing row $n must clear both bars", bounds.top >= safeTop - 1 && bounds.bottom <= safeBottom + 1)
        }
        // Row 3 extends into the bottom bar. Once it is followed, row 2 ends underneath the toolbar.
        assertTrue(row(3).fetchSemanticsNode().boundsInRoot.bottom > safeBottom)
        follow(3)
        assertTrue(row(2).fetchSemanticsNode().boundsInRoot.top < safeTop)
        follow(2)
    }

    @Test fun scoreHeaderAndLastSystemClearTheWorkbenchBarsInAllNavigationStyles() {
        val activity = compose.activity
        val container = (activity.application as FretLogicApplication).container
        compose.waitUntil(10000) { container.ready }
        val previous = container.preferences
        val session = container.session
        val oldScore = session.tablatureScore
        val oldPage = session.page
        val score = TablatureScore(96, 4, 4, 4f, 8, 32, 40, emptyList(), (2..40 step 2).toList())
        val debug = DebugLaunchConfig(tab = "scores")
        try {
            compose.runOnUiThread {
                activity.enableEdgeToEdge()
                session.tablatureScore = score
                session.page = WorkbenchPage.SCORES
            }
            compose.setContent { FretWorkbench(debug, container, {}, {}) }
            val list = compose.onNodeWithContentDescription(activity.getString(R.string.view_tab))
            val settings = compose.onNodeWithContentDescription(activity.getString(R.string.label_settings))
            val nav = compose.onNode(hasText(activity.getString(R.string.tab_scores)) and isSelectable())
            val importButton = compose.onNodeWithText(activity.getString(R.string.score_import_title))
            val last = compose.onNodeWithContentDescription(activity.getString(R.string.score_measure_range, 39, 40))
            for (style in BottomNavigationStyle.entries) {
                compose.runOnUiThread {
                    container.applyPreviewPreferences { it.copy(bottomNavigationStyle = style, performance = PerformanceMode.POWER_SAVER) }
                }
                list.performScrollToIndex(0)
                val viewport = list.fetchSemanticsNode().boundsInRoot
                val topBar = settings.fetchSemanticsNode().boundsInRoot
                val bottomBar = nav.fetchSemanticsNode().boundsInRoot
                assertTrue("$style: list clipped at toolbar", viewport.top < topBar.bottom)
                assertTrue("$style: list clipped above navigation", viewport.bottom > bottomBar.top)
                assertTrue("$style: import controls covered", importButton.fetchSemanticsNode().boundsInRoot.top >= topBar.bottom)
                list.performScrollToIndex(20)
                last.assertIsDisplayed()
                val staff = last.fetchSemanticsNode().boundsInRoot
                assertTrue("$style: final staff covered", staff.bottom <= bottomBar.top && staff.top >= topBar.bottom)
            }
        } finally {
            compose.runOnUiThread {
                session.tablatureScore = oldScore
                session.page = oldPage
                container.applyPreviewPreferences { previous }
            }
        }
    }
}
