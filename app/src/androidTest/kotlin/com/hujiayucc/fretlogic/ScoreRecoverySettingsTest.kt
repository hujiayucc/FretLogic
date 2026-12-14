package com.hujiayucc.fretlogic

import androidx.activity.compose.setContent
import com.hujiayucc.fretlogic.core.score.ScorePlan
import androidx.compose.ui.test.*
import com.hujiayucc.fretlogic.ui.settings.ScoreApiSettingsDialog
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
                    ScoreApiSettingsDialog(app.container) {}
                }
            }
        }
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
    }
}
