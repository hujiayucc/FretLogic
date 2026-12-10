package com.hujiayucc.fretlogic

import android.graphics.Color
import android.graphics.BitmapFactory
import java.io.File
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.hujiayucc.fretlogic.data.BottomNavigationAppearance
import com.hujiayucc.fretlogic.data.BottomNavigationStyle
import com.hujiayucc.fretlogic.data.WorkbenchStore
import com.hujiayucc.fretlogic.data.WorkbenchPreferences
import com.hujiayucc.fretlogic.ui.theme.AppThemeStyle
import com.hujiayucc.fretlogic.ui.theme.DarkModePreference
import com.hujiayucc.fretlogic.ui.navigation.navigationClearance
import org.junit.Assert.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Test

class FixedNavigationInsetTest {
    @Test
    fun fixedNavigationBackgroundExtendsBehindSystemGestureInset() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val device = UiDevice.getInstance(instrumentation)
        val container = (context.applicationContext as FretLogicApplication).container
        val original = runBlocking { WorkbenchStore(context).state.first().preferences }
        try {
            container.appliedDebugConfig = null
            val launch = instrumentation.uiAutomation.executeShellCommand(
                "am start -W --activity-clear-top --activity-single-top " +
                    "-n ${context.packageName}/.MainActivity " +
                    "--es debug_tab explorer --es debug_view diagram --es debug_chord C " +
                    "--es debug_theme classic --es debug_dark_mode light --es debug_lang en --ei debug_capo 0"
            )
            val launchOutput = android.os.ParcelFileDescriptor.AutoCloseInputStream(launch)
                .bufferedReader().use { it.readText() }
            assertTrue(launchOutput, launchOutput.contains("Status: ok"))
            assertTrue(device.wait(Until.hasObject(By.desc("Diagram C")), 15_000))
            instrumentation.runOnMainSync {
                container.applyPreviewPreferences {
                    it.copy(
                        theme = AppThemeStyle.CLASSIC_STUDIO,
                        darkMode = DarkModePreference.LIGHT,
                        bottomNavigationStyle = BottomNavigationStyle.FIXED,
                        bottomNavigationAppearance = BottomNavigationAppearance.FLAT
                    )
                }
            }
            assertTrue(device.wait(Until.hasObject(By.desc("Diagram C")), 5000))
            instrumentation.waitForIdleSync()

            val gestureInset = context.resources.getDimensionPixelSize(
                context.resources.getIdentifier("navigation_bar_height", "dimen", "android")
            )
            val navigationHeight = (navigationClearance(BottomNavigationStyle.FIXED).value *
                context.resources.displayMetrics.density).toInt()
            val screenshot = File(context.cacheDir, "fixed-navigation-inset.png")
            assertTrue(device.takeScreenshot(screenshot))
            val screen = BitmapFactory.decodeFile(screenshot.absolutePath)
            val sampleX = screen.width / 4
            val background = screen.getPixel(sampleX, screen.height - gestureInset / 2)
            val navigationBackground = screen.getPixel(sampleX, screen.height - gestureInset - navigationHeight / 2)
            val pageBackground = screen.getPixel(sampleX, screen.height - gestureInset - navigationHeight - 4)

            fun colorDistance(first: Int, second: Int): Int =
                kotlin.math.abs(Color.red(first) - Color.red(second)) +
                    kotlin.math.abs(Color.green(first) - Color.green(second)) +
                    kotlin.math.abs(Color.blue(first) - Color.blue(second))

            assertTrue(
                "The fixed navigation background should continue behind the gesture inset",
                colorDistance(background, navigationBackground) <= 24
            )
            assertTrue(
                "The page surface above the fixed navigation should remain visible",
                colorDistance(pageBackground, background) > 24
            )
            screenshot.delete()
        } finally {
            instrumentation.runOnMainSync { container.applyPreviewPreferences { original } }
        }
    }
}
