package com.hujiayucc.fretlogic

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.test.*
import com.hujiayucc.fretlogic.core.score.ScoreApiProtocol
import com.hujiayucc.fretlogic.core.score.ScoreFailureDiagnostic
import com.hujiayucc.fretlogic.core.score.ScoreImageInfo
import com.hujiayucc.fretlogic.core.score.ScoreIssue
import com.hujiayucc.fretlogic.core.score.ScoreStage
import com.hujiayucc.fretlogic.core.score.ScoreStreamDelta
import com.hujiayucc.fretlogic.core.score.ScoreStreamKind
import com.hujiayucc.fretlogic.ui.score.ScoreStreamOutput
import com.hujiayucc.fretlogic.ui.score.ScoreStreamPreview
import com.hujiayucc.fretlogic.ui.score.MarkdownBlockParser
import com.hujiayucc.fretlogic.ui.score.MarkdownDocument
import com.hujiayucc.fretlogic.ui.score.materialOnSurfaceContrast
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ScoreMarkdownUiTest {
    @get:Rule val compose = createScoresActivityComposeRule()

    @Test
    fun reasoningStartsExpandedAndCanBeCollapsedAndExpanded() {
        val output = ScoreStreamOutput().apply {
            update(1, 1, ScoreStage.RECEIVE)
            append(1, 1, ScoreStreamDelta(ScoreStreamKind.THOUGHT, "# Analysis\n\nReadable reasoning"))
        }
        compose.runOnUiThread {
            compose.activity.setContent {
                DefaultTestTheme {
                    Column { ScoreStreamPreview(output, receiving = true, issue = null, repairing = false) }
                }
            }
        }
        compose.waitForIdle()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Readable reasoning").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(compose.activity.getString(R.string.ai_stream_collapse_thoughts)).performClick()
        compose.onNodeWithText("Readable reasoning").assertDoesNotExist()
        compose.onNodeWithText(compose.activity.getString(R.string.ai_stream_expand_thoughts)).performClick()
        compose.onNodeWithText("Readable reasoning").assertExists()
    }

    @Test
    fun defaultThemeTextColorsMeetReadableContrast() {
        val measured = AtomicReference<Float>()
        compose.runOnUiThread {
            compose.activity.setContent {
                DefaultTestTheme {
                    MarkdownDocument(MarkdownBlockParser.parse("# Theme test\n\nReadable body"))
                    val colors = MaterialTheme.colorScheme
                    SideEffect { measured.set(materialOnSurfaceContrast(colors)) }
                }
            }
        }
        compose.waitForIdle()
        assertTrue("Insufficient text contrast", measured.get() >= 4.5f)
    }

    @Test
    fun copyingFailureDetailsIncludesSafeContextOnly() {
        val output = ScoreStreamOutput().apply { update(1, 1, ScoreStage.PARSE) }
        val diagnostic = ScoreFailureDiagnostic(
            ScoreStage.PARSE,
            ScoreApiProtocol.CHAT_COMPLETIONS,
            "ai_issue_json",
            "ScoreIssue",
            page = 2,
            pageCount = 3,
            image = ScoreImageInfo(1654, 2338, 1654, 2338, 512_000, "image/jpeg", "high"),
            modelReason = "Visible guitar tablature detected. See https://private.invalid/path?token=hidden API key SECRET_TOKEN sk-abcdefghijklmnop",
            modelIssue = "One measure is partly obscured.",
            responseSummary = "status=incomplete; output[0]=message; kind=unreadable"
        )
        compose.runOnUiThread {
            compose.activity.setContent {
                DefaultTestTheme {
                    Column {
                        ScoreStreamPreview(output, receiving = false,
                            issue = ScoreIssue(com.hujiayucc.fretlogic.core.score.R.string.ai_issue_json),
                            repairing = false, diagnostic = diagnostic)
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText(compose.activity.getString(R.string.ai_diagnostics_show)).performClick()
        val page = compose.activity.getString(R.string.ai_diagnostic_page, 2, 3)
        val image = compose.activity.resources.getQuantityString(
            R.plurals.ai_diagnostic_image, 512_000,
            "1654×2338", "1654×2338", 512_000, "image/jpeg", "high"
        )
        compose.onNodeWithText(page).assertExists()
        compose.onNodeWithText(image).assertExists()
        compose.onNodeWithText(compose.activity.getString(R.string.ai_diagnostic_reason,
            "Visible guitar tablature detected. See [redacted URL] API key [redacted] [redacted key]")).assertExists()
        compose.onNodeWithText(compose.activity.getString(R.string.ai_diagnostic_issue,
            "One measure is partly obscured.")).assertExists()
        compose.onNodeWithText(compose.activity.getString(R.string.ai_diagnostic_response,
            "status=incomplete; output[0]=message; kind=unreadable")).assertExists()
        compose.onNodeWithText(compose.activity.getString(R.string.ai_diagnostics_copy)).performClick()
        val clipboard = compose.activity.getSystemService(android.content.ClipboardManager::class.java)
            ?.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
        assertTrue("Copied diagnostics were missing the stage: $clipboard",
            clipboard.contains(compose.activity.getString(com.hujiayucc.fretlogic.core.score.R.string.ai_stage_parse)))
        assertTrue(clipboard.contains("CHAT_COMPLETIONS"))
        assertTrue(clipboard.contains("ai_issue_json"))
        assertTrue(clipboard.contains(page))
        assertTrue(clipboard.contains(image))
        assertTrue(clipboard.contains("kind=unreadable"))
        assertFalse(clipboard.contains("http"))
        assertFalse(clipboard.contains("SECRET_TOKEN"))
        assertFalse(clipboard.contains("abcdefghijklmnop"))
        compose.onNodeWithText(compose.activity.getString(R.string.ai_diagnostics_copied)).assertExists()
    }

    @Test
    fun rapidScoreUpdatesKeepTheLastBlockVisibleWithoutTouch() {
        val output = ScoreStreamOutput().apply {
            update(1, 1, ScoreStage.RECEIVE)
            append(1, 1, "START".padEnd(256))
        }
        compose.runOnUiThread {
            compose.activity.setContent {
                DefaultTestTheme {
                    Column { ScoreStreamPreview(output, receiving = true, issue = null, repairing = false) }
                }
            }
        }
        compose.onNodeWithTag("ai-score-stream").assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        try {
            repeat(12) {
                output.append(1, 1, "01234567".repeat(768))
                compose.mainClock.advanceTimeBy(112)
            }
            output.append(1, 1, "TAIL")
            compose.mainClock.advanceTimeBy(1_000)
        } finally {
            compose.mainClock.autoAdvance = true
        }
        compose.onNodeWithText("TAIL").assertIsDisplayed()
    }

    @Test
    fun userScrollPausesTailFollowAndReturningToTheEndResumesIt() {
        val output = ScoreStreamOutput().apply {
            update(1, 1, ScoreStage.RECEIVE)
            append(1, 1, ScoreStreamDelta(
                ScoreStreamKind.THOUGHT,
                (0..29).joinToString("\n\n") { "Paragraph $it" }
            ))
        }
        compose.runOnUiThread {
            compose.activity.setContent {
                DefaultTestTheme {
                    Column { ScoreStreamPreview(output, receiving = true, issue = null, repairing = false) }
                }
            }
        }
        compose.waitForIdle()
        val stream = compose.onNodeWithTag("ai-thought-stream")
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Paragraph 29").fetchSemanticsNodes().isNotEmpty()
        }
        stream.performTouchInput { swipeDown() }
        output.append(1, 1, ScoreStreamDelta(ScoreStreamKind.THOUGHT, "\n\nParagraph 30"))
        compose.waitForIdle()
        compose.onNodeWithText("Paragraph 30").assertDoesNotExist()

        repeat(4) { stream.performTouchInput { swipeUp() } }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Paragraph 30").fetchSemanticsNodes().isNotEmpty()
        }
        output.append(1, 1, ScoreStreamDelta(ScoreStreamKind.THOUGHT, "\n\nParagraph 31"))
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Paragraph 31").fetchSemanticsNodes().isNotEmpty()
        }
    }
}
