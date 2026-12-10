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
import com.hujiayucc.fretlogic.ui.theme.AppThemeStyle
import com.hujiayucc.fretlogic.ui.theme.FretLogicTheme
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
import org.junit.Assume.assumeTrue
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
            instrumentation.runOnMainSync { manager.applicationLocales = LocaleList.forLanguageTags("en") }
        }
        val application = context.applicationContext as FretLogicApplication
        container = application.container
        application.registerActivityLifecycleCallbacks(lifecycle)
        instrumentation.runOnMainSync {
            container.appliedDebugConfig = null
            container.audio.stop()
        }
        start("--es debug_tab explorer --es debug_view diagram --es debug_chord C --es debug_key C_MAJOR --ei debug_capo 0")
        view(By.desc("Diagram C"))
    }

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
            .bufferedReader().use { it.readText() }

    private fun start(extras: String) {
        val result = shell("am start -W --activity-clear-top --activity-single-top -n ${context.packageName}/.MainActivity " +
            "--es debug_lang en --es debug_tuning standard --es debug_theme classic $extras")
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

    private fun click(text: String) = view(By.text(text)).click()

    private fun showBackupDialog() {
        val preferences = container.preferences
        val host = checkNotNull(activity)
        instrumentation.runOnMainSync {
            host.setContent {
                FretLogicTheme(preferences.theme, preferences.darkMode, preferences.performance, preferences.glassMotion) {
                    BackupDialog(container) {}
                }
            }
        }
        view(By.text("Copy"))
    }

    private fun restoreWorkbenchAfterDirectDialog() {
        device.findObject(By.text("Close"))?.click()
        val previousActivity = checkNotNull(activity)
        instrumentation.runOnMainSync { previousActivity.recreate() }
        val deadline = SystemClock.uptimeMillis() + 8_000
        while ((activity == null || activity === previousActivity) && SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(50)
        }
        assertTrue(activity != null && activity !== previousActivity)
        view(By.desc("Diagram C"))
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

    private fun scrollTo(text: String, horizontal: Boolean = false) {
        val selector = By.text(text)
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
        click("Fretboard")
        view(By.desc("Fretboard C"))
        click("Harmony")
        view(By.descStartsWith("Circle of fifths"))
        click("Transpose")
        view(By.text("Template"))
        click("Tab Lab")
        view(By.desc("TAB"))
        assertTrue(view(By.text("Play")).isEnabled)
        click("Scores")
        view(By.text("Import guitar score"))
    }

    @Test
    fun toolbarAndExplorerKeepTheFullChordInSync() {
        val alternative = view(By.textStartsWith("Position 2"))
        alternative.click()
        instrumentation.runOnMainSync { assertTrue(container.session.selectedVoicingFrets != null) }

        clickPicker(By.desc("Chord C"))
        clickPicker(By.text("G"))
        view(By.desc("Diagram G"))
        view(By.desc("Chord G"))
        instrumentation.runOnMainSync { assertEquals(null, container.session.selectedVoicingFrets) }

        clickPicker(By.text("Fretboard"))
        view(By.desc("Fretboard G"))
        clickPicker(By.desc("Chord G"))
        clickPicker(By.text("D"))
        view(By.desc("Fretboard D"))
        view(By.desc("Chord D"))

        clickPicker(By.text("Diagram"))
        view(By.desc("Diagram D"))
        clickPicker(By.text("E"))
        view(By.desc("Diagram E"))
        view(By.desc("Chord E"))
        clickPicker(By.text("m"))
        view(By.desc("Diagram Em"))
        view(By.desc("Chord Em"))

        clickPicker(By.desc("Chord Em"))
        clickPicker(By.text("A"))
        view(By.desc("Diagram Am"))
        view(By.desc("Chord Am"))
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
            val fixed = view(By.text("Chords")).visibleCenter
            val fixedEnd = view(By.text("Tab Lab")).visibleCenter
            val fixedNavigationTop = view(By.text("Chords")).visibleBounds.top
            scrollTo("maj7")
            val fixedLastQuality = view(By.text("maj7"))
            assertTrue(fixedLastQuality.visibleBounds.bottom < fixedNavigationTop)
            val fixedViewport = view(By.clazz("android.widget.ScrollView")
                .hasDescendant(By.desc("Diagram C"))).visibleBounds
            device.swipe(
                fixedViewport.centerX(), fixedViewport.top + fixedViewport.height() * 3 / 4,
                fixedViewport.centerX(), fixedViewport.top + fixedViewport.height() / 3, 24
            )
            assertEquals("Fixed navigation should remain visible while scrolling", fixed, view(By.text("Chords")).visibleCenter)
            assertEquals("Fixed navigation should remain usable while scrolling", fixedEnd, view(By.text("Tab Lab")).visibleCenter)
            click("Tab Lab")
            view(By.desc("TAB"))
            click("Chords")
            view(By.desc("Diagram C"))

            view(By.desc("Settings")).click()
            clickPicker(By.text("Fixed"))
            clickPicker(By.text("Floating"))
            awaitNavigationStyle(store, BottomNavigationStyle.FLOATING)
            device.pressBack()
            val floating = view(By.text("Chords")).visibleCenter
            val floatingEnd = view(By.text("Tab Lab")).visibleCenter
            assertEquals("Fixed and floating navigation should stay horizontally aligned", fixed.x, floating.x)
            assertTrue("Floating navigation should sit above fixed navigation", floating.y < fixed.y)
            assertEquals("Fixed and floating navigation should remain horizontally aligned", fixedEnd.x, floatingEnd.x)
            assertTrue("Floating navigation should sit above fixed navigation", floatingEnd.y < fixedEnd.y)
            val floatingViewport = view(By.clazz("android.widget.ScrollView")
                .hasDescendant(By.desc("Diagram C"))).visibleBounds
            assertTrue(floatingViewport.bottom > floating.y)

            scrollTo("Arpeggiate")
            val arpeggio = view(By.text("Arpeggiate"))
            val clearance = (48 * context.resources.displayMetrics.density).roundToInt()
            assertTrue(arpeggio.visibleBounds.bottom < floating.y - clearance)
            arpeggio.click()
            if (!device.hasObject(By.text("Chords"))) {
                val x = floatingViewport.centerX()
                val upper = floatingViewport.top + floatingViewport.height() / 3
                val lower = floatingViewport.top + floatingViewport.height() * 2 / 3
                device.swipe(x, upper, x, lower, 24)
            }
            click("Harmony")
            view(By.descStartsWith("Circle of fifths"))

            view(By.desc("Settings")).click()
            clickPicker(By.text("Floating"))
            clickPicker(By.text("Compact"))
            awaitNavigationStyle(store, BottomNavigationStyle.COMPACT)
            device.pressBack()
            val current = checkNotNull(activity)
            instrumentation.runOnMainSync { current.recreate() }
            val deadline = SystemClock.uptimeMillis() + 5000
            while ((activity == null || activity === current) && SystemClock.uptimeMillis() < deadline) {
                SystemClock.sleep(50)
            }
            assertTrue(activity != null && activity !== current)
            view(By.descStartsWith("Circle of fifths"))
            val compact = view(By.text("Chords")).visibleCenter
            assertTrue(compact.y < fixed.y)
            assertEquals("Navigation styles should keep tabs horizontally aligned", floating.x, compact.x)
            click("Transpose")
            view(By.text("Template"))
            click("Tab Lab")
            view(By.desc("TAB"))
            click("Chords")
            view(By.desc("Diagram C"))

            view(By.desc("Settings")).click()
            clickPicker(By.text("Compact"))
            clickPicker(By.text("Fixed"))
            awaitNavigationStyle(store, BottomNavigationStyle.FIXED)
            device.pressBack()
            assertTrue(device.wait(Until.gone(By.text("Bottom navigation")), 5000))
            assertEquals(fixed, view(By.text("Chords")).visibleCenter)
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
            val label = By.text("Chords")
            val shown = view(label).visibleCenter
            clickPicker(By.text("Harmony"))
            val viewport = view(By.clazz("android.widget.ScrollView")
                .hasDescendant(By.descStartsWith("Circle of fifths"))).visibleBounds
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
                val partlyHidden = view(label).visibleCenter.y
                assertTrue("The bar should follow an upward drag before release", partlyHidden > shown.y)
                touch(MotionEvent.ACTION_MOVE, reversed)
                val partlyRevealed = view(label).visibleCenter.y
                assertTrue("The bar should follow a reversal before release", partlyRevealed in shown.y until partlyHidden)
                touch(MotionEvent.ACTION_MOVE, upper)
            } finally {
                touch(MotionEvent.ACTION_UP, upper)
            }
            assertTrue("Floating navigation should hide on an upward swipe", device.wait(Until.gone(label), 5000))
            device.swipe(edge, upper, edge, lower, 36)
            assertEquals(shown, view(label).visibleCenter)
            clickPicker(label)
            view(By.desc("Diagram C"))
            start("--es debug_view fretboard --es debug_chord C --ei debug_capo 0")
            val board = view(By.desc("Fretboard C")).visibleBounds
            device.swipe(board.right - board.width() / 5, board.centerY(), board.left + board.width() / 5, board.centerY(), 30)
            assertEquals(shown, view(label).visibleCenter)

            clickPicker(By.text("Transpose"))
            clickPicker(By.text("Pop I–V–vi–IV"))
            clickPicker(By.text("Custom formula"))
            val formula = By.clazz("android.widget.EditText")
            view(formula).text = "I"
            clickPicker(By.text("Apply").enabled(true))
            assertTrue(device.wait(Until.gone(formula), 5000))
            val shortViewport = view(By.clazz("android.widget.ScrollView")
                .hasDescendant(By.textStartsWith("Capo suggestions"))).visibleBounds
            device.swipe(
                shortViewport.centerX(), shortViewport.top + shortViewport.height() * 3 / 4,
                shortViewport.centerX(), shortViewport.top + shortViewport.height() / 3, 30
            )
            assertEquals("A short page should keep its navigation visible", shown, view(label).visibleCenter)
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
            click("Scores")
            click("Import guitar score")
            val draft = view(By.clazz("android.widget.EditText"))
            draft.text = "C | G7 | Am | F"
            scrollToTextContaining("4 chords")
            click("Add to score")
            click("Edit chords in Tab Lab")
            view(By.desc("TAB"))
            instrumentation.runOnMainSync {
                assertEquals(listOf("C", "G7", "Am", "F"), container.session.progression.bars.map { it.chord.displayName() })
            }
            click("Playing techniques")
            view(By.text("Down strum")).click()
            view(By.text("Up strum"))
            view(By.text("Arpeggio"))
            view(By.text("Bass-and-treble pinch"))
            click("Done")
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
        click("Tab Lab")
        view(By.desc("TAB"))
        scrollTo("Add bar")
        click("Add bar")
        view(By.clazz("android.widget.EditText")).text = "V7"
        val before = checkNotNull(activity)
        instrumentation.runOnMainSync { before.recreate() }
        val timeout = android.os.SystemClock.uptimeMillis() + 8000
        while ((activity == null || activity === before) && android.os.SystemClock.uptimeMillis() < timeout) {
            android.os.SystemClock.sleep(50)
        }
        assertTrue(activity != null && activity !== before)
        assertEquals("V7", view(By.clazz("android.widget.EditText")).text)
        click("Apply")
        assertTrue(device.wait(Until.gone(By.text("Apply")), 5_000))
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
            scrollTo("Paste")
            click("Paste")
            view(By.text("Invalid or unsupported backup"))
            instrumentation.runOnMainSync { clipboard.setPrimaryClip(ClipData.newPlainText("Test backup", raw)) }
            scrollTo("Paste")
            click("Paste")
            click("Merge")
            view(By.text("Done"))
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
    fun languageSwitchKeepsProgressionAndActivePlayback() {
        assumeTrue(Build.VERSION.SDK_INT >= 33)
        val manager = context.getSystemService(LocaleManager::class.java)
        val oldLoop = container.preferences.loop
        try {
            instrumentation.runOnMainSync { container.applyPreviewPreferences { it.copy(loop = true) } }
            click("Tab Lab")
            view(By.desc("TAB"))
            view(By.text("Play").enabled(true)).click()
            view(By.text("Stop"))
            val before = container.session.progression
            instrumentation.runOnMainSync { manager.applicationLocales = LocaleList.forLanguageTags("zh-Hans") }
            view(By.text("停止"))
            instrumentation.runOnMainSync {
                assertTrue(container.audio.isPlaying.value)
                assertEquals(before, container.session.progression)
            }
            instrumentation.runOnMainSync { manager.applicationLocales = LocaleList.forLanguageTags("zh-Hant") }
            view(By.text("譜面"))
            instrumentation.runOnMainSync { assertTrue(container.audio.isPlaying.value) }
            instrumentation.runOnMainSync { manager.applicationLocales = LocaleList.forLanguageTags("ja") }
            view(By.text("タブ譜"))
            instrumentation.runOnMainSync { assertTrue(container.audio.isPlaying.value) }
            instrumentation.runOnMainSync { manager.applicationLocales = LocaleList.forLanguageTags("es") }
            view(By.text("Tablatura"))
            instrumentation.runOnMainSync { assertTrue(container.audio.isPlaying.value) }
            instrumentation.runOnMainSync { manager.applicationLocales = LocaleList.forLanguageTags("ko") }
            view(By.text("타브"))
            instrumentation.runOnMainSync { assertTrue(container.audio.isPlaying.value) }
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
        val defaultTheme = WorkbenchPreferences().theme
        try {
            val resetIntroduction: (WorkbenchPreferences) -> WorkbenchPreferences = {
                it.copy(
                    completedIntroduction = false,
                    theme = defaultTheme,
                    bottomNavigationStyle = BottomNavigationStyle.FIXED,
                    bottomNavigationAppearance = BottomNavigationAppearance.DEFAULT,
                    language = AppLanguage.SYSTEM
                )
            }
            runBlocking { store.updatePreferences(resetIntroduction) }
            instrumentation.runOnMainSync {
                container.applyPreviewPreferences {
                    resetIntroduction(it).copy(glassMotion = false)
                }
            }
            assertTrue(shell(normalLaunch).contains("Status: ok"))
            val systemLabel = By.text(Pattern.compile("System|跟随系统|跟隨系統|システムに従う|Sistema|시스템 설정 따름"))
            view(systemLabel)
            if (Build.VERSION.SDK_INT >= 33) {
                assertTrue(context.getSystemService(LocaleManager::class.java).applicationLocales.isEmpty)
            }
            clickPicker(systemLabel)
            clickPicker(By.text("English"))
            view(By.text("Step 1 of 5"))
            view(By.text("English"))
            click("Next")
            view(By.text("User guide"))
            click("Language")
            click("繁體中文")
            view(By.text("第 2 步，共 5 步"))
            click("應用語言")
            click("English")
            view(By.text("Step 2 of 5"))
            click("Next")
            view(By.desc("Interactive C major chord diagram"))
            view(By.text("Language"))
            click("Play C major")
            click("Next")
            click("Language")
            click("简体中文")
            view(By.text("第 4 步，共 5 步"))
            clickPicker(By.text("流萤"))
            val classic = view(By.text("经典木吉他"))
            val fireflies = view(By.text("流萤"))
            assertTrue(fireflies.visibleCenter.y < classic.visibleCenter.y)
            clickPicker(By.text("赛博霓虹"))
            assertTrue(device.wait(Until.gone(By.text("经典木吉他")), 5000))
            clickPicker(By.text("赛博霓虹"))
            clickPicker(By.text("流萤"))
            clickPicker(By.text("固定"))
            clickPicker(By.text("悬浮"))
            clickPicker(By.text("默认"))
            clickPicker(By.text("扁平化"))
            view(By.desc("导航栏预览").hasDescendant(By.text("关系")))
            clickPicker(By.text("关系"))
            view(By.text("第 4 步，共 5 步"))
            click("下一步")
            click("上一步")
            view(By.text("悬浮"))
            view(By.text("扁平化"))
            view(By.desc("导航栏预览"))
            click("下一步")
            view(By.text("应用语言"))
            click("开始使用")
            view(By.text("第 5 步，共 5 步"))
            val pending = runBlocking { store.state.first().preferences }
            assertTrue(!pending.completedIntroduction)
            assertEquals(BottomNavigationStyle.FIXED, pending.bottomNavigationStyle)
            assertEquals(BottomNavigationAppearance.DEFAULT, pending.bottomNavigationAppearance)
            click("用户协议")
            view(By.textContains("胡佳宇"))
            view(By.textContains("hujiayucc@qq.com"))
            click("已完成")
            click("隐私政策")
            view(By.textContains("胡佳宇"))
            view(By.textContains("hujiayucc@qq.com"))
            for ((title, section) in listOf(
                "个人信息收集清单" to "应用偏好与引导状态",
                "第三方共享个人信息清单" to "文件提供方与分享接收方",
                "第三方 SDK 与组件清单" to "AndroidX 界面与生命周期组件"
            )) {
                scrollTo(title)
                clickPicker(By.text(title))
                view(By.text(section))
                clickPicker(By.text("上一步"))
                view(By.text("隐私政策"))
            }
            click("已完成")
            click("我同意用户协议，并已知悉隐私政策。")
            view(By.text("开始使用").enabled(true)).click()
            view(By.desc("和弦图 C"))
            val saved = runBlocking { store.state.first().preferences }
            assertTrue(saved.completedIntroduction)
            assertEquals(AppLanguage.SIMPLIFIED_CHINESE, saved.language)
            assertEquals(AppThemeStyle.LIQUID_GLASS, saved.theme)
            assertEquals(BottomNavigationStyle.FLOATING, saved.bottomNavigationStyle)
            assertEquals(BottomNavigationAppearance.FLAT, saved.bottomNavigationAppearance)

            val current = checkNotNull(activity)
            instrumentation.runOnMainSync { current.recreate() }
            view(By.desc("和弦图 C"))
            view(By.desc("设置")).click()
            view(By.text("底部导航栏"))
            view(By.text("悬浮"))
            view(By.text("扁平化"))
            assertTrue(!device.hasObject(By.text("使用说明")))
            scrollTo("第三方 SDK 与组件清单")
            view(By.text("使用说明"))
            val tutorial = By.text("使用教程")
            repeat(3) {
                if (!device.hasObject(By.desc("可试听的 C 大三和弦图"))) {
                    clickPicker(tutorial)
                    device.wait(Until.hasObject(By.desc("可试听的 C 大三和弦图")), 1500)
                }
            }
            view(By.desc("可试听的 C 大三和弦图"))
        } finally {
            runBlocking { store.updatePreferences { original } }
            instrumentation.runOnMainSync { container.applyPreviewPreferences { original } }
        }
    }

    @Test
    fun changesKeyAndAllModesAndOpensModulationAndGlossary() {
        click("Harmony")
        fun tapOuter(x: Double, y: Double) {
            val circle = view(By.descStartsWith("Circle of fifths")).visibleBounds
            val radius = minOf(circle.width(), circle.height()) * 0.455 * 0.84
            device.click((circle.centerX() + x * radius).roundToInt(), (circle.centerY() + y * radius).roundToInt())
        }
        view(By.desc("Circle of fifths C"))
        tapOuter(0.5, -0.866)
        view(By.desc("Circle of fifths G"))
        val modes = listOf("Major", "Natural minor", "Harmonic minor", "Dorian", "Mixolydian")
        var selected = modes.first()
        for (index in 1 until modes.size) {
            click(selected)
            selected = modes[index]
            click(selected)
            instrumentation.runOnMainSync { assertEquals(ScaleMode.entries[index], container.session.mode) }
        }
        click(selected)
        click(modes.first())
        view(By.desc("About Degree")).longClick()
        view(By.textStartsWith("A degree names a chord"))
        click("Done")
        click("Modulation target")
        tapOuter(0.0, -1.0)
        scrollTo("G → C")
        view(By.text("G → C"))
        scrollTo("Pivot chords")
    }

    @Test
    fun glossaryDialogClosesWhenItsRetainedPageBecomesInactive() {
        click("Harmony")
        view(By.desc("Circle of fifths C"))
        view(By.desc("About Degree")).longClick()
        val definition = By.textStartsWith("A degree names a chord")
        view(definition)

        instrumentation.runOnMainSync { container.session.page = WorkbenchPage.EXPLORER }
        view(By.desc("Diagram C"))
        assertTrue("A dialog from an inactive retained page must close", device.wait(Until.gone(definition), 5000))

        click("Harmony")
        view(By.desc("Circle of fifths C"))
        assertTrue("The dismissed glossary must stay closed when its page returns", !device.hasObject(definition))
    }

    @Test
    fun reverseLookupAndMirroredCapoFretboard() {
        start("--es debug_view fretboard --es debug_chord Bb --ei debug_capo 3 --ez debug_left_handed true")
        view(By.desc("Fretboard Bb"))
        view(By.text("Capo 3"))
        instrumentation.runOnMainSync { assertTrue(container.preferences.leftHanded) }
        start("--es debug_view fretboard --es debug_chord C --ei debug_capo 0 --ez debug_left_handed false")
        val board = view(By.desc("Fretboard C")).visibleBounds
        scrollTo("Find chord")
        click("Find chord")
        view(By.text("Tap frets on at least two strings"))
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
        view(By.text("Clear"))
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
            click("Standard")
            click("Custom tuning")
            view(By.clazz("android.widget.EditText")).text = name
            view(By.text("−")).click()
            click("Save")
            view(By.text(name))
            scrollTo("…")
            click("…")
            click("Custom chord type")
            view(By.clazz("android.widget.EditText")).text = suffix
            val interval = By.text("3")
            if (!device.hasObject(interval)) {
                val dialog = view(By.scrollable(true)).visibleBounds
                device.swipe(dialog.centerX(), dialog.top + dialog.height() * 3 / 4,
                    dialog.centerX(), dialog.top + dialog.height() / 4, 20)
            }
            val third = view(By.text("3")).visibleBounds.centerY()
            val required = device.findObjects(By.text("Required").enabled(true))
                .minBy { kotlin.math.abs(it.visibleBounds.centerY() - third) }
            required.click()
            click("Save")
            view(By.text("C$suffix"))
            repeat(3) {
                if (!device.hasObject(By.desc("Diagram C$suffix"))) {
                    device.swipe(device.displayWidth / 2, device.displayHeight / 3,
                        device.displayWidth / 2, device.displayHeight * 8 / 10, 20)
                }
            }
            view(By.desc("Diagram C$suffix"))
            showBackupDialog()
            click("Export JSON")
            view(By.res("android:id/title").clazz("android.widget.EditText").text("fretlogic-backup.json"))
            val downloads = Pattern.compile("Downloads|下载(?:内容)?|下載(?:內容)?")
            val breadcrumb = By.res(Pattern.compile(".*:id/breadcrumb_text")).text(downloads)
            if (!device.hasObject(breadcrumb)) {
                clickPicker(By.desc(Pattern.compile("Show roots|显示根目录|顯示根目錄")))
                clickPicker(By.res("android:id/title").text(downloads))
                view(breadcrumb)
            }
            clickPicker(By.res("android:id/button1").clazz("android.widget.Button"))
            view(By.text("Done"))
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
        view(By.text("Strict harmony"))
        view(By.text("Play").enabled(true)).click()
        view(By.text("Stop"))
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
    }
}
