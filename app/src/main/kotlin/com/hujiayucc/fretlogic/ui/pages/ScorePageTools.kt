package com.hujiayucc.fretlogic.ui.pages

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.ui.components.WorkbenchIcon
import com.hujiayucc.fretlogic.ui.components.WorkbenchIconButton
import com.hujiayucc.fretlogic.ui.shared.ChipRow
import com.hujiayucc.fretlogic.ui.shared.LocalWorkbenchChrome
import kotlin.math.roundToInt

@Composable
internal fun ScoreHistoryButton(icon: WorkbenchIcon, label: Int, enabled: Boolean, perform: () -> Unit) {
    val title = stringResource(label)
    if (LocalWorkbenchChrome.current == null) {
        TextButton(perform, enabled = enabled) { Text(title) }
    } else {
        WorkbenchIconButton(icon, title, enabled = enabled, onClick = perform)
    }
}

@Composable
internal fun ZoomControls(zoom: Float, change: (Float) -> Unit) {
    val title = stringResource(R.string.ui_zoom_reset)
    val smaller = stringResource(R.string.ui_zoom_out)
    val larger = stringResource(R.string.ui_zoom_in)
    WorkbenchIconButton(WorkbenchIcon.Minus, smaller, enabled = zoom > 0.75f) {
        change((zoom - 0.1f).coerceAtLeast(0.75f))
    }
    TextButton({ change(1f) }, Modifier.semantics { contentDescription = title },
        contentPadding = PaddingValues(4.dp)) { Text((zoom * 100).roundToInt().toString() + "%") }
    WorkbenchIconButton(WorkbenchIcon.Plus, larger, enabled = zoom < 2f) {
        change((zoom + 0.1f).coerceAtMost(2f))
    }
}

/** Scale score geometry and its hit testing together. Menus, IME insets and buttons stay at system size. */
@Composable
internal fun ScoreViewport(
    zoom: Float, padding: PaddingValues, change: (Float) -> Unit,
    score: @Composable (Density, PaddingValues) -> Unit
) {
    val base = LocalDensity.current
    val latestZoom by rememberUpdatedState(zoom)
    val onZoom by rememberUpdatedState(change)
    Box(Modifier.fillMaxSize().pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            var scale = latestZoom
            var pinching = false
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.count { it.pressed } >= 2) {
                    pinching = true
                    scale = (scale * event.calculateZoom()).coerceIn(0.75f, 2f)
                    val stepped = (scale * 20).roundToInt() / 20f
                    if (stepped != latestZoom) onZoom(stepped)
                }
                if (pinching) event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
        }
    }) {
        val staffInsets = PaddingValues(top = padding.calculateTopPadding() / zoom, bottom = padding.calculateBottomPadding() / zoom)
        CompositionLocalProvider(LocalDensity provides Density(base.density * zoom, base.fontScale)) {
            score(base, staffInsets)
        }
    }
}

internal fun scoreToolWidth(available: Dp, fontScale: Float): Dp {
    val controls = (336.dp * fontScale.coerceIn(1f, 1.25f))
    return if (available >= controls + 544.dp) controls else 0.dp
}

@Composable
internal fun ScoreToolRow(wrap: Boolean, content: @Composable () -> Unit) {
    if (wrap) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically
        ) { content() }
    } else ChipRow { content() }
}

/** Keep a full-width staff on phones and a separately scrollable control column on large windows. */
@Composable
internal fun ScoreWorkspace(
    focus: Boolean,
    padding: PaddingValues,
    header: @Composable (inSidebar: Boolean) -> Unit,
    content: @Composable BoxScope.((@Composable () -> Unit)?) -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val tools = if (focus) 0.dp else scoreToolWidth(maxWidth, LocalDensity.current.fontScale)
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (tools > 0.dp) {
                Column(Modifier.width(tools).fillMaxHeight().padding(padding).verticalScroll(rememberScrollState())) {
                    header(true)
                }
            }
            Box(Modifier.weight(1f).fillMaxHeight()) {
                val inlineHeader: @Composable () -> Unit = { header(false) }
                content(if (focus || tools > 0.dp) null else inlineHeader)
            }
        }
    }
}
