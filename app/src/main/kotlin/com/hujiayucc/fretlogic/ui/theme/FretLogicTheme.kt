package com.hujiayucc.fretlogic.ui.theme

import android.app.ActivityManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.core.theory.model.ChordToneRole
import com.hujiayucc.fretlogic.core.theory.model.PerformanceMode
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class AppThemeStyle(val debugId: String) {
    CLASSIC_STUDIO("classic"), LIQUID_GLASS("liquid_glass"), CYBER_NEON("cyber_neon"),
    INDUSTRIAL_MONO("industrial_mono"), DYNAMIC_MONET("dynamic_monet");

    companion object {
        fun fromDebug(id: String?) = entries.firstOrNull { it.debugId == id } ?: CLASSIC_STUDIO
    }
}

enum class DarkModePreference { FOLLOW_SYSTEM, DARK, LIGHT }

data class FretLogicThemeTokens(
    val style: AppThemeStyle,
    val isDarkChrome: Boolean,
    val isFretboardDark: Boolean,
    val backgroundBase: Color,
    val cardSurface: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val cardAlpha: Float,
    val canvasContainerAlpha: Float,
    val borderColors: List<Color>,
    val accentColor: Color,
    val fretboardBg: Color,
    val fretWireColor: Color,
    val inlayDotColor: Color,
    val stringColor: Color,
    val ambientColors: List<Color>
) {
    val boardText: Color
        get() = lerp(
            if (isFretboardDark) Color(0xFFECEFF4) else Color(0xFF171D25),
            textPrimary,
            0.32f
        )

    fun tone(role: ChordToneRole?): Color = when (role) {
        ChordToneRole.ROOT -> if (isFretboardDark) Color(0xFFFF5A5F) else Color(0xFFDC2626)
        ChordToneRole.THIRD -> if (isFretboardDark) Color(0xFF60A5FA) else Color(0xFF2563EB)
        ChordToneRole.FIFTH -> if (isFretboardDark) Color(0xFF34D399) else Color(0xFF059669)
        ChordToneRole.SEVENTH -> if (isFretboardDark) Color(0xFFC084FC) else Color(0xFF7C3AED)
        ChordToneRole.TENSION, ChordToneRole.BASS_OVERRIDE ->
            if (isFretboardDark) Color(0xFFFBBF24) else Color(0xFFD97706)
        null -> boardText
    }
}

val LocalFretLogicTheme = staticCompositionLocalOf<FretLogicThemeTokens> { error("FretLogicTheme required") }
val LocalReducedGraphicsEffects = staticCompositionLocalOf { false }

private data class Palette(val background: Long, val surface: Long, val board: Long, val accent: Long)
private data class TextPalette(val primary: Long, val secondary: Long)

private fun textPalette(style: AppThemeStyle, dark: Boolean): TextPalette = when (style) {
    AppThemeStyle.LIQUID_GLASS -> if (dark) TextPalette(0xFFE5DDF6, 0xFFC2B7DE)
        else TextPalette(0xFF62577F, 0xFF82769E)
    AppThemeStyle.CLASSIC_STUDIO -> if (dark) TextPalette(0xFFF0E1CB, 0xFFC6B293)
        else TextPalette(0xFF51402C, 0xFF806A4E)
    AppThemeStyle.CYBER_NEON -> if (dark) TextPalette(0xFFEEE7FF, 0xFFC1B4DF)
        else TextPalette(0xFF39304F, 0xFF6A5B85)
    AppThemeStyle.INDUSTRIAL_MONO -> if (dark) TextPalette(0xFFE6E2DF, 0xFFBCB6B1)
        else TextPalette(0xFF3C3937, 0xFF6E6864)
    AppThemeStyle.DYNAMIC_MONET -> if (dark) TextPalette(0xFFECEFF4, 0xFFBEC8D5)
        else TextPalette(0xFF161B21, 0xFF475464)
}

private fun palette(style: AppThemeStyle, dark: Boolean): Palette = when (style) {
    AppThemeStyle.LIQUID_GLASS -> if (dark) Palette(0xFF101A27, 0xFF25334A, 0xFF242F40, 0xFFC0B2E8)
        else Palette(0xFFE4EEF6, 0xFFF8FCFF, 0xFFE4ECF5, 0xFF76659F)
    AppThemeStyle.CYBER_NEON -> if (dark) Palette(0xFF080612, 0xFF1C172B, 0xFF211831, 0xFF00F5D4)
        else Palette(0xFFF3F1FA, 0xFFFFFFFF, 0xFFEDE7FB, 0xFF006A6A)
    AppThemeStyle.INDUSTRIAL_MONO -> if (dark) Palette(0xFF111215, 0xFF202226, 0xFF25272B, 0xFFFF845E)
        else Palette(0xFFECEAE4, 0xFFF8F7F4, 0xFF25272B, 0xFFAF2B06)
    else -> if (dark) Palette(0xFF0F1115, 0xFF181C23, 0xFF221B18, 0xFFEEC28A)
        else Palette(0xFFF6F5F0, 0xFFFFFFFF, 0xFFEFE4D4, 0xFF744511)
}

internal fun staticWindowBackgroundArgb(style: AppThemeStyle, dark: Boolean): Int =
    Color(palette(style, dark).background).toArgb()

internal fun initialWindowBackgroundArgb(
    context: Context,
    style: AppThemeStyle,
    darkMode: DarkModePreference
): Int {
    val dark = when (darkMode) {
        DarkModePreference.DARK -> true
        DarkModePreference.LIGHT -> false
        DarkModePreference.FOLLOW_SYSTEM ->
            (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }
    return if (style == AppThemeStyle.DYNAMIC_MONET && Build.VERSION.SDK_INT >= 31) {
        val scheme = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        scheme.background.toArgb()
    } else {
        staticWindowBackgroundArgb(style, dark)
    }
}

@Composable
fun FretLogicTheme(
    style: AppThemeStyle,
    darkMode: DarkModePreference,
    performanceMode: PerformanceMode,
    glassMotion: Boolean = true,
    content: @Composable (FretLogicThemeTokens) -> Unit
) {
    val context = LocalContext.current
    val dark = when (darkMode) {
        DarkModePreference.DARK -> true
        DarkModePreference.LIGHT -> false
        DarkModePreference.FOLLOW_SYSTEM -> isSystemInDarkTheme()
    }
    val reduced = when (performanceMode) {
        PerformanceMode.POWER_SAVER -> true
        PerformanceMode.HIGH_QUALITY -> false
        PerformanceMode.AUTO -> Build.VERSION.SDK_INT <= 28 ||
            context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
    }
    val dynamic = if (style == AppThemeStyle.DYNAMIC_MONET && Build.VERSION.SDK_INT >= 31) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else null
    val palette = palette(style, dark)
    val board = dynamic?.surfaceVariant ?: Color(palette.board)
    val glass = style == AppThemeStyle.LIQUID_GLASS
    val accent = dynamic?.primary ?: Color(palette.accent)
    val textPalette = textPalette(style, dark)
    val foreground = dynamic?.onSurface ?: Color(textPalette.primary)
    val secondaryForeground = dynamic?.onSurfaceVariant ?: Color(textPalette.secondary)
    val tokens = FretLogicThemeTokens(
        style = style,
        isDarkChrome = dark,
        isFretboardDark = board.luminance() < 0.32f,
        backgroundBase = dynamic?.background ?: Color(palette.background),
        cardSurface = dynamic?.surface ?: Color(palette.surface),
        textPrimary = foreground,
        textSecondary = secondaryForeground,
        cardAlpha = if (glass) if (dark) 0.45f else 0.58f else 1f,
        canvasContainerAlpha = if (glass) 0.85f else 1f,
        borderColors = if (glass) listOf(Color.White.copy(alpha = 0.72f), Color(0x59778FAE))
            else listOf(foreground.copy(alpha = if (dark) 0.18f else 0.22f)),
        accentColor = accent,
        fretboardBg = board,
        fretWireColor = (if (board.luminance() < 0.32f) Color.White else Color.Black).copy(alpha = 0.28f),
        inlayDotColor = (if (board.luminance() < 0.32f) Color.White else Color.Black).copy(alpha = 0.14f),
        stringColor = if (style == AppThemeStyle.CLASSIC_STUDIO) {
            if (dark) Color(0xFFC08D5D) else Color(0xFF806342)
        } else if (board.luminance() < 0.32f) Color(0xFFB8C7D4) else Color(0xFF606B79),
        ambientColors = if (!glass) emptyList() else if (dark)
            listOf(Color(0xFF154943), Color(0xFF263554), Color(0xFF442E47), Color(0xFF6C354D))
        else listOf(Color(0xFFA2D8D1), Color(0xFFB5CEF0), Color(0xFFC0ACDB), Color(0xFFE2B4C8))
    )
    val scheme = dynamic ?: (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = tokens.accentColor,
        onPrimary = if (dark) Color(0xFF10151B) else Color.White,
        secondary = tokens.accentColor,
        onSecondary = if (dark) Color(0xFF10151B) else Color.White,
        tertiary = tokens.accentColor,
        onTertiary = if (dark) Color(0xFF10151B) else Color.White,
        background = tokens.backgroundBase,
        onBackground = tokens.textPrimary,
        surface = tokens.cardSurface,
        onSurface = tokens.textPrimary,
        onSurfaceVariant = tokens.textSecondary,
        secondaryContainer = tokens.accentColor.copy(alpha = 0.16f),
        onSecondaryContainer = tokens.textPrimary,
        tertiaryContainer = tokens.accentColor.copy(alpha = 0.16f),
        onTertiaryContainer = tokens.textPrimary
    )
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalFretLogicTheme provides tokens,
            LocalReducedGraphicsEffects provides reduced,
            LocalContentColor provides tokens.textPrimary,
            LocalGlassMotion provides glassMotion
        ) {
            content(tokens)
        }
    }
}

internal val LocalGlassMotion = staticCompositionLocalOf { true }

@Composable
fun LiquidGlassBackdrop(modifier: Modifier = Modifier) {
    val tokens = LocalFretLogicTheme.current
    val reduced = LocalReducedGraphicsEffects.current
    if (tokens.ambientColors.isEmpty()) {
        Box(modifier.background(tokens.backgroundBase))
        return
    }
    val motionEnabled = !reduced && LocalGlassMotion.current
    val intensity = if (motionEnabled) {
        val transition = rememberInfiniteTransition(label = "Glass lighting")
        transition.animateFloat(
            0.68f, 0.94f, infiniteRepeatable(tween(6500), RepeatMode.Reverse), label = "Light intensity"
        )
    } else null
    val colorFlow = if (motionEnabled) {
        val transition = rememberInfiniteTransition(label = "Macaron background flow")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = (2 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                tween(12_000, easing = androidx.compose.animation.core.LinearEasing),
                RepeatMode.Restart
            ),
            label = "Macaron ambient colors"
        )
    } else null
    Box(modifier.background(tokens.backgroundBase)) {
        Box(
            Modifier.fillMaxSize()
                .then(if (!reduced && Build.VERSION.SDK_INT >= 31) Modifier.blur(32.dp) else Modifier)
                .drawWithCache {
                    val colors = tokens.ambientColors
                    val shader = if (Build.VERSION.SDK_INT >= 33) {
                        RuntimeShader(MACARON_BACKGROUND_SHADER).apply {
                            setFloatUniform("resolution", size.width, size.height)
                            setFloatUniform("color0", colors[0].red, colors[0].green, colors[0].blue)
                            setFloatUniform("color1", colors[1].red, colors[1].green, colors[1].blue)
                            setFloatUniform("color2", colors[2].red, colors[2].green, colors[2].blue)
                            setFloatUniform("color3", colors[3].red, colors[3].green, colors[3].blue)
                            setFloatUniform("baseColor",
                                tokens.backgroundBase.red, tokens.backgroundBase.green, tokens.backgroundBase.blue)
                        }
                    } else null
                    val paint = if (Build.VERSION.SDK_INT >= 33 && shader != null) {
                        Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader }
                    } else null
                    onDrawBehind {
                        if (Build.VERSION.SDK_INT >= 33 && drawContext.canvas.nativeCanvas.isHardwareAccelerated &&
                            shader != null && paint != null
                        ) {
                            shader.setFloatUniform("phase", colorFlow?.value ?: 0f)
                            drawContext.canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint)
                        } else {
                            val phase = colorFlow?.value ?: 0f
                            val axis = Offset(cos(phase), sin(phase))
                            val crossAxis = Offset(-axis.y, axis.x)
                            val center = Offset(
                                size.width * (0.5f + 0.16f * sin(phase)),
                                size.height * (0.5f + 0.16f * cos(phase * 2f))
                            )
                            val span = size.maxDimension * 0.78f
                            val opacity = if (colorFlow == null) 0.84f else 0.68f
                            val firstField = Brush.linearGradient(
                                0f to colors[0],
                                0.24f to colors[3],
                                0.5f to colors[1],
                                0.76f to colors[2],
                                1f to colors[0],
                                start = center - axis * span,
                                end = center + axis * span
                            )
                            val secondField = Brush.linearGradient(
                                0f to colors[2],
                                0.32f to colors[0],
                                0.68f to colors[3],
                                1f to colors[1],
                                start = center - crossAxis * span,
                                end = center + crossAxis * span
                            )
                            drawRect(firstField, alpha = opacity)
                            drawRect(secondField, alpha = if (colorFlow == null) 0f else 0.22f)
                        }
                    }
                }
        )
    }
}

private const val MACARON_BACKGROUND_SHADER = """
    uniform float2 resolution;
    uniform float phase;
    uniform float3 color0;
    uniform float3 color1;
    uniform float3 color2;
    uniform float3 color3;
    uniform float3 baseColor;

    float hash(float2 point) {
        return fract(sin(dot(point, float2(127.1, 311.7))) * 43758.5453);
    }

    float smoothNoise(float2 point) {
        float2 cell = floor(point);
        float2 fraction = fract(point);
        fraction = fraction * fraction * (3.0 - 2.0 * fraction);
        float lower = mix(hash(cell), hash(cell + float2(1.0, 0.0)), fraction.x);
        float upper = mix(hash(cell + float2(0.0, 1.0)), hash(cell + float2(1.0, 1.0)), fraction.x);
        return mix(lower, upper, fraction.y);
    }

    half4 main(float2 coordinate) {
        float2 point = coordinate / resolution;
        float2 driftA = float2(cos(phase), sin(phase));
        float2 driftB = float2(cos(2.0 * phase + 1.7), sin(3.0 * phase + 2.3));
        float2 driftC = float2(sin(4.0 * phase + 0.9), cos(5.0 * phase + 0.4));

        float2 firstWarp = float2(
            smoothNoise(point * 1.18 + driftA * 0.76),
            smoothNoise(point * 1.37 + driftB * 0.71 + 5.1)
        );
        float2 firstLayer = point * 1.28 + (firstWarp - 0.5) * 3.1;
        float2 secondWarp = float2(
            smoothNoise(firstLayer * 1.21 + driftC * 1.13 + 9.7),
            smoothNoise(firstLayer.yx * 1.09 - driftA * 1.07 + 14.2)
        );
        float2 warped = firstLayer + (secondWarp - 0.5) * 2.5;

        float pinkBlue = smoothNoise(warped * 1.17 + driftB * 0.83);
        float cyanGreen = smoothNoise(warped.yx * 1.31 - driftC * 0.92 + 11.6);
        float warmCool = smoothNoise(
            (warped + float2(pinkBlue, cyanGreen) * 0.72) * 0.91 + driftA * 0.57 + 19.3
        );
        float blend = smoothNoise(warped * 0.67 + float2(cyanGreen, pinkBlue) * 1.16 - driftB * 0.48);

        half3 cyanBlueField = mix(half3(color0), half3(color1), half(pinkBlue));
        half3 purplePinkField = mix(half3(color2), half3(color3), half(cyanGreen));
        half3 field = mix(
            mix(cyanBlueField, purplePinkField, half(blend)),
            mix(purplePinkField, cyanBlueField, half(warmCool)),
            half(smoothstep(0.16, 0.84, warmCool))
        );
        field = mix(half3(baseColor), field, half(0.72 + 0.20 * blend));
        return half4(field, 1.0);
    }
"""

@Composable
fun GlassSurface(modifier: Modifier = Modifier, canvas: Boolean = false, content: @Composable () -> Unit) {
    val tokens = LocalFretLogicTheme.current
    val shape = RoundedCornerShape(8.dp)
    val alpha = if (canvas) tokens.canvasContainerAlpha else tokens.cardAlpha
    val border = tokens.borderColors
    val borderModifier = if (border.size == 1) Modifier.border(1.dp, border.first(), shape)
    else Modifier.border(
        1.2.dp, Brush.linearGradient(border, start = Offset.Zero, end = Offset(420f, 420f)), shape
    )
    val background = if (tokens.style == AppThemeStyle.LIQUID_GLASS && !canvas) {
        val frost = Color.White.copy(alpha = if (tokens.isDarkChrome) 0.14f else 0.39f)
        Modifier.background(Brush.verticalGradient(listOf(frost, tokens.cardSurface.copy(alpha = alpha))))
    } else Modifier.background(tokens.cardSurface.copy(alpha = alpha))
    Box(modifier.clip(shape).then(background).then(borderModifier)) { content() }
}
