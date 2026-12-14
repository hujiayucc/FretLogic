package com.hujiayucc.fretlogic

import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import com.hujiayucc.fretlogic.ui.onboarding.AudioLicense
import com.hujiayucc.fretlogic.ui.onboarding.AudioLicensesButton
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AudioLicensesUiTest {
    @get:Rule val compose = createScoresActivityComposeRule()

    @Test fun allAudioLicensesOpenWithExactTextAndReturnToList() {
        val activity = compose.activity
        fun read(path: String) = activity.assets.open(path).bufferedReader().use { it.readText() }
        val entries = Json.decodeFromString<List<AudioLicense>>(read("audio_licenses.json"))
        assertEquals(6, entries.size)
        compose.runOnUiThread {
            activity.setContent { DefaultTestTheme { AudioLicensesButton() } }
        }
        compose.onNodeWithText(activity.getString(R.string.components_transcribe_licenses)).performClick()
        for (entry in entries) {
            val expected = read(entry.asset)
            compose.waitUntil(5000) { compose.onAllNodesWithText(entry.title).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(entry.title).performScrollTo().performClick()
            val copy = activity.getString(R.string.label_copy)
            compose.waitUntil(5000) { compose.onAllNodesWithText(copy).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(copy).assertHasClickAction()
            compose.onNodeWithText(expected).assertExists()
            val scroll = compose.onNode(hasScrollAction() and hasAnyDescendant(hasText(expected)))
            scroll.performSemanticsAction(SemanticsActions.ScrollBy) { assertTrue(it(0f, 1000000f)) }
            compose.waitForIdle()
            val range = scroll.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
            assertTrue(range.maxValue() > 0f)
            assertEquals(range.maxValue(), range.value(), 1f)
            compose.onNodeWithText(activity.getString(R.string.audio_license_back)).performClick()
            compose.onNodeWithText(entry.title).assertIsDisplayed()
        }
        compose.onNodeWithText(activity.getString(R.string.label_done)).performClick()
    }
}
