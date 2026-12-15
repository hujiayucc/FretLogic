package com.hujiayucc.fretlogic.ui.workbench

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.ui.theme.LocalFretLogicTheme
import com.hujiayucc.fretlogic.ui.theme.LocalReducedGraphicsEffects
import com.hujiayucc.fretlogic.ui.theme.launcherIcon
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val LaunchEaseOut = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

@Composable
internal fun WorkbenchLaunchScreen(
    readyToDismiss: Boolean,
    onDismissed: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalFretLogicTheme.current
    val reduced = LocalReducedGraphicsEffects.current
    val density = LocalDensity.current
    val iconSize = 88.dp
    val icon = remember(tokens.style) { tokens.style.launcherIcon }

    val iconProgress = remember { Animatable(if (reduced) 1f else 0f) }
    val titleProgress = remember { Animatable(if (reduced) 1f else 0f) }
    val copyrightProgress = remember { Animatable(if (reduced) 1f else 0f) }
    val exitProgress = remember { Animatable(0f) }

    LaunchedEffect(reduced) {
        if (reduced) {
            iconProgress.snapTo(1f)
            titleProgress.snapTo(1f)
            copyrightProgress.snapTo(1f)
        } else {
            coroutineScope {
                launch {
                    iconProgress.animateTo(1f, tween(durationMillis = 400, easing = LaunchEaseOut))
                }
                launch {
                    delay(65L)
                    titleProgress.animateTo(1f, tween(durationMillis = 410, easing = LaunchEaseOut))
                }
                launch {
                    delay(130L)
                    copyrightProgress.animateTo(1f, tween(durationMillis = 400, easing = LaunchEaseOut))
                }
            }
        }
    }

    LaunchedEffect(readyToDismiss, reduced) {
        if (!readyToDismiss) return@LaunchedEffect
        if (!reduced) {
            exitProgress.animateTo(1f, tween(durationMillis = 180, easing = LaunchEaseOut))
        }
        onDismissed()
    }

    BackHandler(enabled = true) {}

    val appName = stringResource(R.string.app_name)
    val copyright = stringResource(R.string.launch_copyright)
    val iconShape = RoundedCornerShape(22.dp)
    val shadowColor = Color.Black.copy(alpha = if (tokens.isDarkChrome) 0.42f else 0.14f)
    val iconShadowPx = with(density) { 10.dp.toPx() }
    val iconOffsetPx = with(density) { 16.dp.toPx() }
    val titleOffsetPx = with(density) { 18.dp.toPx() }
    val copyrightOffsetPx = with(density) { 10.dp.toPx() }
    val ambientColors = tokens.ambientColors
    val baseBg = tokens.backgroundBase

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                val exit = exitProgress.value
                alpha = 1f - exit
                val scale = if (reduced) 1f else 1f + 0.035f * exit
                scaleX = scale
                scaleY = scale
            }
            .background(baseBg)
            .drawWithCache {
                val primaryGlow = ambientColors.getOrNull(0)
                val secondaryGlow = ambientColors.getOrNull(2) ?: primaryGlow
                val glow1 = primaryGlow?.let { color ->
                    Brush.radialGradient(
                        colors = listOf(color.copy(alpha = 0.55f), Color.Transparent),
                        center = Offset(size.width * 0.22f, size.height * 0.24f),
                        radius = size.maxDimension * 0.65f
                    )
                }
                val glow2 = secondaryGlow?.let { color ->
                    Brush.radialGradient(
                        colors = listOf(color.copy(alpha = 0.48f), Color.Transparent),
                        center = Offset(size.width * 0.80f, size.height * 0.76f),
                        radius = size.maxDimension * 0.70f
                    )
                }
                onDrawBehind {
                    if (glow1 != null) drawRect(glow1)
                    if (glow2 != null) drawRect(glow2)
                }
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                    }
                }
            }
            .semantics { contentDescription = appName }
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .offset(y = (-12).dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(iconSize)
                    .graphicsLayer {
                        val p = iconProgress.value
                        alpha = p
                        val scale = 0.88f + 0.12f * p
                        scaleX = scale
                        scaleY = scale
                        translationY = (1f - p) * iconOffsetPx
                        shadowElevation = iconShadowPx * p
                        shape = iconShape
                        clip = true
                        ambientShadowColor = shadowColor
                        spotShadowColor = shadowColor
                    }
                    .background(colorResource(icon.background))
            ) {
                Image(
                    painter = painterResource(icon.foreground),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Text(
                text = appName,
                color = tokens.textPrimary,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.sp
                ),
                modifier = Modifier.graphicsLayer {
                    val p = titleProgress.value
                    alpha = p
                    translationY = (1f - p) * titleOffsetPx
                }
            )
        }

        Text(
            text = copyright,
            color = tokens.textSecondary.copy(alpha = 0.72f),
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.4.sp),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 24.dp)
                .graphicsLayer {
                    val p = copyrightProgress.value
                    alpha = p
                    translationY = (1f - p) * copyrightOffsetPx
                }
        )
    }
}
