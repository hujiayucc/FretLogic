package com.hujiayucc.fretlogic

import com.hujiayucc.fretlogic.debug.DebugLaunchConfig

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.WindowCompat
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.os.LocaleListCompat
import com.hujiayucc.fretlogic.ui.workbench.FretWorkbench

class MainActivity : AppCompatActivity() {

    private var debugConfigState by mutableStateOf<DebugLaunchConfig?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        debugConfigState = DebugLaunchConfig.fromIntent(intent)

        setContent {
            FretWorkbench(debugConfigState, (application as FretLogicApplication).container, ::applyAppLanguage) { darkTheme ->
                DisposableEffect(darkTheme) {
                    val statusBar = if (darkTheme) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    }
                    val navigationBar = if (darkTheme) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    }
                    if (android.os.Build.VERSION.SDK_INT >= 29) {
                        window.isNavigationBarContrastEnforced = false
                    }
                    enableEdgeToEdge(statusBarStyle = statusBar, navigationBarStyle = navigationBar)
                    WindowCompat.getInsetsController(window, window.decorView)
                        .isAppearanceLightNavigationBars = !darkTheme
                    onDispose {}
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        debugConfigState = DebugLaunchConfig.fromIntent(intent)
    }

    override fun onStop() {
        (application as FretLogicApplication).container.audio.onHostStop(isChangingConfigurations)
        super.onStop()
    }

    private fun applyAppLanguage(langTag: String) {
        val targetLocales = when (langTag.lowercase()) {
            "", "system" -> LocaleListCompat.getEmptyLocaleList()
            "en" -> LocaleListCompat.forLanguageTags("en")
            "zh-hans" -> LocaleListCompat.forLanguageTags("zh-Hans")
            "zh-hant" -> LocaleListCompat.forLanguageTags("zh-Hant")
            else -> LocaleListCompat.forLanguageTags(langTag)
        }
        if (AppCompatDelegate.getApplicationLocales() != targetLocales) {
            AppCompatDelegate.setApplicationLocales(targetLocales)
        }
    }
}
