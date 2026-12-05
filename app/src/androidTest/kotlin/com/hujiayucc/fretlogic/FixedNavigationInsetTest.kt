package com.hujiayucc.fretlogic

import com.hujiayucc.fretlogic.debug.DebugLaunchConfig
import android.graphics.Color
import android.graphics.BitmapFactory
import android.content.Intent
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
            instrumentation.startActivitySync(
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra(DebugLaunchConfig.EXTRA_TAB, "explorer")
                    .putExtra(DebugLaunchConfig.EXTRA_VIEW, "diagram")
                    .putExtra(DebugLaunchConfig.EXTRA_CHORD, "C")
                    .putExtra(DebugLaunchConfig.EXTRA_THEME, "classic")
                    .putExtra(DebugLaunchConfig.EXTRA_DARK_MODE, "light")
                    .putExtra(DebugLaunchConfig.EXTRA_CAPO, 0)
            )
            assertTrue(device.wait(Until.hasObject(By.desc("Diagram C")), 7_000))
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
            val navigationHeight = (62 * context.resources.displayMetrics.density).toInt()
            val screenshot = File(context.cacheDir, "fixed-navigation-inset.png")
            assertTrue(device.takeScreenshot(screenshot))
            val screen = BitmapFactory.decodeFile(screenshot.absolutePath)
            val background = screen.getPixel(12, screen.height - gestureInset / 2)
            val pageBackground = screen.getPixel(12, screen.height - gestureInset - navigationHeight - 4)

            assertTrue("The fixed navigation background should continue behind the gesture inset", background == Color.WHITE)
            assertTrue("The page surface above the fixed navigation should remain visible", pageBackground != background)
            screenshot.delete()
        } finally {
            instrumentation.runOnMainSync { container.applyPreviewPreferences { original } }
        }
    }
}
