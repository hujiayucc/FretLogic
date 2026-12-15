package com.hujiayucc.fretlogic

import com.hujiayucc.fretlogic.workbench.WorkbenchPage
import com.hujiayucc.fretlogic.application.AppContainer
import android.app.LocaleManager
import android.app.Activity
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.compose.setContent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import androidx.test.uiautomator.StaleObjectException
import com.hujiayucc.fretlogic.core.theory.codec.FretLogicBackupCodec
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.model.ScaleMode
import com.hujiayucc.fretlogic.core.theory.model.VoiceLeadingProfile
import com.hujiayucc.fretlogic.data.AppLanguage
import com.hujiayucc.fretlogic.data.BottomNavigationAppearance
import com.hujiayucc.fretlogic.data.BottomNavigationStyle
import com.hujiayucc.fretlogic.data.ScoreImportMode
import com.hujiayucc.fretlogic.data.WorkbenchStore
import com.hujiayucc.fretlogic.data.WorkbenchPreferences
import com.hujiayucc.fretlogic.ui.settings.BackupDialog
import java.util.UUID
import java.util.regex.Pattern
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WorkbenchUiTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val device get() = UiDevice.getInstance(instrumentation)
    private lateinit var container: AppContainer
    @Volatile private var activity: MainActivity? = null
    private val lifecycle = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(value: Activity) { activity = value as? MainActivity ?: activity }
        override fun onActivityDestroyed(value: Activity) { if (activity === value) activity = null }
        override fun onActivityCreated(value: Activity, state: Bundle?) = Unit
        override fun onActivityStarted(value: Activity) = Unit
        override fun onActivityPaused(value: Activity) = Unit
        override fun onActivityStopped(value: Activity) = Unit
        override fun onActivitySaveInstanceState(value: Activity, state: Bundle) = Unit
    }
    private var originalLocales: LocaleList? = null

    @Before
    fun launch() {
        if (Build.VERSION.SDK_INT >= 33) {
            val manager = context.getSystemService(LocaleManager::class.java)
            originalLocales = manager.applicationLocales
        }
        val application = context.applicationContext as FretLogicApplication
        container = application.container
        application.registerActivityLifecycleCallbacks(lifecycle)
        instrumentation.runOnMainSync {
            container.appliedDebugConfig = null
            container.audio.stop()
        }
        start("--es debug_tab explorer --es debug_view diagram --es debug_chord C --es debug_key C_MAJOR --ei debug_capo 0")
        view(By.desc(label(R.string.view_diagram) + " C"))
    }

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
            .bufferedReader().use { it.readText() }

    private fun start(extras: String) {
        val result = shell("am start -W --activity-clear-top --activity-single-top -n ${context.packageName}/.MainActivity " +
            "$testDisplayArgs --es debug_tuning standard $extras")
        assertTrue(result, result.contains("Status: ok"))
    }

    @After
    fun restoreLanguage() {
        if (::container.isInitialized) {
            (context.applicationContext as Application).unregisterActivityLifecycleCallbacks(lifecycle)
        }
        if (Build.VERSION.SDK_INT >= 33) originalLocales?.let { locales ->
            instrumentation.runOnMainSync { context.getSystemService(LocaleManager::class.java).applicationLocales = locales }
        }
    }

    private fun view(selector: BySelector): UiObject2 =
        requireNotNull(device.wait(Until.findObject(selector), 8_000)) { "Missing view $selector" }

    private fun label(id: Int, vararg args: Any) = context.getString(id, *args)

    private fun click(text: String) = view(By.text(text)).click()

    private fun showBackupDialog() {
        val host = checkNotNull(activity)
        instrumentation.runOnMainSync {
            host.setContent {
                DefaultTestTheme {
                    BackupDialog(container) {}
                }
            }
        }
        view(By.text(label(R.string.label_copy)))
    }

    private fun restoreWorkbenchAfterDirectDialog() {
        device.findObject(By.text(label(R.string.label_close)))?.click()
        val previousActivity = checkNotNull(activity)
        instrumentation.runOnMainSync { previousActivity.recreate() }
        val deadline = SystemClock.uptimeMillis() + 8_000
        while ((activity == null || activity === previousActivity) && SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(50)
        }
        assertTrue(activity != null && activity !== previousActivity)
        view(By.desc(label(R.string.view_diagram) + " C"))
    }

    private fun clickPicker(selector: BySelector) {
        repeat(3) {
            try {
                view(selector).click()
                return
            } catch (_: StaleObjectException) {
                SystemClock.sleep(250)
            }
        }
        view(selector).click()
    }

    private fun scrollTo(text: String, horizontal: Boolean = false) = scrollTo(By.text(text), horizontal)

    private fun scrollTo(selector: androidx.test.uiautomator.BySelector, horizontal: Boolean = false) {
        if (device.wait(Until.hasObject(selector), 700)) return
        val width = device.displayWidth
        val height = device.displayHeight
        repeat(4) {
            if (horizontal) device.swipe(width * 8 / 10, height * 8 / 10, width / 6, height * 8 / 10, 20)
            else device.swipe(width / 2, height * 8 / 10, width / 2, height / 3, 20)
            if (device.wait(Until.hasObject(selector), 400)) return
        }
        view(selector)
    }

    private fun scrollToTextContaining(text: String) {
        val selector = By.textContains(text)
        if (device.wait(Until.hasObject(selector), 700)) return
        val width = device.displayWidth
        val height = device.displayHeight
        repeat(4) {
            device.swipe(width / 2, height * 8 / 10, width / 2, height / 3, 20)
            if (device.wait(Until.hasObject(selector), 400)) return
        }
        view(selector)
    }

    @Test
    fun fivePagesExposeTheirPrimaryControls() {
        click(label(R.string.view_fretboard))
        view(By.desc(label(R.string.view_fretboard) + " C"))
        click(label(R.string.tab_harmony))
        view(By.descStartsWith(label(R.string.label_fifths)))
        click(label(R.string.tab_transpose))
        view(By.text(label(R.string.label_template)))
        click(label(R.string.tab_lab))
        view(By.desc(label(R.string.view_tab)))
        assertTrue(view(By.text(label(R.string.label_play))).isEnabled)
        click(label(R.string.tab_scores))
        view(By.text(label(R.string.score_import_title)))
    }

    @Test
    fun toolbarAndExplorerKeepTheFullChordInSync() {
        val alternative = view(By.textStartsWith(label(R.string.label_position, 2)))
        alternative.click()
        instrumentation.runOnMainSync { assertTrue(container.session.selectedVoicingFrets != null) }

        clickPicker(By.desc(label(R.string.label_type_chord) + " C"))
        clickPicker(By.text("G"))
        view(By.desc(label(R.string.view_diagram) + " G"))
        view(By.desc(label(R.string.label_type_chord) + " G"))
        instrumentation.runOnMainSync { assertEquals(null, container.session.selectedVoicingFrets) }

        clickPicker(By.text(label(R.string.view_fretboard)))
        view(By.desc(label(R.string.view_fretboard) + " G"))
        clickPicker(By.desc(label(R.string.label_type_chord) + " G"))
        clickPicker(By.text("D"))
        view(By.desc(label(R.string.view_fretboard) + " D"))
        view(By.desc(label(R.string.label_type_chord) + " D"))

        clickPicker(By.text(label(R.string.view_diagram)))
        view(By.desc(label(R.string.view_diagram) + " D"))
        clickPicker(By.text("E"))
        view(By.desc(label(R.string.view_diagram) + " E"))
        view(By.desc(label(R.string.label_type_chord) + " E"))
        clickPicker(By.text("m"))
        view(By.desc(label(R.string.view_diagram) + " Em"))
        view(By.desc(label(R.string.label_type_chord) + " Em"))

        clickPicker(By.desc(label(R.string.label_type_chord) + " Em"))
        clickPicker(By.text("A"))
        view(By.desc(label(R.string.view_diagram) + " Am"))
        view(By.desc(label(R.string.label_type_chord) + " Am"))
    }

    @Test
    fun bottomNavigationStylesSwitchAndPersist() {
        val store = WorkbenchStore(context)
        val original = runBlocking { store.state.first().preferences.bottomNavigationStyle }
        try {
            runBlocking { store.updatePreferences { it.copy(bottomNavigationStyle = BottomNavigationStyle.FIXED) } }
            instrumentation.runOnMainSync {
                container.applyPreviewPreferences { it.copy(bottomNavigationStyle = BottomNavigationStyle.FIXED) }
            }
            val fixed = view(By.text(label(R.string.tab_chords))).visibleCenter
            val fixedEnd = view(By.text(label(R.string.tab_lab))).visibleCenter
            val fixedNavigationTop = view(By.text(label(R.string.tab_chords))).visibleBounds.top
            scrollTo("maj7")
            val fixedLastQuality = view(By.text("maj7"))
            assertTrue(fixedLastQuality.visibleBounds.bottom < fixedNavigationTop)
            val fixedViewport = view(By.clazz("android.widget.ScrollView")
                .hasDescendant(By.desc(label(R.string.view_diagram) + " C"))).visibleBounds
            device.swipe(
                fixedViewport.centerX(), fixedViewport.top + fixedViewport.height() * 3 / 4,
                fixedViewport.centerX(), fixedViewport.top + fixedViewport.height() / 3, 24
            )
            assertEquals("Fixed navigation should remain visible while scrolling", fixed, view(By.text(label(R.string.tab_chords))).visibleCenter)
            assertEquals("Fixed navigation should remain usable while scrolling", fixedEnd, view(By.text(label(R.string.tab_lab))).visibleCenter)
            click(label(R.string.tab_lab))
            view(By.desc(label(R.string.view_tab)))
            click(label(R.string.tab_chords))
            view(By.desc(label(R.string.view_diagram) + " C"))

            view(By.desc(label(R.string.label_settings))).click()
            clickPicker(By.text(label(R.string.navigation_fixed)))
            clickPicker(By.text(label(R.string.navigation_floating)))
            awaitNavigationStyle(store, BottomNavigationStyle.FLOATING)
            device.pressBack()
            val floating = view(By.text(label(R.string.tab_chords))).visibleCenter
            val floatingEnd = view(By.text(label(R.string.tab_lab))).visibleCenter
            assertEquals("Fixed and floating navigation should stay horizontally aligned", fixed.x, floating.x)
            assertTrue("Floating navigation should sit above fixed navigation", floating.y < fixed.y)
            assertEquals("Fixed and floating navigation should remain horizontally aligned", fixedEnd.x, floatingEnd.x)
            assertTrue("Floating navigation should sit above fixed navigation", floatingEnd.y < fixedEnd.y)
            val floatingViewport = view(By.clazz("android.widget.ScrollView")
                .hasDescendant(By.desc(label(R.string.view_diagram) + " C"))).visibleBounds
            assertTrue(floatingViewport.bottom > floating.y)

            scrollTo(label(R.string.label_arpeggio))
            val arpeggio = view(By.text(label(R.string.label_arpeggio)))
            val clearance = (48 * context.resources.displayMetrics.density).roundToInt()
            assertTrue(arpeggio.visibleBounds.bottom < floating.y - clearance)
            arpeggio.click()
            if (!device.hasObject(By.text(label(R.string.tab_chords)))) {
                val x = floatingViewport.centerX()
                val upper = floatingViewport.top + floatingViewport.height() / 3
                val lower = floatingViewport.top + floatingViewport.height() * 2 / 3
                device.swipe(x, upper, x, lower, 24)
            }
            click(label(R.string.tab_harmony))
            view(By.descStartsWith(label(R.string.label_fifths)))

            view(By.desc(label(R.string.label_settings))).click()
            clickPicker(By.text(label(R.string.navigation_floating)))
            clickPicker(By.text(label(R.string.navigation_compact)))
            awaitNavigationStyle(store, BottomNavigationStyle.COMPACT)
            device.pressBack()
            val current = checkNotNull(activity)
            instrumentation.runOnMainSync { current.recreate() }
            val deadline = SystemClock.uptimeMillis() + 5000
            while ((activity == null || activity === current) && SystemClock.uptimeMillis() < deadline) {
                SystemClock.sleep(50)
            }
            assertTrue(activity != null && activity !== current)
            view(By.descStartsWith(label(R.string.label_fifths)))
            val compact = view(By.text(label(R.string.tab_chords))).visibleCenter
            assertTrue(compact.y < fixed.y)
            assertEquals("Navigation styles should keep tabs horizontally aligned", floating.x, compact.x)
            click(label(R.string.tab_transpose))
            view(By.text(label(R.string.label_template)))
            click(label(R.string.tab_lab))
            view(By.desc(label(R.string.view_tab)))
            click(label(R.string.tab_chords))
            view(By.desc(label(R.string.view_diagram) + " C"))

            view(By.desc(label(R.string.label_settings))).click()
            clickPicker(By.text(label(R.string.navigation_compact)))
            clickPicker(By.text(label(R.string.navigation_fixed)))
            awaitNavigationStyle(store, BottomNavigationStyle.FIXED)
            device.pressBack()
            assertTrue(device.wait(Until.gone(By.text(label(R.string.label_bottom_navigation))), 5000))
            assertEquals(fixed, view(By.text(label(R.string.tab_chords))).visibleCenter)
        } finally {
            runBlocking { store.updatePreferences { it.copy(bottomNavigationStyle = original) } }
            instrumentation.runOnMainSync {
                container.applyPreviewPreferences { it.copy(bottomNavigationStyle = original) }
            }
        }
    }

    @Test
    fun floatingNavigationFollowsVerticalSwipesOnLongPages() {
        val previousStyle = container.preferences.bottomNavigationStyle
        instrumentation.runOnMainSync {
            container.applyPreviewPreferences { it.copy(bottomNavigationStyle = BottomNavigationStyle.FLOATING) }
        }
        try {
            val chordsTab = By.text(label(R.string.tab_chords))
            val shown = view(chordsTab).visibleCenter
            clickPicker(By.text(label(R.string.tab_harmony)))
            val viewport = view(By.clazz("android.widget.ScrollView")
                .hasDescendant(By.descStartsWith(label(R.string.label_fifths)))).visibleBounds
            val edge = viewport.left + viewport.width() / 8
            val lower = viewport.top + viewport.height() * 3 / 4
            val upper = viewport.top + viewport.height() / 3
            val density = context.resources.displayMetrics.density
            val partial = lower - (20 * density).roundToInt()
            val reversed = partial + (6 * density).roundToInt()
            val downTime = SystemClock.uptimeMillis()
            fun touch(action: Int, y: Int) {
                val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, edge.toFloat(), y.toFloat(), 0)
                try {
                    event.source = InputDevice.SOURCE_TOUCHSCREEN
                    assertTrue(instrumentation.uiAutomation.injectInputEvent(event, true))
                } finally {
                    event.recycle()
                }
            }
            touch(MotionEvent.ACTION_DOWN, lower)
            try {
                touch(MotionEvent.ACTION_MOVE, partial)
                val partlyHidden = view(chordsTab).visibleCenter.y
                assertTrue("The bar should follow an upward drag before release", partlyHidden > shown.y)
                touch(MotionEvent.ACTION_MOVE, reversed)
                val partlyRevealed = view(chordsTab).visibleCenter.y
                assertTrue("The bar should follow a reversal before release", partlyRevealed in shown.y until partlyHidden)
                touch(MotionEvent.ACTION_MOVE, upper)
            } finally {
                touch(MotionEvent.ACTION_UP, upper)
            }
            assertTrue("Floating navigation should hide on an upward swipe", device.wait(Until.gone(chordsTab), 5000))
            device.swipe(edge, upper, edge, lower, 36)
            assertEquals(shown, view(chordsTab).visibleCenter)
            clickPicker(chordsTab)
            view(By.desc(label(R.string.view_diagram) + " C"))
            start("--es debug_view fretboard --es debug_chord C --ei debug_capo 0")
            val board = view(By.desc(label(R.string.view_fretboard) + " C")).visibleBounds
            device.swipe(board.right - board.width() / 5, board.centerY(), board.left + board.width() / 5, board.centerY(), 30)
            assertEquals(shown, view(chordsTab).visibleCenter)

            clickPicker(By.text(label(R.string.tab_transpose)))
            clickPicker(By.text(label(R.string.preset_pop_axis)))
            clickPicker(By.text(label(R.string.label_custom_formula)))
            val formula = By.clazz("android.widget.EditText")
            view(formula).text = "I"
            clickPicker(By.text(label(R.string.label_apply)).enabled(true))
            assertTrue(device.wait(Until.gone(formula), 5000))
            val shortViewport = view(By.clazz("android.widget.ScrollView")
                .hasDescendant(By.textStartsWith(label(R.string.label_capo_options)))).visibleBounds
            device.swipe(
                shortViewport.centerX(), shortViewport.top + shortViewport.height() * 3 / 4,
                shortViewport.centerX(), shortViewport.top + shortViewport.height() / 3, 30
            )
            assertEquals("A short page should keep its navigation visible", shown, view(chordsTab).visibleCenter)
        } finally {
            instrumentation.runOnMainSync {
                container.applyPreviewPreferences { it.copy(bottomNavigationStyle = previousStyle) }
            }
        }
    }

    private fun awaitNavigationStyle(store: WorkbenchStore, style: BottomNavigationStyle) {
        runBlocking { withTimeout(5000) { store.state.first { it.preferences.bottomNavigationStyle == style } } }
    }

    @Test
    fun scoreImportReviewsChordTextBeforeAddingItAndOpensTechniqueDemos() {
        val previousMode = container.preferences.scoreImportMode
        try {
            instrumentation.runOnMainSync {
                container.applyPreviewPreferences { it.copy(scoreImportMode = ScoreImportMode.LOCAL) }
            }
            click(label(R.string.tab_scores))
            click(label(R.string.score_import_title))
            val draft = view(By.clazz("android.widget.EditText"))
            draft.text = "C | G7 | Am | F"
            scrollToTextContaining(label(R.string.score_import_preview, 4, 0))
            click(label(R.string.score_import_add))
            click(label(R.string.scores_edit_in_lab))
            view(By.desc(label(R.string.view_tab)))
            instrumentation.runOnMainSync {
                assertEquals(listOf("C", "G7", "Am", "F"), container.session.progression.bars.map { it.chord.displayName() })
            }
            click(label(R.string.techniques_title))
            view(By.text(label(R.string.technique_strum_down))).click()
            view(By.text(label(R.string.technique_strum_up)))
            view(By.text(label(R.string.technique_arpeggio)))
            view(By.text(label(R.string.technique_pinch)))
            scrollTo(label(R.string.label_done))
            click(label(R.string.label_done))
        } finally {
            instrumentation.runOnMainSync {
                container.applyPreviewPreferences { it.copy(scoreImportMode = previousMode) }
            }
        }
    }

    @Test
    fun barEditorPreservesDraftAcrossRecreationAndAcceptsRomanNumeral() {
        var size = 0
        instrumentation.runOnMainSync { size = container.session.progression.bars.size }
        click(label(R.string.tab_lab))
        view(By.desc(label(R.string.view_tab)))
        scrollTo(label(R.string.label_add_bar))
        click(label(R.string.label_add_bar))
        view(By.clazz("android.widget.EditText")).text = "V7"
        val before = checkNotNull(activity)
        instrumentation.runOnMainSync { before.recreate() }
        val timeout = android.os.SystemClock.uptimeMillis() + 8000
        while ((activity == null || activity === before) && android.os.SystemClock.uptimeMillis() < timeout) {
            android.os.SystemClock.sleep(50)
        }
        assertTrue(activity != null && activity !== before)
        assertEquals("V7", view(By.clazz("android.widget.EditText")).text)
        click(label(R.string.label_apply))
        assertTrue(device.wait(Until.gone(By.text(label(R.string.label_apply))), 5_000))
        instrumentation.runOnMainSync {
            assertEquals(size + 1, container.session.progression.bars.size)
            assertEquals("G7", container.session.progression.bars.last().chord.displayName())
        }
    }

    @Test
    fun clipboardBackupRoundTripsThroughMergeAndLocalStore() {
        val original = container.library
        val marker = "F#maj9"
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val priorClipboard = clipboard.primaryClip
        try {
            val raw = FretLogicBackupCodec.encode(original.copy(
                favoriteChords = (original.favoriteChords + marker).distinct()
            ))
            showBackupDialog()
            instrumentation.runOnMainSync {
                clipboard.setPrimaryClip(ClipData.newPlainText("Invalid backup", "{"))
            }
            scrollTo(label(R.string.label_paste))
            click(label(R.string.label_paste))
            view(By.text(label(R.string.label_invalid_backup)))
            instrumentation.runOnMainSync { clipboard.setPrimaryClip(ClipData.newPlainText("Test backup", raw)) }
            scrollTo(label(R.string.label_paste))
            click(label(R.string.label_paste))
            click(label(R.string.label_merge))
            view(By.text(label(R.string.label_done)))
            instrumentation.runOnMainSync {
                assertTrue(marker in container.library.favoriteChords)
                assertTrue(marker in FretLogicBackupCodec.decode(container.exportBackup()).getOrThrow().favoriteChords)
            }
        } finally {
            runBlocking { withContext(Dispatchers.Main) { container.importBackup(original, true) } }
            instrumentation.runOnMainSync {
                if (priorClipboard != null) clipboard.setPrimaryClip(priorClipboard)
                else if (Build.VERSION.SDK_INT >= 28) clipboard.clearPrimaryClip()
            }
            restoreWorkbenchAfterDirectDialog()
        }
    }

    @Test
    fun activityRecreationKeepsProgressionAndActivePlayback() {
        val oldLoop = container.preferences.loop
        try {
            instrumentation.runOnMainSync { container.applyPreviewPreferences { it.copy(loop = true) } }
            click(label(R.string.tab_lab))
            view(By.desc(label(R.string.view_tab)))
            view(By.text(label(R.string.label_play)).enabled(true)).click()
            view(By.text(label(R.string.label_stop)))
            val before = container.session.progression
            val host = checkNotNull(activity)
            instrumentation.runOnMainSync { host.recreate() }
            assertTrue(device.wait(Until.hasObject(By.text(label(R.string.label_stop))), 5_000))
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync {
                assertTrue(activity !== host)
                assertTrue(container.audio.isPlaying.value)
                assertEquals(before, container.session.progression)
            }
        } finally {
            instrumentation.runOnMainSync {
                container.audio.stop()
                container.applyPreviewPreferences { it.copy(loop = oldLoop) }
            }
        }
    }

    @Test
    fun firstRunSavesSettingsAfterTermsAndKeepsReferencesAvailable() {
        val store = WorkbenchStore(context)
        val original = runBlocking { store.state.first().preferences }
        val normalLaunch = "am start -W --activity-clear-top --activity-single-top -n ${context.packageName}/.MainActivity"
        val defaults = WorkbenchPreferences()
        try {
            val resetIntroduction: (WorkbenchPreferences) -> WorkbenchPreferences = {
                it.copy(
                    completedIntroduction = false,
                    theme = defaults.theme,
                    darkMode = defaults.darkMode,
                    bottomNavigationStyle = BottomNavigationStyle.FIXED,
                    bottomNavigationAppearance = BottomNavigationAppearance.DEFAULT,
                    language = AppLanguage.SYSTEM
                )
            }
            runBlocking { store.updatePreferences(resetIntroduction) }
            instrumentation.runOnMainSync {
                container.applyPreviewPreferences {
                    resetIntroduction(it)
                }
            }
            assertTrue(shell(normalLaunch).contains("Status: ok"))
            view(By.text(label(R.string.label_system)))
            if (Build.VERSION.SDK_INT >= 33) {
                assertTrue(context.getSystemService(LocaleManager::class.java).applicationLocales.isEmpty)
            }
            view(By.text(label(R.string.intro_progress, 1, 5)))
            click(label(R.string.intro_next))
            view(By.text(label(R.string.intro_guide)))
            view(By.text(label(R.string.intro_progress, 2, 5)))
            click(label(R.string.intro_next))
            view(By.desc(label(R.string.intro_demo_description)))
            view(By.text(label(R.string.label_language)))
            click(label(R.string.intro_play_demo))
            click(label(R.string.intro_next))
            view(By.text(label(R.string.intro_progress, 4, 5)))
            clickPicker(By.text(label(R.string.navigation_fixed)))
            clickPicker(By.text(label(R.string.navigation_floating)))
            clickPicker(By.text(label(R.string.navigation_appearance_default)))
            clickPicker(By.text(label(R.string.navigation_appearance_flat)))
            view(By.desc(label(R.string.label_navigation_preview)).hasDescendant(By.text(label(R.string.tab_harmony))))
            clickPicker(By.text(label(R.string.tab_harmony)))
            view(By.text(label(R.string.intro_progress, 4, 5)))
            click(label(R.string.intro_next))
            click(label(R.string.intro_previous))
            view(By.text(label(R.string.navigation_floating)))
            view(By.text(label(R.string.navigation_appearance_flat)))
            view(By.desc(label(R.string.label_navigation_preview)))
            click(label(R.string.intro_next))
            view(By.text(label(R.string.label_language)))
            click(label(R.string.intro_enter))
            view(By.text(label(R.string.intro_progress, 5, 5)))
            val pending = runBlocking { store.state.first().preferences }
            assertTrue(!pending.completedIntroduction)
            assertEquals(BottomNavigationStyle.FIXED, pending.bottomNavigationStyle)
            assertEquals(BottomNavigationAppearance.DEFAULT, pending.bottomNavigationAppearance)
            click(label(R.string.intro_terms))
            view(By.textContains(label(R.string.terms_metadata).lineSequence().first()))
            view(By.textContains("hujiayucc@qq.com"))
            click(label(R.string.label_done))
            click(label(R.string.intro_privacy))
            view(By.textContains(label(R.string.privacy_metadata).lineSequence().first()))
            view(By.textContains("hujiayucc@qq.com"))
            for ((title, section) in listOf(
                label(R.string.privacy_collection) to label(R.string.collection_settings),
                label(R.string.privacy_sharing) to label(R.string.sharing_targets),
                label(R.string.privacy_components) to label(R.string.components_androidx)
            )) {
                scrollTo(title)
                clickPicker(By.text(title))
                view(By.text(section))
                clickPicker(By.text(label(R.string.intro_previous)))
                view(By.text(label(R.string.intro_privacy)))
            }
            click(label(R.string.label_done))
            click(label(R.string.intro_accept_terms))
            view(By.text(label(R.string.intro_enter)).enabled(true)).click()
            view(By.desc(label(R.string.view_diagram) + " C"))
            val saved = runBlocking { store.state.first().preferences }
            assertTrue(saved.completedIntroduction)
            assertEquals(defaults.language, saved.language)
            assertEquals(defaults.theme, saved.theme)
            assertEquals(defaults.darkMode, saved.darkMode)
            assertEquals(BottomNavigationStyle.FLOATING, saved.bottomNavigationStyle)
            assertEquals(BottomNavigationAppearance.FLAT, saved.bottomNavigationAppearance)

            val current = checkNotNull(activity)
            instrumentation.runOnMainSync { current.recreate() }
            view(By.desc(label(R.string.view_diagram) + " C"))
            view(By.desc(label(R.string.label_settings))).click()
            view(By.text(label(R.string.label_bottom_navigation)))
            view(By.text(label(R.string.navigation_floating)))
            view(By.text(label(R.string.navigation_appearance_flat)))
            assertTrue(!device.hasObject(By.text(label(R.string.intro_guide))))
            scrollTo(label(R.string.privacy_components))
            view(By.text(label(R.string.intro_guide)))
            val tutorial = By.text(label(R.string.intro_tutorial))
            repeat(3) {
                if (!device.hasObject(By.desc(label(R.string.intro_demo_description)))) {
                    clickPicker(tutorial)
                    device.wait(Until.hasObject(By.desc(label(R.string.intro_demo_description))), 1500)
                }
            }
            view(By.desc(label(R.string.intro_demo_description)))
        } finally {
            runBlocking { store.updatePreferences { original } }
            instrumentation.runOnMainSync { container.applyPreviewPreferences { original } }
        }
    }

    @Test
    fun changesKeyAndAllModesAndOpensModulationAndGlossary() {
        click(label(R.string.tab_harmony))
        fun tapOuter(x: Double, y: Double) {
            val circle = view(By.descStartsWith(label(R.string.label_fifths))).visibleBounds
            val radius = minOf(circle.width(), circle.height()) * 0.455 * 0.84
            device.click((circle.centerX() + x * radius).roundToInt(), (circle.centerY() + y * radius).roundToInt())
        }
        view(By.desc(label(R.string.label_fifths) + " C"))
        repeat(2) {
            tapOuter(0.5, -0.866)
            view(By.desc(label(R.string.label_fifths) + " G"))
            tapOuter(0.0, -1.0)
            view(By.desc(label(R.string.label_fifths) + " C"))
        }
        tapOuter(0.5, -0.866)
        view(By.desc(label(R.string.label_fifths) + " G"))
        val modes = listOf(
            R.string.label_mode_major, R.string.label_mode_minor, R.string.label_mode_harmonic,
            R.string.label_mode_dorian, R.string.label_mode_mixolydian
        ).map { label(it) }
        var selected = modes.first()
        for (index in 1 until modes.size) {
            click(selected)
            selected = modes[index]
            click(selected)
            instrumentation.runOnMainSync { assertEquals(ScaleMode.entries[index], container.session.mode) }
        }
        click(selected)
        click(modes.first())
        view(By.desc(label(R.string.label_information, label(R.string.label_degree)))).longClick()
        view(By.textStartsWith(label(R.string.gloss_degree)))
        click(label(R.string.label_done))
        click(label(R.string.label_target))
        tapOuter(0.0, -1.0)
        scrollTo("G → C")
        view(By.text("G → C"))
        scrollTo(label(R.string.label_pivots))
    }

    @Test
    fun glossaryDialogClosesWhenItsRetainedPageBecomesInactive() {
        click(label(R.string.tab_harmony))
        view(By.desc(label(R.string.label_fifths) + " C"))
        view(By.desc(label(R.string.label_information, label(R.string.label_degree)))).longClick()
        val definition = By.textStartsWith(label(R.string.gloss_degree))
        view(definition)

        instrumentation.runOnMainSync { container.session.page = WorkbenchPage.EXPLORER }
        view(By.desc(label(R.string.view_diagram) + " C"))
        assertTrue("A dialog from an inactive retained page must close", device.wait(Until.gone(definition), 5000))

        click(label(R.string.tab_harmony))
        view(By.desc(label(R.string.label_fifths) + " C"))
        assertTrue("The dismissed glossary must stay closed when its page returns", !device.hasObject(definition))
    }

    @Test
    fun reverseLookupAndMirroredCapoFretboard() {
        start("--es debug_view fretboard --es debug_chord Bb --ei debug_capo 3 --ez debug_left_handed true")
        view(By.desc(label(R.string.view_fretboard) + " Bb"))
        view(By.text(label(R.string.label_capo) + " 3"))
        instrumentation.runOnMainSync { assertTrue(container.preferences.leftHanded) }
        start("--es debug_view fretboard --es debug_chord C --ei debug_capo 0 --ez debug_left_handed false")
        val board = view(By.desc(label(R.string.view_fretboard) + " C")).visibleBounds
        scrollTo(label(R.string.label_reverse))
        click(label(R.string.label_reverse))
        view(By.text(label(R.string.label_reverse_hint)))
        val density = context.resources.displayMetrics.density
        val margin = 29 * density
        fun tap(string: Int, fretCenter: Int) {
            val y = board.top + margin + (board.height() - 2 * margin) * (5 - string + 0.5f) / 6
            device.click(board.left + (fretCenter * density).roundToInt(), y.roundToInt())
        }
        tap(1, 213)
        tap(2, 150)
        tap(3, 24)
        tap(4, 82)
        tap(5, 24)
        view(By.text(label(R.string.label_clear)))
        assertTrue(device.findObjects(By.text("C")).size >= 2)
    }

    @Test
    fun createsCustomTuningAndChordAndExportsThemThroughSaf() {
        val original = container.library
        val persistedTuning = runBlocking {
            com.hujiayucc.fretlogic.data.WorkbenchStore(context).state.first().preferences.tuningId
        }
        val name = "Phase5-" + UUID.randomUUID().toString().take(8)
        val suffix = "qa" + name.takeLast(8)
        try {
            click(label(R.string.tuning_standard))
            click(label(R.string.label_custom_tuning))
            view(By.clazz("android.widget.EditText")).text = name
            view(By.desc(label(R.string.ui_lower_string, 6))).click()
            click(label(R.string.label_save))
            view(By.text(name))
            val more = By.desc(label(R.string.ui_more) + " · " + label(R.string.label_custom_chord))
            scrollTo(more)
            view(more).click()
            click(label(R.string.label_custom_chord))
            view(By.clazz("android.widget.EditText")).text = suffix
            val interval = By.text("3")
            if (!device.hasObject(interval)) {
                val dialog = view(By.scrollable(true)).visibleBounds
                device.swipe(dialog.centerX(), dialog.top + dialog.height() * 3 / 4,
                    dialog.centerX(), dialog.top + dialog.height() / 4, 20)
            }
            val third = view(By.text("3")).visibleBounds.centerY()
            val required = device.findObjects(By.text(label(R.string.label_required)).enabled(true))
                .minBy { kotlin.math.abs(it.visibleBounds.centerY() - third) }
            required.click()
            click(label(R.string.label_save))
            view(By.text("C$suffix"))
            repeat(3) {
                if (!device.hasObject(By.desc(label(R.string.view_diagram) + " C$suffix"))) {
                    device.swipe(device.displayWidth / 2, device.displayHeight / 3,
                        device.displayWidth / 2, device.displayHeight * 8 / 10, 20)
                }
            }
            view(By.desc(label(R.string.view_diagram) + " C$suffix"))
            showBackupDialog()
            click(label(R.string.label_export))
            view(By.res("android:id/title").clazz("android.widget.EditText").text("fretlogic-backup.json"))
            val picker = view(By.res("android:id/button1")).applicationPackage
            val pickerResources = context.packageManager.getResourcesForApplication(picker)
            fun pickerLabel(vararg names: String): String {
                val id = names.asSequence().map { pickerResources.getIdentifier(it, "string", picker) }
                    .firstOrNull { it != 0 } ?: error("Missing file picker resource in $picker: ${names.joinToString()}")
                return pickerResources.getString(id)
            }
            val downloads = pickerLabel("downloads_label", "root_downloads")
            val breadcrumb = By.res(Pattern.compile(".*:id/breadcrumb_text")).text(downloads)
            if (!device.hasObject(breadcrumb)) {
                clickPicker(By.desc(pickerLabel("drawer_open")))
                clickPicker(By.res("android:id/title").text(downloads))
                view(breadcrumb)
            }
            clickPicker(By.res("android:id/button1").clazz("android.widget.Button"))
            view(By.text(label(R.string.label_done)))
            val restored = FretLogicBackupCodec.decode(container.exportBackup()).getOrThrow()
            assertEquals(39, restored.customTunings.single { it.customName == name }.openMidiNotes.first())
            assertTrue(restored.customChordQualities.any { it.suffix == suffix })
            instrumentation.sendStatus(0, Bundle().apply { putString("stream", "\nSAF_EXPORT $name $suffix\n") })
        } finally {
            if (device.hasObject(By.res("android:id/title").clazz("android.widget.EditText").text("fretlogic-backup.json"))) {
                device.pressBack()
            }
            runBlocking { withContext(Dispatchers.Main) {
                container.importBackup(original, true)
                container.updatePreferences { it.copy(tuningId = persistedTuning) }
            } }
            restoreWorkbenchAfterDirectDialog()
        }
    }

    @Test
    fun strictVoiceLeadingPlaysProgressionAndStopsOnHome() {
        start("--es debug_tab lab --es debug_chord C --ez debug_voice_leading true")
        val background = container.preferences.backgroundMusic
        try {
            instrumentation.runOnMainSync { container.applyPreviewPreferences { it.copy(backgroundMusic = false) } }
            view(By.text(label(R.string.label_strict_harmony)))
            view(By.text(label(R.string.label_play)).enabled(true)).click()
            view(By.text(label(R.string.label_stop)))
            val deadline = SystemClock.uptimeMillis() + 5000
            var ticked = false
            while (!ticked && SystemClock.uptimeMillis() < deadline) {
                instrumentation.runOnMainSync {
                    ticked = container.audio.playbackPosition.value?.activeStrings?.isNotEmpty() == true
                    assertEquals(VoiceLeadingProfile.STRICT_HARMONY, container.preferences.voiceLeading)
                }
                if (!ticked) SystemClock.sleep(50)
            }
            assertTrue(ticked)
            device.pressHome()
            val stoppedBy = SystemClock.uptimeMillis() + 5000
            while (container.audio.isPlaying.value && SystemClock.uptimeMillis() < stoppedBy) SystemClock.sleep(50)
            assertTrue(!container.audio.isPlaying.value)
        } finally {
            instrumentation.runOnMainSync {
                container.audio.stop()
                container.applyPreviewPreferences { it.copy(backgroundMusic = background) }
            }
        }
    }
}
