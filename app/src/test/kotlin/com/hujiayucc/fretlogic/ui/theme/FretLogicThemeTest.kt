package com.hujiayucc.fretlogic.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.PathParser
import com.hujiayucc.fretlogic.ui.components.WorkbenchIcon
import org.junit.Assert.assertTrue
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

    @Test
    fun allStaticThemeTextPairsHaveSufficientContrast() {
        for (style in AppThemeStyle.entries) for (dark in listOf(false, true)) {
            val colors = staticWorkbenchScheme(style, dark)
            fun check(label: String, text: Color, background: Color) {
                val a = text.luminance()
                val b = background.luminance()
                val ratio = (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
                assertTrue("$style dark=$dark $label: $ratio", ratio >= 4.5f)
            }
            check("primary action", colors.onPrimary, colors.primary)
            check("action label", colors.primary, colors.surface)
            check("body", colors.onBackground, colors.background)
            check("caption", colors.onSurfaceVariant, colors.surfaceContainerHigh)
            check("selector", colors.onPrimaryContainer, colors.primaryContainer)
            check("hint", colors.onSecondaryContainer, colors.secondaryContainer)
            check("player", colors.onSurface, colors.surfaceContainerHigh)
        }
    }

    @Test
    fun allToolbarIconPathsCanBeParsed() {
        for (icon in WorkbenchIcon.entries) {
            for (path in listOfNotNull(icon.outline, icon.detail.takeIf { it.isNotEmpty() })) {
                assertTrue(icon.name, PathParser().parsePathString(path).toNodes().isNotEmpty())
            }
        }
    }
}
