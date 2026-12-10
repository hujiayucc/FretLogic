package com.hujiayucc.fretlogic

import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.hujiayucc.fretlogic.core.score.ScoreApiConfig
import com.hujiayucc.fretlogic.core.score.ScoreConverter
import com.hujiayucc.fretlogic.core.score.ScoreStreamDelta
import com.hujiayucc.fretlogic.core.score.ScoreStreamKind
import com.hujiayucc.fretlogic.core.theory.model.Progression
import com.hujiayucc.fretlogic.data.ScoreImportMode
import com.hujiayucc.fretlogic.data.WorkbenchStore
import com.hujiayucc.fretlogic.ui.score.ScoreImportDialog
import com.hujiayucc.fretlogic.ui.theme.AppThemeStyle
import com.hujiayucc.fretlogic.ui.theme.DarkModePreference
import com.hujiayucc.fretlogic.ui.theme.FretLogicTheme
import com.hujiayucc.fretlogic.core.theory.model.PerformanceMode
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScoreStreamStressTest {
    private fun visible(device: UiDevice, selector: androidx.test.uiautomator.BySelector): UiObject2 =
        requireNotNull(device.wait(Until.findObject(selector), 12_000)) { "Missing streamed score control $selector" }

    @Test
    fun longJsonStreamRemainsScrollableAndCancelableAndRetryImportsCompleteScore() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val container = (context.applicationContext as FretLogicApplication).container
        val originalPreferences = runBlocking { WorkbenchStore(context).state.first().preferences }
        val device = UiDevice.getInstance(instrumentation)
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
        val converter = ScoreConverter(
            { ScoreApiConfig("https://example.invalid/v1", "fixture", "fixture") },
            pause = {}
        ) { _, _, emit ->
            if (attempts.incrementAndGet() == 1) {
                try {
                    emit(ScoreStreamDelta(ScoreStreamKind.SCORE, "{\"kind\":\"chords\",\"title\":\"START".padEnd(256, ' ')))
                    startBurst.await()
                    repeat(200_000) { index ->
                        emit(ScoreStreamDelta(ScoreStreamKind.SCORE, token))
                        if (index % 1_024 == 0) delay(8)
                    }
                    emit(ScoreStreamDelta(ScoreStreamKind.SCORE, "TAIL"))
                    filled.complete(Unit)
                    awaitCancellation()
                } finally {
                    canceled.complete(Unit)
                }
            } else {
                var index = 0
                while (index < reply.length) {
                    val end = minOf(index + 17, reply.length)
                    emit(ScoreStreamDelta(ScoreStreamKind.SCORE, reply.substring(index, end)))
                    index = end
                }
                reply
            }
        }
        val launch = launchScoresActivity(context, instrumentation)
        try {
            container.applyPreviewPreferences { it.copy(scoreImportMode = ScoreImportMode.TRANSCRIBE) }
            instrumentation.runOnMainSync {
                launch.activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val open = mutableStateOf(true)
                launch.activity.setContent {
                    FretLogicTheme(AppThemeStyle.CLASSIC_STUDIO, DarkModePreference.LIGHT,
                        PerformanceMode.POWER_SAVER, glassMotion = false) {
                        if (open.value) ScoreImportDialog(container, { open.value = false }, result::set,
                            { error("Unexpected TAB") }, converter)
                    }
                }
            }

            val fieldSelector = By.clazz("android.widget.EditText")
            var source = device.wait(Until.findObject(fieldSelector), 2_000)
            repeat(6) {
                if (source == null) {
                    scrollVertically(device, context.packageName, Direction.DOWN, 0.7f)
                    source = device.wait(Until.findObject(fieldSelector), 1_000)
                }
            }
            requireNotNull(source) { "Score import source field is not visible" }.text = "chord sheet"
            visible(device, By.text(context.getString(R.string.ai_review))).click()
            withTimeout(10_000) { while (attempts.get() == 0) delay(16) }
            startBurst.complete(Unit)

            val main = Handler(Looper.getMainLooper())
            repeat(12) {
                val responded = CountDownLatch(1)
                main.post { responded.countDown() }
                assertTrue("The UI thread is blocked during streaming", responded.await(2, TimeUnit.SECONDS))
                android.os.SystemClock.sleep(80)
            }
            withTimeout(20_000) { filled.await() }
            visible(device, By.text("TAIL"))
            val scrollables = device.findObjects(By.pkg(context.packageName).scrollable(true))
            val scrollableBounds = scrollables.joinToString { it.visibleBounds.toString() }
            val streamList = scrollables.minByOrNull { it.visibleBounds.height() }
            requireNotNull(streamList) { "Stream preview has no scrollable accessibility node: $scrollableBounds" }
            val streamBounds = streamList.visibleBounds
            device.swipe(streamBounds.centerX(), streamBounds.bottom - 16, streamBounds.centerX(), streamBounds.top + 16, 20)
            var tailGone = device.wait(Until.gone(By.text("TAIL")), 500)
            if (!tailGone) {
                device.swipe(streamBounds.centerX(), streamBounds.top + 16, streamBounds.centerX(), streamBounds.bottom - 16, 20)
                tailGone = device.wait(Until.gone(By.text("TAIL")), 1_000)
            }
            assertTrue("Tail marker remained visible after scrolling, scrollables=$scrollableBounds", tailGone)

            visible(device, By.text(context.getString(R.string.ai_cancel))).click()
            withTimeout(3_000) { canceled.await() }
            assertTrue(device.wait(Until.hasObject(By.text(context.getString(com.hujiayucc.fretlogic.core.score.R.string.ai_cancelled))), 10_000))
            assertNull(result.get())

            visible(device, By.text(context.getString(R.string.ai_review))).click()
            val addSelector = By.text(context.getString(R.string.score_import_add)).enabled(true)
            var addButton = device.wait(Until.findObject(addSelector), 5_000)
            repeat(5) {
                if (addButton == null) {
                    scrollVertically(device, context.packageName, Direction.DOWN, 0.7f)
                    addButton = device.wait(Until.findObject(addSelector), 2_000)
                }
            }
            if (addButton == null) {
                val debug = java.io.File(context.cacheDir, "stream-import-debug.xml")
                device.dumpWindowHierarchy(debug)
                error("Completed chord sheet not importable, attempts=${attempts.get()}, titleSize=${reply.length}, UI=${debug.readText().take(6000)}")
            }
            addButton.click()
            assertTrue(device.wait(Until.gone(By.text(context.getString(R.string.score_import_title))), 10_000))
            assertEquals(symbols, result.get()?.bars?.map { it.chord.displayName() })
            assertEquals(2, attempts.get())
        } finally {
            startBurst.complete(Unit)
            instrumentation.runOnMainSync { container.applyPreviewPreferences { it.copy(scoreImportMode = originalPreferences.scoreImportMode) } }
            launch.close(instrumentation)
        }
    }
}
