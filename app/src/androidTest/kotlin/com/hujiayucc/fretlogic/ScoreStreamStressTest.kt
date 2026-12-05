package com.hujiayucc.fretlogic

import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.hujiayucc.fretlogic.core.theory.model.Progression
import com.hujiayucc.fretlogic.data.ScoreImportMode
import com.hujiayucc.fretlogic.data.WorkbenchStore
import com.hujiayucc.fretlogic.core.score.ScoreApiConfig
import com.hujiayucc.fretlogic.core.score.ScoreConverter
import com.hujiayucc.fretlogic.core.score.ScoreStreamDelta
import com.hujiayucc.fretlogic.core.score.ScoreStreamKind
import com.hujiayucc.fretlogic.ui.score.ScoreImportDialog
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ScoreStreamStressTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun longJsonStreamRemainsScrollableAndCancelableAndRetryImportsCompleteScore() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val container = (context.applicationContext as FretLogicApplication).container
        val saved = runBlocking { WorkbenchStore(context).state.first().preferences }
        val startBurst = CompletableDeferred<Unit>()
        val canceled = CompletableDeferred<Unit>()
        val filled = CompletableDeferred<Unit>()
        val attempts = AtomicInteger()
        val result = AtomicReference<Progression>()
        val token = "01234567"
        val symbols = List(1024) { if (it % 2 == 0) "C" else "F#m11" }
        val reply = buildJsonObject {
            put("kind", "chords")
            put("title", token.repeat(200_000))
            putJsonArray("chords") { symbols.forEach { add(it) } }
        }.toString()
        val converter = ScoreConverter({ ScoreApiConfig("https://example.invalid/v1", "fixture", "fixture") }, pause = {}) { _, _, emit ->
            if (attempts.incrementAndGet() == 1) {
                try {
                    emit(ScoreStreamDelta(ScoreStreamKind.SCORE, "{\"kind\":\"chords\",\"title\":\"START".padEnd(256, ' ')))
                    startBurst.await()
                    repeat(200_000) { i ->
                        emit(ScoreStreamDelta(ScoreStreamKind.SCORE, token))
                        if (i % 1024 == 0) delay(8)
                    }
                    emit(ScoreStreamDelta(ScoreStreamKind.SCORE, "TAIL"))
                    filled.complete(Unit)
                    awaitCancellation()
                } finally {
                    canceled.complete(Unit)
                }
            } else {
                var i = 0
                while (i < reply.length) {
                    val end = minOf(i + 17, reply.length)
                    emit(ScoreStreamDelta(ScoreStreamKind.SCORE, reply.substring(i, end)))
                    i = end
                }
                reply
            }
        }
        fun button(id: Int) = compose.onNodeWithText(context.getString(id))
        fun click(id: Int) {
            button(id).assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        }
        fun awaitText(text: String, substring: Boolean = false) = compose.waitUntil(10_000) {
            compose.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()
        }
        try {
            compose.waitUntil(8000) { container.ready }
            compose.runOnUiThread {
                val activity = compose.activity
                if (android.os.Build.VERSION.SDK_INT >= 27) {
                    activity.setTurnScreenOn(true)
                    activity.setShowWhenLocked(true)
                }
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                container.applyPreviewPreferences { it.copy(scoreImportMode = ScoreImportMode.TRANSCRIBE) }
            }
            val open = mutableStateOf(true)
            compose.setContent {
                if (open.value) ScoreImportDialog(container, { open.value = false }, result::set,
                    { error("Unexpected TAB") }, converter)
            }
            compose.onNode(hasSetTextAction()).performTextReplacement("chord sheet")
            click(R.string.ai_review)
            awaitText("START", substring = true)
            startBurst.complete(Unit)
            val main = Handler(Looper.getMainLooper())
            repeat(12) {
                val responded = CountDownLatch(1)
                main.post { responded.countDown() }
                assertTrue("The UI thread is blocked during streaming", responded.await(2, TimeUnit.SECONDS))
                android.os.SystemClock.sleep(80)
            }
            runBlocking { withTimeout(20_000) { filled.await() } }
            awaitText("TAIL")
            val scrollable = SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex) and hasAnyDescendant(hasText("TAIL"))
            compose.onNode(scrollable).performScrollToIndex(32)
            compose.onNodeWithText("TAIL").assertDoesNotExist()
            click(R.string.ai_cancel)
            runBlocking { withTimeout(3000) { canceled.await() } }
            awaitText(context.getString(com.hujiayucc.fretlogic.core.score.R.string.ai_cancelled))
            assertNull(result.get())
            click(R.string.ai_review)
            awaitText(context.getString(R.string.score_import_add))
            click(R.string.score_import_add)
            instrumentation.waitForIdleSync()
            assertEquals(symbols, result.get()?.bars?.map { it.chord.displayName() })
        } finally {
            startBurst.complete(Unit)
            compose.runOnUiThread { container.applyPreviewPreferences { it.copy(scoreImportMode = saved.scoreImportMode) } }
        }
    }
}
