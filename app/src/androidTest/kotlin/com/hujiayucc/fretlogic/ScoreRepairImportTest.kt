package com.hujiayucc.fretlogic

import com.hujiayucc.fretlogic.debug.DebugLaunchConfig
import android.graphics.BitmapFactory
import android.content.Intent
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import com.hujiayucc.fretlogic.core.theory.model.Progression
import com.hujiayucc.fretlogic.data.ScoreImportMode
import com.hujiayucc.fretlogic.data.WorkbenchStore
import com.hujiayucc.fretlogic.ui.score.recognizeScoreBitmapResult
import com.hujiayucc.fretlogic.core.score.ConvertedScore
import com.hujiayucc.fretlogic.core.score.ScoreApiConfig
import com.hujiayucc.fretlogic.core.score.ScoreConverter
import com.hujiayucc.fretlogic.core.score.ScoreStreamDelta
import com.hujiayucc.fretlogic.core.score.ScoreStreamKind
import com.hujiayucc.fretlogic.ui.score.ScoreImportDialog
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class ScoreRepairImportTest {
    @Test fun repairsARealOnDeviceRecognitionDraftWithoutSendingItsPhoto() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val bitmap = instrumentation.context.assets.open("solo_fret_tab.jpg").use(BitmapFactory::decodeStream)
        val source = try {
            requireNotNull(recognizeScoreBitmapResult(instrumentation.targetContext, bitmap).tablature)
        } finally { bitmap.recycle() }
        val converter = ScoreConverter({ ScoreApiConfig("https://example.invalid", "fixture", "fixture") }, pause = {}) { _, body, emit ->
            val user = Json.parseToJsonElement(body).jsonObject.getValue("messages").jsonArray.last().jsonObject
            val data = Json.parseToJsonElement(user.getValue("content").jsonPrimitive.content).jsonObject
            assertEquals(20, data.getValue("measures").jsonArray.size)
            assertEquals("tab", data.getValue("kind").jsonPrimitive.content)
            assertFalse(body.contains("image_url"))
            """{"repairs":[{"index":1,"notes":[[0,1,23,"SLIDE"]]}]}""".let {
                emit(ScoreStreamDelta(ScoreStreamKind.SCORE, it))
                it
            }
        }
        val result = converter.repair(ConvertedScore.Tab(source), emptyList())
        assertEquals(listOf(1), result.changedPositions)
        val repaired = (result.score as ConvertedScore.Tab).preview.score
        assertEquals(source.score.systemEndMeasures, repaired.systemEndMeasures)
        assertEquals(source.score.events.filter { it.measure > 1 }, repaired.events.filter { it.measure > 1 })
        assertEquals(23, repaired.events.first().notes.single().fret)
    }

    @Test fun choosesRepairAfterLocalReviewAndCanUndoBeforeImporting() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val store = WorkbenchStore(context)
        val original = runBlocking { store.state.first().preferences }
        val container = (context.applicationContext as FretLogicApplication).container
        val device = UiDevice.getInstance(instrumentation)
        val result = AtomicReference<Progression>()
        val calls = AtomicInteger()
        val converter = ScoreConverter({ ScoreApiConfig("https://example.invalid", "fixture", "fixture") }, pause = {}) { _, body, emit ->
            val messages = Json.parseToJsonElement(body).jsonObject.getValue("messages").jsonArray
            val payload = messages.last().jsonObject.getValue("content").jsonPrimitive.content
            assertEquals("""{"kind":"chords","chords":["C","G"]}""", payload)
            assertFalse(body.contains("personal lyrics"))
            calls.incrementAndGet()
            """{"repairs":[{"index":2,"chords":["G7"]}]}""".let {
                emit(ScoreStreamDelta(ScoreStreamKind.SCORE, it))
                it
            }
        }
        val scenario = ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(DebugLaunchConfig.EXTRA_TAB, "scores"))
        fun view(selector: BySelector): UiObject2 {
            device.wait(Until.findObject(selector), 2_000)?.let { return it }
            for (direction in listOf(Direction.UP, Direction.DOWN)) {
                repeat(4) {
                    device.findObject(selector)?.let { return it }
                    val scroll = device.findObjects(By.pkg(context.packageName).scrollable(true)).maxByOrNull { it.visibleBounds.height() }
                    if (scroll != null) try {
                        scroll.scroll(direction, 0.8f)
                    } catch (_: StaleObjectException) {
                        // The asynchronous chord preview can replace the scroll node between gestures.
                    }
                }
            }
            return requireNotNull(device.wait(Until.findObject(selector), 3_000)) { "Missing $selector" }
        }
        fun click(id: Int) = view(By.text(context.getString(id)).enabled(true)).click()
        try {
            scenario.onActivity { activity ->
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                container.applyPreviewPreferences { it.copy(scoreImportMode = ScoreImportMode.LOCAL) }
                val open = mutableStateOf(true)
                activity.setContent {
                    if (open.value) ScoreImportDialog(container, { open.value = false }, result::set,
                        { error("Unexpected TAB") }, converter)
                }
            }
            val input = "[C]personal lyrics [G]"
            view(By.clazz("android.widget.EditText")).text = input
            scenario.onActivity { activity ->
                androidx.core.view.WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                    .hide(androidx.core.view.WindowInsetsCompat.Type.ime())
            }
            click(R.string.ai_repair)
            assertEquals(input, view(By.clazz("android.widget.EditText")).text)
            assertEquals(0, calls.get())
            runBlocking { withTimeout(5_000) { store.state.first { it.preferences.scoreImportMode == ScoreImportMode.REPAIR } } }
            click(R.string.ai_repair_review)
            view(By.text(context.getString(R.string.ai_repaired_chords, "2")))
            assertNull(result.get())
            click(R.string.ai_restore_draft)
            assertEquals(input, view(By.clazz("android.widget.EditText")).text)
            click(R.string.ai_repair_review)
            click(R.string.score_import_add)
            instrumentation.waitForIdleSync()
            assertEquals(listOf("C","G7"), result.get()?.bars?.map { it.chord.displayName() })
            assertEquals(2, calls.get())
        } finally {
            runBlocking { store.updatePreferences { it.copy(scoreImportMode = original.scoreImportMode) } }
            scenario.onActivity { container.applyPreviewPreferences { it.copy(scoreImportMode = original.scoreImportMode) } }
            scenario.close()
        }
    }
}
