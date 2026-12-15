package com.hujiayucc.fretlogic

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.hujiayucc.fretlogic.core.score.ScorePlan
import com.hujiayucc.fretlogic.data.ScoreImportMode
import com.hujiayucc.fretlogic.ui.score.ScoreCreationDialog
import com.hujiayucc.fretlogic.ui.score.ScoreImportDialog
import com.hujiayucc.fretlogic.ui.settings.ScoreApiSettings
import org.junit.Rule
import org.junit.Test

class ScoreRecoverySettingsTest {
    @get:Rule val compose = createScoresActivityComposeRule()

    @Test fun onlyOfficialResponsesShowsBackgroundSwitch() {
        val activity = compose.activity
        val app = activity.application as FretLogicApplication
        compose.runOnUiThread {
            activity.setContent {
                DefaultTestTheme {
                    Column(Modifier.verticalScroll(rememberScrollState())) { ScoreApiSettings(app.container) }
                }
            }
        }
        val section = compose.onNodeWithText(activity.getString(R.string.ai_settings))
        compose.onNodeWithText("API Key").assertDoesNotExist()
        section.performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
        val background = "score-background-mode"
        val local = "score-local-recovery"
        fun select(label: String) {
            compose.onNodeWithText(label).performScrollTo().performClick().assertIsSelected()
        }
        compose.waitUntil(5000) {
            compose.onAllNodes(hasText("API Key") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        select("API Key")
        select("OpenAI")
        select("OpenAI Responses")
        compose.onNodeWithTag(background, useUnmergedTree = true).assertExists()
        compose.onNodeWithTag(local, useUnmergedTree = true).assertDoesNotExist()
        select("ChatGPT")
        compose.onNodeWithTag(background, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("score-plan-recovery").assertExists()
        val login = compose.onNodeWithTag("score-plan-login")
        if (app.container.scoreApiStore.chatGpt.activeClient() == null) login.assertExists()
        else login.assertDoesNotExist()
        ScorePlan.entries.forEach { provider ->
            compose.onNodeWithTag("score-plan-${provider.name}").performScrollTo().performClick().assertIsSelected()
            compose.onNodeWithTag(background, useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithTag(local, useUnmergedTree = true).assertExists()
        }
        select("API Key")
        select("OpenAI Chat")
        compose.onNodeWithTag(background, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag(local, useUnmergedTree = true).assertExists()
        select("DeepSeek")
        select("OpenAI Responses")
        compose.onNodeWithTag(background, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag(local, useUnmergedTree = true).assertExists()
        compose.onNodeWithText(activity.getString(R.string.label_cancel)).performScrollTo().performClick()
        compose.onNodeWithText("API Key").assertDoesNotExist()
        section.assertIsDisplayed()
        section.performClick()
        compose.onNodeWithText("API Key").assertExists()
        section.performScrollTo().performClick()
        compose.onNodeWithText("API Key").assertDoesNotExist()
    }

    @Test fun creationSettingsStayInTheDialogAndKeepThePrompt() {
        val activity = compose.activity
        val container = (activity.application as FretLogicApplication).container
        compose.runOnUiThread {
            activity.setContent {
                DefaultTestTheme {
                    ScoreCreationDialog(container, 90, "C", { error("Unexpected creation") }, { error("Lost prompt") })
                }
            }
        }
        checkDraftAndSettings(R.string.ai_create_prompt, R.string.ai_create_button)
    }

    @Test fun importSettingsStayInTheDialogAndKeepTheSource() {
        val activity = compose.activity
        val container = (activity.application as FretLogicApplication).container
        compose.waitUntil(10_000) { container.ready }
        val previous = container.preferences.scoreImportMode
        try {
            compose.runOnUiThread {
                container.applyPreviewPreferences { it.copy(scoreImportMode = ScoreImportMode.TRANSCRIBE) }
                activity.setContent {
                    DefaultTestTheme {
                        ScoreImportDialog(container, { error("Lost source") }, { error("Unexpected import") },
                            { error("Unexpected TAB import") })
                    }
                }
            }
            checkDraftAndSettings(R.string.ai_source_text, R.string.ai_review)
        } finally {
            compose.runOnUiThread { container.applyPreviewPreferences { it.copy(scoreImportMode = previous) } }
        }
    }

    private fun checkDraftAndSettings(inputLabel: Int, submitLabel: Int) {
        fun control(id: Int) = compose.onNodeWithText(compose.activity.getString(id))
        val draft = "C | Am | F | G"
        control(inputLabel).performScrollTo().performTextInput(draft)
        control(submitLabel).assertIsEnabled()
        control(R.string.ai_settings).performScrollTo().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("API Key") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodes(isDialog()).assertCountEquals(1)
        compose.onNodeWithText("API Key").performScrollTo().performClick()
        control(R.string.ai_protocol_label).performScrollTo().assertIsDisplayed()
        compose.onAllNodes(hasText(compose.activity.getString(submitLabel)) and isEnabled()).assertCountEquals(0)
        control(R.string.ai_model).performScrollTo().performTouchInput { click() }
        control(R.string.ai_model).assertIsFocused()
        // A Compose click can reach a control behind the keyboard. Verify the on-screen target.
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.waitForIdle()
        control(R.string.label_cancel).performScrollTo().assertIsDisplayed()
        val cancel = By.pkg(compose.activity.packageName).text(compose.activity.getString(R.string.label_cancel))
        requireNotNull(device.wait(Until.findObject(cancel), 3_000)) { "Cancel is hidden by the keyboard" }.click()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("API Key").fetchSemanticsNodes().isEmpty() }
        control(inputLabel).assertTextContains(draft)
        control(submitLabel).assertIsEnabled()
    }
}
