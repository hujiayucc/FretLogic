package com.hujiayucc.fretlogic

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.ui.settings.EffortSlider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ScoreEffortSliderTest {
    @get:Rule val compose = createScoresActivityComposeRule()

    private val levels = listOf("none", "", "minimal", "low", "medium", "high", "xhigh")
    private val labels = listOf(R.string.ai_effort_off, R.string.label_auto, R.string.ai_effort_minimal,
        R.string.ai_effort_low, R.string.ai_effort_medium, R.string.ai_effort_high, R.string.ai_effort_xhigh)
    private val value = mutableStateOf("")
    private val enabled = mutableStateOf(true)
    private val narrow = mutableStateOf(false)
    private val slider get() = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))

    private fun showSlider() {
        val activity = compose.activity
        compose.runOnUiThread {
            activity.setContent {
                CompositionLocalProvider(
                    LocalDensity provides Density(LocalDensity.current.density, if (narrow.value) 1.4f else 1f)
                ) {
                    DefaultTestTheme {
                        Box(Modifier.width(if (narrow.value) 213.dp else 280.dp)) {
                            EffortSlider(value.value, enabled.value) { value.value = it }
                        }
                    }
                }
            }
        }
    }

    private fun verify(index: Int) {
        val semantics = slider.fetchSemanticsNode().config
        val range = semantics[SemanticsProperties.ProgressBarRangeInfo]
        assertEquals(0f..6f, range.range)
        assertEquals(5, range.steps)
        assertEquals(index.toFloat(), range.current, 0.001f)
        assertEquals(levels[index], value.value)
        val label = semantics[SemanticsProperties.StateDescription]
        val text = compose.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val thumb = compose.onNodeWithTag("effortThumb", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val track = compose.onNodeWithTag("effortVisibleTrack", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("thumb=$thumb track=$track", thumb.width > 0 && thumb.left >= track.left &&
            thumb.right <= track.right && thumb.top >= track.top && thumb.bottom <= track.bottom)
        val edgeGap = with(compose.density) { 2.dp.roundToPx().toFloat() }
        if (index == 0) assertEquals(edgeGap, thumb.left - track.left, 1f)
        if (index == levels.lastIndex) assertEquals(edgeGap, track.right - thumb.right, 1f)
        assertEquals(text.center.x, thumb.center.x, 1f)
        assertEquals(track.center.y, thumb.center.y, 1f)
    }

    @Test fun labelsAndTrackSelectExactlySevenPositions() {
        showSlider()
        val resources = compose.activity.resources
        verify(1)
        for (i in levels.indices) {
            compose.onNodeWithText(resources.getString(labels[i])).performClick()
            verify(i)
        }
        // Slider semantics extend outside the physical track for accessibility.
        val track = compose.onNodeWithTag("effortTrack", useUnmergedTree = true)
        repeat(28) { step ->
            track.performTouchInput { click(Offset(width * (step + 0.25f) / 28, centerY)) }
            verify(step / 4)
        }
        track.performTouchInput { swipe(Offset(width * 0.93f, centerY), Offset(-width.toFloat(), centerY)) }
        verify(0)
        track.performTouchInput { swipe(Offset(width * 0.07f, centerY), Offset(width * 2f, centerY)) }
        verify(6)
        track.performTouchInput {
            swipe(centerRight, centerLeft, durationMillis = 100)
            swipe(centerLeft, centerRight, durationMillis = 100)
            swipe(centerRight, center, durationMillis = 100)
        }
        verify(3)
        compose.runOnIdle { enabled.value = false }
        slider.assertIsNotEnabled()
        track.performTouchInput { click(centerLeft) }
        compose.onNodeWithText(resources.getString(labels.first())).assertIsNotEnabled()
        verify(3)
    }

    @Test fun restoredValuesAlignAtNormalAndLargeFontSizes() {
        showSlider()
        for (small in listOf(false, true)) {
            compose.runOnIdle { narrow.value = small }
            for (i in levels.indices.reversed()) {
                compose.runOnIdle { value.value = levels[i] }
                verify(i)
            }
        }
    }
}
