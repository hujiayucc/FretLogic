package com.hujiayucc.fretlogic

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.model.PerformanceMode
import com.hujiayucc.fretlogic.core.theory.model.Progression
import com.hujiayucc.fretlogic.core.theory.model.ProgressionBar
import com.hujiayucc.fretlogic.core.theory.model.TuningPresetId
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import com.hujiayucc.fretlogic.ui.pages.LabPage
import com.hujiayucc.fretlogic.ui.theme.AppThemeStyle
import com.hujiayucc.fretlogic.ui.theme.DarkModePreference
import com.hujiayucc.fretlogic.ui.theme.FretLogicTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LabPageSelectionTest {
    @get:Rule val compose = createScoresActivityComposeRule()

    @Test
    fun playbackKeepsEditingAndDeletionOnTheSelectedBar() {
        val activity = compose.activity
        val container = (activity.application as FretLogicApplication).container
        val session = container.session
        val audio = container.audio
        compose.waitUntil(10_000) { container.ready }
        val previousPreferences = container.preferences
        val previousProgression = session.progression
        val previousSelection = session.selectedBar
        val previousPlaybackPage = session.playbackPage
        val previousVoicings = session.playingVoicings
        val previousAvailable = session.labAvailableVoicings
        val chordNames = listOf("C", "G", "Am", "F")
        val progression = Progression(id = "lab-selection-test", bars = chordNames.map { name ->
            ProgressionBar(id = name, chord = requireNotNull(ChordParser.parse(name)))
        })
        val tuning = TuningCatalog.get(TuningPresetId.STANDARD)

        fun action(id: Int) = compose.onNodeWithText(activity.getString(id))
        fun bar(number: Int, chord: String) = compose.onNodeWithText("$number · $chord")
        fun selectedBars(): List<String> = chordNames.filterIndexed { index, chord ->
            bar(index + 1, chord).fetchSemanticsNode().config[SemanticsProperties.Selected]
        }

        try {
            compose.runOnUiThread {
                audio.stop()
                container.applyPreviewPreferences { it.copy(capo = 0, bpm = 48, loop = true) }
                session.replaceProgression(progression)
                session.selectedBar = 0
            }
            val heights = mutableListOf<Int>()
            activity.setContent {
                FretLogicTheme(AppThemeStyle.CLASSIC_STUDIO, DarkModePreference.FOLLOW_SYSTEM, PerformanceMode.POWER_SAVER) {
                    Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
                        .verticalScroll(rememberScrollState()).onSizeChanged { heights.add(it.height) }) {
                        LabPage(container, tuning, backup = {})
                    }
                }
            }
            compose.waitUntil(10_000) {
                compose.onAllNodes(hasText(activity.getString(R.string.label_play)) and isEnabled())
                    .fetchSemanticsNodes().isNotEmpty()
            }
            bar(1, "C").assertIsSelected()
            action(R.string.label_play).performClick()
            compose.waitUntil(15_000) { audio.isPlaying.value && audio.playbackPosition.value?.barIndex == 1 }

            val selectedOnSecondBar = selectedBars()
            bar(3, "Am").performScrollTo().performClick()
            val selectedAfterTap = selectedBars()
            action(R.string.label_edit_bar).performScrollTo().performClick()
            compose.onNode(hasSetTextAction() and hasText("Am")).assertIsDisplayed()
            action(R.string.label_cancel).performClick()

            action(R.string.label_remove).performScrollTo().performClick()
            compose.runOnIdle {
                assertEquals(listOf("C", "G", "F"), session.progression.bars.map { it.id })
            }
            action(R.string.label_play).assertExists()
            action(R.string.score_undo).performScrollTo().performClick()
            compose.runOnIdle {
                assertEquals(progression, session.progression)
                assertEquals(2, session.selectedBar)
            }
            val duplicate = action(R.string.ui_duplicate_bar).performScrollTo()
            val before = compose.runOnIdle { heights.last().also { heights.clear() } }
            duplicate.performClick()
            compose.runOnIdle {
                assertEquals(listOf("C", "G", "Am", "Am", "F"), session.progression.bars.map { it.chord.displayName() })
                assertEquals(5, session.progression.bars.distinctBy { it.id }.size)
                assertEquals(3, session.selectedBar)
            }
            compose.onNodeWithContentDescription(activity.getString(R.string.ui_move_right)).performScrollTo().performClick()
            compose.runOnIdle {
                assertEquals(listOf("C", "G", "Am", "F", "Am"), session.progression.bars.map { it.chord.displayName() })
                assertEquals(4, session.selectedBar)
                assertTrue("Recomputing voicings collapsed the editor from $before to $heights",
                    heights.all { it >= before })
            }
            assertEquals("Playback must leave the editing selection on the first bar", listOf("C"), selectedOnSecondBar)
            assertEquals("Tapping a bar during playback must visibly select the edit target", listOf("Am"), selectedAfterTap)
        } finally {
            compose.runOnUiThread {
                audio.stop()
                session.replaceProgression(previousProgression)
                session.selectedBar = previousSelection
                session.playbackPage = previousPlaybackPage
                session.playingVoicings = previousVoicings
                session.labAvailableVoicings = previousAvailable
                container.applyPreviewPreferences { previousPreferences }
            }
        }
    }
}
