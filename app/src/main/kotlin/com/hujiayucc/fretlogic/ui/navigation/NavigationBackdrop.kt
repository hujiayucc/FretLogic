package com.hujiayucc.fretlogic.ui.navigation

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.data.BottomNavigationAppearance
import com.hujiayucc.fretlogic.ui.theme.LocalReducedGraphicsEffects

private val BottomNavigationAppearance.supportsLiveBackdrop: Boolean
    get() = when (this) {
        BottomNavigationAppearance.LIQUID_GLASS -> Build.VERSION.SDK_INT >= 33
        BottomNavigationAppearance.GAUSSIAN_BLUR -> Build.VERSION.SDK_INT >= 31
        else -> false
    }

@Composable
internal fun BottomNavigationAppearance.hasLiveBackdrop(): Boolean =
    supportsLiveBackdrop && !LocalReducedGraphicsEffects.current

internal class NavigationBackdropSource(val layer: GraphicsLayer) {
    var origin by mutableStateOf<Offset?>(null)
}

@Composable
internal fun rememberNavigationBackdropSource(): NavigationBackdropSource {
    val layer = rememberGraphicsLayer()
    return remember(layer) { NavigationBackdropSource(layer) }
}

internal fun Modifier.recordNavigationBackdrop(source: NavigationBackdropSource?): Modifier {
    if (source == null) return this
    return onGloballyPositioned { source.origin = it.positionInRoot() }.drawWithContent {
        if (drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
            source.layer.record { this@drawWithContent.drawContent() }
            drawLayer(source.layer)
        } else {
            drawContent()
        }
    }
}

/**
 * Replays the page and wallpaper into a small layer beneath the navigation buttons.
 * The padding allows the effect to sample past the edges of the bar.
 */
@Composable
internal fun Modifier.navigationBackdrop(
    appearance: BottomNavigationAppearance,
    backdrop: NavigationBackdropSource?,
    page: NavigationBackdropSource?
): Modifier {
    if (backdrop == null || !appearance.supportsLiveBackdrop || Build.VERSION.SDK_INT < 31) return this
    val gaussian = appearance == BottomNavigationAppearance.GAUSSIAN_BLUR
    val sample = rememberGraphicsLayer()
    var origin by remember { mutableStateOf<Offset?>(null) }
    return onGloballyPositioned { origin = it.positionInRoot() }.drawWithCache {
        val padding = (if (gaussian) 36.dp else 14.dp).roundToPx()
        val sampleSize = IntSize(size.width.toInt() + 2 * padding, size.height.toInt() + 2 * padding)
        val effect = if (gaussian) {
            val radius = 12.dp.toPx()
            RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
        } else if (Build.VERSION.SDK_INT >= 33) {
            glassLens(size.width, size.height, padding.toFloat(), density)
        } else null
        sample.renderEffect = effect?.asComposeRenderEffect()

        onDrawBehind {
            val lensOrigin = origin ?: return@onDrawBehind
            val backdropOrigin = backdrop.origin ?: return@onDrawBehind
            if (!drawContext.canvas.nativeCanvas.isHardwareAccelerated) return@onDrawBehind

            sample.record(size = sampleSize) {
                translate(padding + backdropOrigin.x - lensOrigin.x, padding + backdropOrigin.y - lensOrigin.y) {
                    drawLayer(backdrop.layer)
                }
                val pageOrigin = page?.origin
                if (pageOrigin != null) {
                    translate(padding + pageOrigin.x - lensOrigin.x, padding + pageOrigin.y - lensOrigin.y) {
                        drawLayer(page.layer)
                    }
                }
            }
            translate(-padding.toFloat(), -padding.toFloat()) { drawLayer(sample) }
        }
    }
}

@RequiresApi(33)
private fun glassLens(width: Float, height: Float, inset: Float, density: Float): RenderEffect {
    val shader = RuntimeShader(NAVIGATION_GLASS_SHADER)
    shader.setFloatUniform("glassSize", width, height)
    shader.setFloatUniform("inset", inset)
    shader.setFloatUniform("density", density)
    return RenderEffect.createRuntimeShaderEffect(shader, "scene")
}

private val NAVIGATION_GLASS_SHADER = """
    uniform shader scene;
    uniform float2 glassSize;
    uniform float inset;
    uniform float density;

    half4 main(float2 coord) {
        float2 p = coord - float2(inset);
        float radius = min(glassSize.x, glassSize.y) * 0.5;
        float2 center = float2(clamp(p.x, radius, glassSize.x - radius), glassSize.y * 0.5);
        float2 radial = p - center;
        float radialLength = length(radial);
        float depth = radius - radialLength;
        float bevelWidth = min(9.0 * density, radius);
        float refractionWidth = min(18.0 * density, radius);
        if (depth < 0.0 || depth >= refractionWidth) return half4(0.0);

        float2 normal = radial / max(radialLength, 0.01);
        float refraction = 1.0 - smoothstep(0.0, refractionWidth, depth);
        float2 refracted = coord - normal * (10.0 * density * refraction * refraction);
        half4 sceneColor = scene.eval(refracted);
        if (depth >= bevelWidth) return sceneColor * half(refraction);

        float bevel = 1.0 - smoothstep(0.0, bevelWidth, depth);
        float2 blur = normal * (1.35 * density * bevel);
        half4 glass = sceneColor * 0.5
            + (scene.eval(refracted - blur) + scene.eval(refracted + blur)) * 0.25;

        float light = dot(normal, float2(-0.52, -0.85));
        float rim = 1.0 - smoothstep(0.3 * density, 2.7 * density, depth);
        float reflection = rim * (0.10 + 0.34 * max(light, -0.54 * light));
        float shade = 0.06 * bevel * max(-light, 0.0);
        glass.rgb *= half(1.0 - shade);
        // Only refraction extends inward. Blur, shading and the rim use the original bevel.
        return sceneColor * half(refraction - bevel) + mix(glass, half4(1.0), half(reflection)) * half(bevel);
    }
""".trimIndent()
