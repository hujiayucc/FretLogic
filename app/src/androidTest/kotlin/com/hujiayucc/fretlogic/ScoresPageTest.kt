package com.hujiayucc.fretlogic

import com.hujiayucc.fretlogic.workbench.WorkbenchPage
import android.app.Activity
import android.app.Instrumentation
import androidx.activity.result.contract.ActivityResultContracts
import android.net.Uri
import java.io.File
import android.content.Intent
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
    @Test fun emptyScoresPageStartsBlankAndCanAppendMeasures() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val container = (context.applicationContext as FretLogicApplication).container
        val device = UiDevice.getInstance(instrumentation)
        val previousTab = container.session.tablatureScore
        val previousProgression = container.session.scoreProgression
        val previousStartBar = container.session.scoreStartBar
        val previousPage = container.session.page
        instrumentation.runOnMainSync {
            container.audio.stop()
            container.session.tablatureScore = null
            container.session.scoreProgression = null
            container.session.scoreStartBar = null
        }
        var launch: ScoresActivityLaunch? = null
        try {
            val started = launchScoresActivity(context, instrumentation)
            launch = started
            instrumentation.runOnMainSync {
                started.activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            fun description(id: Int, vararg args: Any) = context.getString(id, *args)
            val firstMeasure = By.desc(java.util.regex.Pattern.compile(listOf(
                description(R.string.score_import_tab_measure, 1),
                description(R.string.score_measure_range, 1, 2)
            ).joinToString("|") { java.util.regex.Pattern.quote(it) }))
            assertNotNull(
                "Scores page TAB staff was not ready",
                device.wait(Until.findObject(By.desc(context.getString(R.string.view_tab))), 15_000)
            )
            assertNotNull(
                "First blank measure row was not rendered",
                device.wait(Until.findObject(firstMeasure), 5_000)
            )

            val staff = requireNotNull(device.findObject(By.desc(context.getString(R.string.view_tab))))
            staff.scroll(Direction.DOWN, 0.45f)
            val addMeasureSelector = By.desc(context.getString(R.string.score_add_measure))
            var addMeasure = requireNotNull(device.wait(Until.findObject(addMeasureSelector), 5_000))
            val addMeasureBounds = addMeasure.visibleBounds
            assertTrue(
                "Add Measure button tap was not injected",
                device.click(addMeasureBounds.centerX(), addMeasureBounds.top + 8)
            )
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync { assertEquals(2, container.session.tablatureScore?.measureCount) }
        } finally {
            instrumentation.runOnMainSync {
                container.audio.stop()
                container.session.tablatureScore = previousTab
                container.session.scoreProgression = previousProgression
                container.session.scoreStartBar = previousStartBar
                container.session.page = previousPage
            }
            launch?.close(instrumentation)
        }
    }

    @Test fun importedPhotoShowsSuccessiveSystemsDownTheScoresPage() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val container = (context.applicationContext as FretLogicApplication).container
        val saved = runBlocking { WorkbenchStore(context).state.first().preferences }
        val device = UiDevice.getInstance(instrumentation)
        val photo = File.createTempFile("tab-rows", ".jpg", context.cacheDir)
        val pickerAction = ActivityResultContracts.GetMultipleContents().createIntent(context, "image/*").action
        val picker = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? =
                if (intent.action == pickerAction) Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(Uri.fromFile(photo)))
                else null
        }
        val launch = launchScoresActivity(context, instrumentation)
        val activity = launch.activity
        fun click(id: Int) {
            val selector = By.text(context.getString(id)).enabled(true)
            var button = device.wait(Until.findObject(selector), 2_000)
            repeat(8) {
                if (button == null) {
                    scrollVertically(device, context.packageName, Direction.DOWN, 0.7f)
                    button = device.wait(Until.findObject(selector), 1_000)
                }
            }
            requireNotNull(button) { "Missing button ${context.getString(id)}" }.click()
        }
        try {
            instrumentation.context.assets.open("solo_fret_tab.jpg").use { source ->
                photo.outputStream().use { source.copyTo(it) }
            }
            instrumentation.addMonitor(picker)
            instrumentation.runOnMainSync {
                activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                container.applyPreviewPreferences { it.copy(scoreImportMode = ScoreImportMode.LOCAL) }
            }
            click(R.string.score_import_title)
            click(R.string.score_import_image)
            click(R.string.score_import_add_tab)
            assertEquals(20, container.session.tablatureScore?.measureCount)
            assertEquals(2, container.session.tablatureScore?.systemEndMeasures?.first())

            requireNotNull(device.wait(Until.findObject(By.desc(context.getString(R.string.view_tab))), 10_000)) {
                "TAB staff is missing"
            }
            fun rowSelector(start: Int, end: Int) = By.desc(java.util.regex.Pattern.compile(listOf(
                context.getString(R.string.score_import_tab_measure, start),
                context.getString(R.string.score_measure_range, start, end)
            ).joinToString("|") { java.util.regex.Pattern.quote(it) }))
            val firstSelector = rowSelector(1, 2)
            assertNotNull("First printed system is initially visible", device.wait(Until.findObject(firstSelector), 8_000))
            val nextSelector = rowSelector(3, 4)
            var nextRow = device.findObject(nextSelector)
            repeat(8) { attempt ->
                if (nextRow == null) {
                    assertTrue(
                        "TAB staff did not accept a downward scroll on attempt ${attempt + 1}",
                        scrollVertically(device, context.packageName, Direction.DOWN, 0.65f)
                    )
                    nextRow = device.wait(Until.findObject(nextSelector), 1_000)
                }
            }
            assertTrue("Scrolling reveals the next printed system", nextRow != null)
            assertEquals(20, container.session.tablatureScore?.measureCount)
        } finally {
            instrumentation.removeMonitor(picker)
            instrumentation.runOnMainSync { container.applyPreviewPreferences { it.copy(scoreImportMode = saved.scoreImportMode) } }
            photo.delete()
            launch.close(instrumentation)
        }
    }

    @Test fun localTextImportLeavesTheLabProgressionIntact() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val store = WorkbenchStore(context)
        val saved = runBlocking { store.state.first().preferences }
        val container = (context.applicationContext as FretLogicApplication).container
        val device = UiDevice.getInstance(instrumentation)
        val previousScore = container.session.tablatureScore
        val previousScoreProgression = container.session.scoreProgression
        val previousStartBar = container.session.scoreStartBar
        val launch = launchScoresActivity(context, instrumentation, tab = "lab")
        fun labeled(id: Int) = requireNotNull(device.wait(Until.findObject(By.text(context.getString(id)).enabled(true)), 12_000)) {
            "Missing enabled control ${context.getString(id)}"
        }
        try {
            instrumentation.runOnMainSync {
                launch.activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            labeled(R.string.tab_scores).click()
            labeled(R.string.score_import_title).click()
            val original = container.session.progression
            instrumentation.runOnMainSync {
                container.applyPreviewPreferences { it.copy(scoreImportMode = ScoreImportMode.LOCAL) }
            }
            val field = By.clazz("android.widget.EditText")
            val edit = device.wait(Until.findObject(field), 1500)
                ?: run {
                    repeat(8) { if (device.findObject(field) == null) scrollVertically(device, context.packageName, Direction.DOWN, 0.7f) }
                    requireNotNull(device.findObject(field))
                }
            val symbols = List(22) { "C" } + listOf("F#m11", "D9sus4", "G7(b9,#11)/B")
            edit.text = symbols.joinToString(" | ")
            instrumentation.runOnMainSync {
                androidx.core.view.WindowCompat.getInsetsController(launch.activity.window, launch.activity.window.decorView)
                    .hide(androidx.core.view.WindowInsetsCompat.Type.ime())
            }
            labeled(R.string.score_import_add).click()
            labeled(R.string.scores_edit_in_lab)
            instrumentation.runOnMainSync {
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
            instrumentation.runOnMainSync {
                container.applyPreviewPreferences { it.copy(scoreImportMode = saved.scoreImportMode) }
                container.session.tablatureScore = previousScore
                container.session.scoreProgression = previousScoreProgression
                container.session.scoreStartBar = previousStartBar
            }
            launch.close(instrumentation)
        }
    }
}
