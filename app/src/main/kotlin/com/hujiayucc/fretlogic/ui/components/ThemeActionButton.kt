package com.hujiayucc.fretlogic.ui.components

import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.hujiayucc.fretlogic.core.theory.model.ChordToneRole
import com.hujiayucc.fretlogic.ui.theme.AppThemeStyle
import com.hujiayucc.fretlogic.ui.theme.LocalFretLogicTheme

internal data class ToneButtonPalette(
    val fill: Color,
    val content: Color,
    val disabledFill: Color,
    val disabledContent: Color
)

@Composable
internal fun themeActionButtonPalette(role: ChordToneRole): ToneButtonPalette? {
    val tokens = LocalFretLogicTheme.current
    if (tokens.style != AppThemeStyle.LIQUID_GLASS) return null
    val color = tokens.tone(role)
    return ToneButtonPalette(
        fill = color.copy(alpha = 0.18f),
        content = color,
        disabledFill = color.copy(alpha = 0.08f),
        disabledContent = color.copy(alpha = 0.42f)
    )
}

@Composable
internal fun themeActionButtonColors(role: ChordToneRole) =
    themeActionButtonPalette(role)?.let { colors ->
        ButtonDefaults.buttonColors(
            containerColor = colors.fill,
            contentColor = colors.content,
            disabledContainerColor = colors.disabledFill,
            disabledContentColor = colors.disabledContent
        )
    } ?: ButtonDefaults.buttonColors()

@Composable
internal fun themeOutlinedActionButtonColors(role: ChordToneRole) =
    themeActionButtonPalette(role)?.let { colors ->
        ButtonDefaults.outlinedButtonColors(
            containerColor = Color.Transparent,
            contentColor = colors.content,
            disabledContainerColor = Color.Transparent,
            disabledContentColor = colors.disabledContent
        )
    } ?: ButtonDefaults.outlinedButtonColors()

@Composable
internal fun themeTextActionButtonColors(role: ChordToneRole) =
    themeActionButtonPalette(role)?.let { colors ->
        ButtonDefaults.textButtonColors(
            contentColor = colors.content,
            disabledContentColor = colors.disabledContent
        )
    } ?: ButtonDefaults.textButtonColors()
