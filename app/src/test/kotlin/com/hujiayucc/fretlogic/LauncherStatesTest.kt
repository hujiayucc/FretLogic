package com.hujiayucc.fretlogic

import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
import com.hujiayucc.fretlogic.application.launcherStates
import com.hujiayucc.fretlogic.data.WorkbenchPreferences
import com.hujiayucc.fretlogic.ui.theme.AppThemeStyle
import com.hujiayucc.fretlogic.ui.theme.launcherIcon
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LauncherStatesTest {
    @Test fun everyThemeGetsItsOwnAliasAndForeground() {
        val icons = AppThemeStyle.entries.map { it.launcherIcon }
        assertEquals(icons.size, icons.distinctBy { it.alias }.size)
        assertEquals(icons.size, icons.distinctBy { it.foreground }.size)
    }

    @Test fun sequentialSwitchesAlwaysLeaveALauncherEnabled() {
        val default = WorkbenchPreferences().theme
        for (from in AppThemeStyle.entries) for (to in AppThemeStyle.entries) {
            val states = launcherStates(from).toMutableMap()
            fun enabled() = states.filter { (style, state) ->
                state == COMPONENT_ENABLED_STATE_ENABLED || (style == default && state == COMPONENT_ENABLED_STATE_DEFAULT)
            }.keys
            for ((style, state) in launcherStates(to)) {
                states[style] = state
                assertTrue(enabled().isNotEmpty(), "Lost the launcher while switching $from to $to")
            }
            assertEquals(setOf(to), enabled())
            if (to == default) assertTrue(states.values.all { it == COMPONENT_ENABLED_STATE_DEFAULT })
        }
    }
}
