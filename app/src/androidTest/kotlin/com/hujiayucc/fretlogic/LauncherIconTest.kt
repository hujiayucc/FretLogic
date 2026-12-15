package com.hujiayucc.fretlogic

import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.drawable.AdaptiveIconDrawable
import android.os.Process
import androidx.core.graphics.drawable.toBitmap
import androidx.test.platform.app.InstrumentationRegistry
import com.hujiayucc.fretlogic.data.StorageHealth
import com.hujiayucc.fretlogic.data.WorkbenchStore
import com.hujiayucc.fretlogic.ui.theme.AppThemeStyle
import com.hujiayucc.fretlogic.ui.theme.launcherIcon
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherIconTest {
    @Test fun savingAThemeSelectsOneMatchingLaunchableIcon() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as FretLogicApplication
        val container = app.container
        val launcher = app.getSystemService(LauncherApps::class.java)
        val store = WorkbenchStore(app)
        withTimeout(10_000) { while (!container.ready) delay(25) }
        assertEquals(StorageHealth.OK, container.settingsHealth)
        val original = store.state.first().preferences.theme
        val rendered = mutableListOf<Bitmap>()

        suspend fun select(style: AppThemeStyle) {
            instrumentation.runOnMainSync { container.updatePreferences { it.copy(theme = style) } }
            val expected = app.packageName + ".launcher." + style.launcherIcon.alias
            withTimeout(8_000) {
                store.state.first { it.preferences.theme == style }
                while (launcher.getActivityList(app.packageName, Process.myUserHandle())
                        .singleOrNull()?.componentName?.className != expected) {
                    delay(50)
                }
            }
        }

        try {
            for (style in AppThemeStyle.entries) {
                select(style)
                val entry = launcher.getActivityList(app.packageName, Process.myUserHandle()).single()
                val icon = entry.getIcon(320)
                assertTrue(icon is AdaptiveIconDrawable)
                val bitmap = icon.toBitmap(192, 192)
                assertFalse("Duplicate launcher artwork for $style", rendered.any { it.sameAs(bitmap) })
                rendered.add(bitmap)
                val intent = requireNotNull(app.packageManager.getLaunchIntentForPackage(app.packageName))
                assertEquals(entry.componentName, intent.component)
            }
        } finally {
            select(original)
        }
    }
}
