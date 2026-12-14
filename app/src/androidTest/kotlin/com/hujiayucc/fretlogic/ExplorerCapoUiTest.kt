package com.hujiayucc.fretlogic

import com.hujiayucc.fretlogic.debug.DebugLaunchConfig
import com.hujiayucc.fretlogic.workbench.relativeFrets
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.hujiayucc.fretlogic.data.WorkbenchStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExplorerCapoUiTest {
    @Test
    fun changesCapoAndPlaysTheDisplayedShapeInTheCurrentLanguage() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val device = UiDevice.getInstance(instrumentation)
        val store = WorkbenchStore(context)
        val original = runBlocking { store.state.first().preferences }
        val restoreCapo = InstrumentationRegistry.getArguments().getString("restoreCapo")?.toIntOrNull() ?: original.capo
        val container = (context.applicationContext as FretLogicApplication).container
        val configurator = Configurator.getInstance()
        val idleTimeout = configurator.waitForIdleTimeout

        fun view(selector: BySelector): UiObject2 =
            requireNotNull(device.wait(Until.findObject(selector), 7_000)) { "Missing view $selector" }

        fun capoTitle(fret: Int) = context.getString(R.string.label_capo) + " " + fret

        fun selectFret(fret: Int) = view(By.text(fret.toString())).click()

        try {
            configurator.waitForIdleTimeout = 500
            val launch = instrumentation.uiAutomation.executeShellCommand(
                "am start -W --activity-clear-top --activity-single-top -n ${context.packageName}/.MainActivity " +
                    "$testDisplayArgs --es debug_chord C --es debug_view diagram --es debug_tuning standard --ei debug_capo 0"
            )
            val result = ParcelFileDescriptor.AutoCloseInputStream(launch).bufferedReader().use { it.readText() }
            assertTrue(result, result.contains("Status: ok"))

            view(By.desc(context.getString(R.string.view_diagram) + " C"))
            view(By.text(capoTitle(0))).click()
            view(By.text(context.getString(R.string.capo_keep_shape)))
            selectFret(2)
            view(By.text(context.getString(R.string.capo_chord_summary, "C", 2, "D")))
            view(By.desc(context.getString(R.string.view_diagram) + " D"))
            view(By.text(context.getString(R.string.view_fretboard))).click()
            view(By.desc(context.getString(R.string.view_fretboard) + " D"))
            view(By.text(context.getString(R.string.view_tab))).click()
            view(By.desc(context.getString(R.string.view_tab)))
            view(By.desc(context.getString(R.string.label_play))).click()
            view(By.desc(context.getString(R.string.label_stop)))
            instrumentation.runOnMainSync {
                val voicing = container.session.playingVoicings.single()
                assertEquals(listOf(null, 3, 2, 0, 1, 0), voicing.relativeFrets())
                assertEquals(listOf(null, 50, 54, 57, 62, 66), voicing.strings.map { it.midiNote })
                assertTrue(container.audio.isPlaying.value)
                container.audio.stop()
            }

            view(By.text(capoTitle(2))).click()
            selectFret(0)
            view(By.text(capoTitle(0))).click()
            view(By.text(context.getString(R.string.capo_keep_sounding))).click()
            selectFret(2)
            view(By.text(context.getString(R.string.capo_chord_summary, "Bb", 2, "C")))
            view(By.text(context.getString(R.string.view_diagram))).click()
            view(By.desc(context.getString(R.string.view_diagram) + " C"))
            instrumentation.runOnMainSync {
                assertEquals(com.hujiayucc.fretlogic.data.WorkbenchPreferences().theme, container.preferences.theme)
                assertEquals(original.language, container.preferences.language)
            }
        } finally {
            configurator.waitForIdleTimeout = idleTimeout
            runBlocking { store.updatePreferences { it.copy(capo = restoreCapo) } }
            instrumentation.runOnMainSync {
                container.audio.stop()
                container.applyPreviewPreferences { original.copy(capo = restoreCapo) }
            }
        }
    }
}
