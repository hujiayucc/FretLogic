package com.hujiayucc.fretlogic.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class FretLogicThemeTest {
    @Test
    fun staticWindowBackgroundMatchesLiquidGlassDayNightThemeResources() {
        assertEquals(0xFFE4EEF6.toInt(), staticWindowBackgroundArgb(AppThemeStyle.LIQUID_GLASS, dark = false))
        assertEquals(0xFF101A27.toInt(), staticWindowBackgroundArgb(AppThemeStyle.LIQUID_GLASS, dark = true))
    }

    @Test
    fun staticWindowBackgroundDistinguishesLightAndDarkForAllStaticStyles() {
        listOf(
            AppThemeStyle.LIQUID_GLASS,
            AppThemeStyle.CLASSIC_STUDIO,
            AppThemeStyle.CYBER_NEON,
            AppThemeStyle.INDUSTRIAL_MONO
        ).forEach { style ->
            assertNotEquals(
                staticWindowBackgroundArgb(style, dark = false),
                staticWindowBackgroundArgb(style, dark = true)
            )
        }
    }
}
