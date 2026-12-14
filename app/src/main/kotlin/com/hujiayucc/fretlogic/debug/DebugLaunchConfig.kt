package com.hujiayucc.fretlogic.debug

import android.content.Intent
import com.hujiayucc.fretlogic.BuildConfig
import com.hujiayucc.fretlogic.data.WorkbenchPreferences

/**
 * Debug-only launch configuration parsed from `am start` Intent extras.
 * Active only when `BuildConfig.DEBUG` is true.
 */
data class DebugLaunchConfig(
    val lang: String? = null,
    val tab: String? = null,
    val view: String? = null,
    val chord: String? = null,
    val key: String? = null,
    val tuning: String? = null,
    val capo: Int? = null,
    val leftHanded: Boolean? = null,
    val voiceLeading: Boolean? = null,
    val theme: String? = null,
    val darkMode: String? = null,
    val labelMode: String? = null,
    val fret: Int? = null
) {
    companion object {
        const val EXTRA_LANG = "debug_lang"
        const val EXTRA_TAB = "debug_tab"
        const val EXTRA_VIEW = "debug_view"
        const val EXTRA_CHORD = "debug_chord"
        const val EXTRA_KEY = "debug_key"
        const val EXTRA_TUNING = "debug_tuning"
        const val EXTRA_CAPO = "debug_capo"
        const val EXTRA_LEFT_HANDED = "debug_left_handed"
        const val EXTRA_VOICE_LEADING = "debug_voice_leading"
        const val EXTRA_THEME = "debug_theme"
        const val EXTRA_DARK_MODE = "debug_dark_mode"
        const val EXTRA_LABEL_MODE = "debug_label_mode"
        const val EXTRA_FRET = "debug_fret"

        fun fromIntent(intent: Intent?): DebugLaunchConfig? {
            if (!BuildConfig.DEBUG || intent == null) return null
            val extras = intent.extras ?: return null
            val hasAnyDebugExtra = listOf(
                EXTRA_LANG, EXTRA_TAB, EXTRA_VIEW, EXTRA_CHORD, EXTRA_KEY,
                EXTRA_TUNING, EXTRA_CAPO, EXTRA_LEFT_HANDED, EXTRA_VOICE_LEADING,
                EXTRA_THEME, EXTRA_DARK_MODE, EXTRA_LABEL_MODE, EXTRA_FRET
            ).any { extras.containsKey(it) }
            if (!hasAnyDebugExtra) return null

            return DebugLaunchConfig(
                lang = intent.getStringExtra(EXTRA_LANG),
                tab = intent.getStringExtra(EXTRA_TAB),
                view = intent.getStringExtra(EXTRA_VIEW),
                chord = intent.getStringExtra(EXTRA_CHORD),
                key = intent.getStringExtra(EXTRA_KEY),
                tuning = intent.getStringExtra(EXTRA_TUNING),
                capo = if (extras.containsKey(EXTRA_CAPO)) intent.getIntExtra(EXTRA_CAPO, 0) else null,
                leftHanded = if (extras.containsKey(EXTRA_LEFT_HANDED)) {
                    intent.getBooleanExtra(EXTRA_LEFT_HANDED, false)
                } else {
                    null
                },
                voiceLeading = if (extras.containsKey(EXTRA_VOICE_LEADING)) {
                    intent.getBooleanExtra(EXTRA_VOICE_LEADING, false)
                } else {
                    null
                },
                theme = when (val theme = intent.getStringExtra(EXTRA_THEME)) {
                    "default" -> WorkbenchPreferences().theme.debugId
                    else -> theme
                },
                darkMode = intent.getStringExtra(EXTRA_DARK_MODE),
                labelMode = intent.getStringExtra(EXTRA_LABEL_MODE),
                fret = intent.getIntExtra(EXTRA_FRET, -1).takeIf { it in 1..15 }
            )
        }
    }
}
