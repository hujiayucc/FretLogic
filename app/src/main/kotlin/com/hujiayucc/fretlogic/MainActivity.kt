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
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.WindowCompat
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.core.os.LocaleListCompat
import com.hujiayucc.fretlogic.ui.theme.LocalFretLogicTheme
import com.hujiayucc.fretlogic.ui.theme.initialWindowBackgroundArgb
import com.hujiayucc.fretlogic.ui.workbench.FretWorkbench

class MainActivity : AppCompatActivity() {

    private var debugConfigState by mutableStateOf<DebugLaunchConfig?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val container = (application as FretLogicApplication).container
        debugConfigState = DebugLaunchConfig.fromIntent(intent)
        window.setBackgroundDrawable(
            initialWindowBackgroundArgb(
                this,
                container.preferences.theme,
                container.preferences.darkMode
            ).toDrawable()
        )
        if (android.os.Build.VERSION.SDK_INT < 33 &&
            debugConfigState?.lang == null &&
            container.preferences.completedIntroduction
        ) {
            applyAppLanguage(container.preferences.language.tag)
        }

        setContent {
            com.hujiayucc.fretlogic.ui.pages.ScoreExportHost()
            FretWorkbench(debugConfigState, container, ::applyAppLanguage) { darkTheme ->
                val backgroundArgb = LocalFretLogicTheme.current.backgroundBase.toArgb()
                DisposableEffect(backgroundArgb) {
                    window.setBackgroundDrawable(backgroundArgb.toDrawable())
                    onDispose {}
                }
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
        val app = application as FretLogicApplication
        val audio = app.container.audio
        val continuing = app.musicController != null && app.container.preferences.backgroundMusic &&
            audio.isPlaying.value && audio.backgroundEligible && !audio.hiFi.exclusive
        if (!continuing) audio.onHostStop(isChangingConfigurations)
        app.container.autosave.flush()
        super.onStop()
    }

    private fun applyAppLanguage(langTag: String) {
        val targetLocales = when (langTag.lowercase()) {
            "", "system" -> LocaleListCompat.getEmptyLocaleList()
            "en" -> LocaleListCompat.forLanguageTags("en")
            "zh-hans" -> LocaleListCompat.forLanguageTags("zh-Hans")
            "zh-hant" -> LocaleListCompat.forLanguageTags("zh-Hant")
            "ja" -> LocaleListCompat.forLanguageTags("ja")
            "es" -> LocaleListCompat.forLanguageTags("es")
            "ko" -> LocaleListCompat.forLanguageTags("ko")
            else -> LocaleListCompat.forLanguageTags(langTag)
        }
        if (AppCompatDelegate.getApplicationLocales() != targetLocales) {
            AppCompatDelegate.setApplicationLocales(targetLocales)
        }
    }
}
