package com.hujiayucc.fretlogic

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.By
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.hujiayucc.fretlogic.core.theory.model.Progression
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.data.ScoreImportMode
import com.hujiayucc.fretlogic.data.WorkbenchStore
import com.hujiayucc.fretlogic.core.score.ScoreApiConfig
import com.hujiayucc.fretlogic.core.score.ScoreConverter
import com.hujiayucc.fretlogic.core.score.ScoreStreamDelta
import com.hujiayucc.fretlogic.core.score.ScoreStreamKind
import com.hujiayucc.fretlogic.core.score.ScoreHttpException
import com.hujiayucc.fretlogic.core.score.ScoreOutputLimit
import com.hujiayucc.fretlogic.ui.score.ScoreImportDialog
import java.io.File
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class ScoreConversionImportTest {
    @Test fun importsMinorEleventhAtPosition23FromAiReply() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val container = (context.applicationContext as FretLogicApplication).container
        val saved = runBlocking { WorkbenchStore(context).state.first().preferences }
        val symbols = List(22) { "C" } + listOf("F#m11", "D9sus4", "G7(b9,#11)/B")
        val reply = buildJsonObject {
            put("kind", "chords")
            putJsonArray("chords") { symbols.forEach { add(it) } }
        }.toString()
        val converter = ScoreConverter({ ScoreApiConfig("https://example.invalid/v1", "fixture", "fixture") }, pause = {}) { _, _, emit ->
            emit(ScoreStreamDelta(ScoreStreamKind.SCORE, reply)); reply
        }
        val device = UiDevice.getInstance(instrumentation)
        val result = AtomicReference<Progression>()
        val launch = launchScoresActivity(context, instrumentation)
        val activity = launch.activity
        try {
            instrumentation.runOnMainSync {
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                container.applyPreviewPreferences { it.copy(scoreImportMode = ScoreImportMode.TRANSCRIBE) }
                val open = mutableStateOf(true)
                activity.setContent {
                    if (open.value) ScoreImportDialog(container, { open.value = false }, result::set,
                        { error("Unexpected TAB import") }, converter)
                }
            }
            val field = By.clazz("android.widget.EditText")
            var visibleField = device.wait(Until.findObject(field), 1_500)
            repeat(4) {
                if (visibleField == null) {
                    try {
                        scrollVertically(device, context.packageName, Direction.DOWN, 0.65f)
                    } catch (_: StaleObjectException) {
                        return@repeat
                    }
                    visibleField = device.wait(Until.findObject(field), 1_000)
                }
            }
            requireNotNull(visibleField) { "Score source field is not visible" }.text = "C"
            fun click(id: Int) {
                val label = context.getString(id)
                val selector = By.text(label).enabled(true)
                var button = device.wait(Until.findObject(selector), 2_000)
                repeat(5) {
                    if (button == null) {
                        try {
                            scrollVertically(device, context.packageName, Direction.DOWN, 0.65f)
                        } catch (_: StaleObjectException) {
                            return@repeat
                        }
                        button = device.wait(Until.findObject(selector), 1_000)
                    }
                }
                requireNotNull(button) { label }.click()
            }
            click(R.string.ai_review)
            click(R.string.score_import_add)
            instrumentation.waitForIdleSync()
            assertEquals(symbols, requireNotNull(result.get()).bars.map { it.chord.displayName() })
        } finally {
            instrumentation.runOnMainSync { container.applyPreviewPreferences { it.copy(scoreImportMode = saved.scoreImportMode) } }
            launch.close(instrumentation)
        }
    }

    @Test fun sendsSelectedPictureOnSubmitAndImportsReviewedAiScoreAfterRetry() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val container = (context.applicationContext as FretLogicApplication).container
        val original = runBlocking { WorkbenchStore(context).state.first().preferences }
        val device = UiDevice.getInstance(instrumentation)
        val photo = File.createTempFile("ai-score-source", ".png", context.cacheDir)
        val bitmap = Bitmap.createBitmap(360, 200, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.WHITE)
        photo.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        val calls = AtomicInteger()
        val committed = AtomicReference<TablatureScore>()
        val invalidReply = CompletableDeferred<Unit>()
        val finishStream = CompletableDeferred<Unit>()
        val badTab = """{"kind":"tab","systems":[[[[0,7,3]]]]}"""
        val tab = """{"kind":"tab","bpm":75,"systems":[[[[0,2,9,"SLIDE"]]],[[[16,4,5]]]]}"""
        val split = tab.indexOf(",")
        val converter = ScoreConverter({ ScoreApiConfig("https://example.invalid/v1", "test-only", "fixture") }, pause = {}) { _, request, emit ->
            val messages = Json.parseToJsonElement(request).jsonObject.getValue("messages").jsonArray
            val data = messages[1].jsonObject.getValue("content").jsonArray.single().jsonObject
                .getValue("image_url").jsonObject.getValue("url").jsonPrimitive.content
            assertTrue(data.startsWith("data:image/jpeg;base64,"))
            val bytes = Base64.getDecoder().decode(data.substringAfter(','))
            val encoded = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, encoded)
            assertEquals("image/jpeg", encoded.outMimeType)
            assertEquals(360, encoded.outWidth)
            assertEquals(200, encoded.outHeight)
            when (calls.incrementAndGet()) {
                1 -> throw ScoreHttpException(503)
                2 -> {
                    emit(ScoreStreamDelta(ScoreStreamKind.SCORE, badTab))
                    invalidReply.complete(Unit)
                    badTab
                }
                3 -> {
                    emit(com.hujiayucc.fretlogic.core.score.ScoreStreamDelta(
                        com.hujiayucc.fretlogic.core.score.ScoreStreamKind.SCORE, tab.substring(0, split)))
                    throw ScoreOutputLimit(tab.substring(0, split))
                }
                4 -> {
                    assertEquals(tab.substring(0, split), messages[2].jsonObject.getValue("content").jsonPrimitive.content)
                    withTimeout(25_000) { finishStream.await() }
                    emit(ScoreStreamDelta(ScoreStreamKind.SCORE, tab.substring(split)))
                    tab.substring(split)
                }
                else -> error("Unexpected request")
            }
        }
        val action = ActivityResultContracts.GetMultipleContents().createIntent(context, "image/*").action
        val picker = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? =
                if (intent.action == action) Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(Uri.fromFile(photo))) else null
        }
        val launch = launchScoresActivity(context, instrumentation)
        val activity = launch.activity
        instrumentation.addMonitor(picker)
        fun button(id: Int): androidx.test.uiautomator.UiObject2 {
            val selector = By.text(context.getString(id)).enabled(true)
            var found = device.wait(Until.findObject(selector), 2_000)
            repeat(5) {
                if (found == null) {
                    try {
                        scrollVertically(device, context.packageName, Direction.DOWN, 0.65f)
                    } catch (_: StaleObjectException) {
                        return@repeat
                    }
                    found = device.wait(Until.findObject(selector), 1_000)
                }
            }
            if (found == null) {
                val hierarchy = File(context.cacheDir, "score-conversion-ui.xml")
                device.dumpWindowHierarchy(hierarchy)
                error("Missing button ${context.getString(id)}: ${hierarchy.readText().take(5000)}")
            }
            return found
        }
        try {
            instrumentation.runOnMainSync {
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                container.applyPreviewPreferences { it.copy(scoreImportMode = ScoreImportMode.TRANSCRIBE) }
                val open = mutableStateOf(true)
                activity.setContent {
                    if (open.value) ScoreImportDialog(container, { open.value = false },
                        { error("Unexpected chord import") }, committed::set, converter)
                }
            }
            button(R.string.score_import_image).click()
            button(R.string.ai_review)
            assertEquals(0, calls.get())
            button(R.string.ai_review).click()
            runBlocking { withTimeout(10_000) { invalidReply.await() } }
            // Transport errors retry automatically. Invalid notes require a new user submission.
            val retry = button(R.string.ai_review)
            assertEquals(2, calls.get())
            assertNull(committed.get())
            retry.click()
            fun heading(id: Int) = context.getString(R.string.ai_stream_page, 1, 1, context.getString(id))
            assertTrue(device.wait(Until.hasObject(By.text(heading(com.hujiayucc.fretlogic.core.score.R.string.ai_stage_continue))), 10_000))
            assertEquals("The continuation should wait for the test response", 4, calls.get())
            assertNull(committed.get())
            finishStream.complete(Unit)
            val confirm = button(R.string.score_import_add_tab)
            assertNull(committed.get())
            confirm.click()
            instrumentation.waitForIdleSync()
            val result = requireNotNull(committed.get())
            assertEquals(4, calls.get())
            assertEquals(75, result.bpm)
            assertEquals(listOf(1, 2), result.systemEndMeasures)
            assertEquals(listOf(9, 5), result.events.flatMap { it.notes }.map { it.fret })
        } finally {
            finishStream.complete(Unit)
            instrumentation.removeMonitor(picker)
            instrumentation.runOnMainSync { container.applyPreviewPreferences { it.copy(scoreImportMode = original.scoreImportMode) } }
            launch.close(instrumentation)
            photo.delete()
        }
    }
}
