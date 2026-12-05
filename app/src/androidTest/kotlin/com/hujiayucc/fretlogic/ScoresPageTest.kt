package com.hujiayucc.fretlogic

import com.hujiayucc.fretlogic.debug.DebugLaunchConfig
import com.hujiayucc.fretlogic.workbench.WorkbenchPage
import android.app.Activity
import android.app.Instrumentation
import androidx.activity.result.contract.ActivityResultContracts
import android.net.Uri
import java.io.File
import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.hujiayucc.fretlogic.data.ScoreImportMode
import com.hujiayucc.fretlogic.data.WorkbenchStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ScoresPageTest {
    @Test fun emptyScoresPageStartsBlankAndCanAppendAndEditMeasuresInline() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val container = (context.applicationContext as FretLogicApplication).container
        val device = UiDevice.getInstance(instrumentation)
        val previousTab = container.session.tablatureScore
        val previousProgression = container.session.scoreProgression
        val previousStartBar = container.session.scoreStartBar
        val previousPage = container.session.page
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(DebugLaunchConfig.EXTRA_TAB, "scores")
        }
        val scenario = ActivityScenario.launch<MainActivity>(intent)
        try {
            scenario.onActivity {
                it.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                container.audio.stop()
                container.session.tablatureScore = null
                container.session.scoreProgression = null
                container.session.scoreStartBar = null
            }
            fun description(id: Int, vararg args: Any) = context.getString(id, *args)
            val firstMeasure = By.desc(description(R.string.score_import_tab_measure, 1))
            assertNotNull(device.wait(Until.findObject(firstMeasure), 5_000))

            requireNotNull(device.wait(
                Until.findObject(By.desc(context.getString(R.string.score_add_measure))), 5_000
            )).click()
            val secondMeasure = By.desc(description(R.string.score_import_tab_measure, 2))
            assertNotNull(device.wait(Until.findObject(secondMeasure), 5_000))
            scenario.onActivity { assertEquals(2, container.session.tablatureScore?.measureCount) }

            val firstMeasureObject = requireNotNull(device.wait(Until.findObject(firstMeasure), 5_000))
            val firstMeasureBounds = firstMeasureObject.visibleBounds
            val stringOffset = (27f * context.resources.displayMetrics.density).toInt()
            device.click(firstMeasureBounds.centerX(), firstMeasureBounds.top + stringOffset)
            requireNotNull(device.wait(
                Until.findObject(By.desc(context.getString(R.string.score_cell_input_fret))), 5_000
            )).setText("0")
            device.click((device.displayWidth * 0.91f).toInt(), (device.displayHeight * 0.902f).toInt())
            scenario.onActivity {
                val score = requireNotNull(container.session.tablatureScore)
                assertEquals(2, score.measureCount)
                assertTrue(score.events.any { event -> event.measure == 1 && event.notes.isNotEmpty() })
            }
        } finally {
            scenario.onActivity {
                container.audio.stop()
                container.session.tablatureScore = previousTab
                container.session.scoreProgression = previousProgression
                container.session.scoreStartBar = previousStartBar
                container.session.page = previousPage
            }
            scenario.close()
        }
    }

    @Test fun importedPhotoShowsSuccessiveSystemsDownTheScoresPage() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val container = (context.applicationContext as FretLogicApplication).container
        val saved = runBlocking { WorkbenchStore(context).state.first().preferences }
        val device = UiDevice.getInstance(instrumentation)
        val photo = File.createTempFile("tab-rows", ".jpg", context.cacheDir)
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(DebugLaunchConfig.EXTRA_TAB, "scores")
        }
        val scenario = ActivityScenario.launch<MainActivity>(intent)
        val pickerAction = ActivityResultContracts.GetMultipleContents().createIntent(context, "image/*").action
        val picker = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? =
                if (intent.action == pickerAction) Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(Uri.fromFile(photo)))
                else null
        }
        instrumentation.addMonitor(picker)
        try {
            instrumentation.context.assets.open("solo_fret_tab.jpg").use { source ->
                photo.outputStream().use { source.copyTo(it) }
            }
            fun click(id: Int) {
                val label = context.getString(id)
                requireNotNull(device.wait(Until.findObject(By.text(label).enabled(true)), 15_000)) { "Missing button $label" }.click()
            }
            scenario.onActivity {
                it.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                container.applyPreviewPreferences { prefs -> prefs.copy(scoreImportMode = ScoreImportMode.LOCAL) }
            }
            click(R.string.score_import_title)
            click(R.string.score_import_image)
            click(R.string.score_import_add_tab)
            scenario.onActivity {
                val score = requireNotNull(container.session.tablatureScore)
                assertEquals(20, score.measureCount)
                assertEquals(2, score.systemEndMeasures.first())
            }
            // A narrow viewport may split a printed system into two single-measure rows.
            fun row(start: Int, end: Int) = By.desc(java.util.regex.Pattern.compile(listOf(
                context.getString(R.string.score_import_tab_measure, start),
                context.getString(R.string.score_measure_range, start, end)
            ).joinToString("|") { java.util.regex.Pattern.quote(it) }))
            val first = requireNotNull(device.wait(Until.findObject(row(1, 2)), 5_000)).visibleBounds
            val next = requireNotNull(device.wait(Until.findObject(row(3, 4)), 5_000)).visibleBounds
            assertEquals(first.left, next.left)
            assertTrue(next.top >= first.bottom)
            val x = next.centerX()
            device.swipe(x, next.bottom, x, first.top, 20)
            assertTrue(device.wait(Until.gone(row(1, 2)), 5_000))
        } finally {
            instrumentation.removeMonitor(picker)
            scenario.onActivity { container.applyPreviewPreferences { it.copy(scoreImportMode = saved.scoreImportMode) } }
            photo.delete()
            scenario.close()
        }
    }

    @Test fun localTextImportLeavesTheLabProgressionIntact() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val store = WorkbenchStore(context)
        val saved = runBlocking { store.state.first().preferences }
        val container = (context.applicationContext as FretLogicApplication).container
        val device = UiDevice.getInstance(instrumentation)
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(DebugLaunchConfig.EXTRA_TAB, "lab")
        }
        fun labeled(id: Int) = requireNotNull(device.wait(Until.findObject(By.text(context.getString(id)).enabled(true)), 12_000)) {
            "Missing enabled control ${context.getString(id)}"
        }
        val scenario = ActivityScenario.launch<MainActivity>(intent)
        try {
            scenario.onActivity { it.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            labeled(R.string.tab_scores).click()
            labeled(R.string.score_import_title).click()
            val original = container.session.progression
            scenario.onActivity { container.applyPreviewPreferences { it.copy(scoreImportMode = ScoreImportMode.LOCAL) } }
            val field = By.clazz("android.widget.EditText")
            val edit = device.wait(Until.findObject(field), 1500)
                ?: requireNotNull(device.findObject(By.scrollable(true))?.scrollUntil(Direction.DOWN, Until.findObject(field)))
            val symbols = List(22) { "C" } + listOf("F#m11", "D9sus4", "G7(b9,#11)/B")
            edit.text = symbols.joinToString(" | ")
            scenario.onActivity { activity ->
                androidx.core.view.WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                    .hide(androidx.core.view.WindowInsetsCompat.Type.ime())
            }
            labeled(R.string.score_import_add).click()
            labeled(R.string.scores_edit_in_lab)
            scenario.onActivity {
                assertEquals(WorkbenchPage.SCORES, container.session.page)
                assertEquals(original, container.session.progression)
                assertEquals(symbols, container.session.scoreProgression?.bars?.map { it.chord.displayName() })
            }
            labeled(R.string.label_play).click()
            labeled(R.string.label_stop).click()
            val after = runBlocking { store.state.first().preferences }
            assertEquals(saved.theme, after.theme)
            assertEquals(saved.language, after.language)
        } finally {
            scenario.onActivity { container.applyPreviewPreferences { it.copy(scoreImportMode = saved.scoreImportMode) } }
            scenario.close()
        }
    }
}
