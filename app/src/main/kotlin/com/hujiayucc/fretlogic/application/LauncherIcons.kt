package com.hujiayucc.fretlogic.application

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
import android.content.pm.PackageManager.DONT_KILL_APP
import android.os.Build
import android.util.Log
import com.hujiayucc.fretlogic.ui.theme.AppThemeStyle
import com.hujiayucc.fretlogic.ui.theme.launcherIcon

/** The manifest enables LiquidGlass on a fresh install. Return to manifest defaults when possible. */
internal fun launcherStates(selected: AppThemeStyle): Map<AppThemeStyle, Int> {
    val default = AppThemeStyle.LIQUID_GLASS
    // On API 26–32 these changes take effect individually. Always enable the destination first.
    return (listOf(selected) + AppThemeStyle.entries.filterNot { it == selected }).associateWith { style ->
        when {
            selected == default -> COMPONENT_ENABLED_STATE_DEFAULT
            style == selected -> COMPONENT_ENABLED_STATE_ENABLED
            style == default -> COMPONENT_ENABLED_STATE_DISABLED
            else -> COMPONENT_ENABLED_STATE_DEFAULT
        }
    }
}

internal fun syncLauncherIcon(context: Context, selected: AppThemeStyle) {
    val manager = context.packageManager
    try {
        val changes = launcherStates(selected).mapNotNull { (style, state) ->
            val name = ComponentName(context, context.packageName + ".launcher." + style.launcherIcon.alias)
            if (manager.getComponentEnabledSetting(name) == state) null else name to state
        }
        if (changes.isEmpty()) return
        if (Build.VERSION.SDK_INT >= 33) {
            manager.setComponentEnabledSettings(changes.map { (name, state) ->
                PackageManager.ComponentEnabledSetting(name, state, DONT_KILL_APP)
            })
        } else {
            for ((name, state) in changes) manager.setComponentEnabledSetting(name, state, DONT_KILL_APP)
        }
    } catch (error: RuntimeException) {
        // The settings write has already succeeded. Reconcile the aliases on the next process start.
        Log.w("LauncherIcons", "Unable to update the launcher icon", error)
    }
}
