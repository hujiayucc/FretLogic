package com.hujiayucc.fretlogic.ui.pages

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.theory.model.Progression
import com.hujiayucc.fretlogic.ui.components.WorkbenchGlyph
import com.hujiayucc.fretlogic.ui.components.WorkbenchIcon
import com.hujiayucc.fretlogic.ui.shared.rememberTickFeedback
import com.hujiayucc.fretlogic.ui.theme.LocalReducedGraphicsEffects
import java.util.UUID
import kotlin.math.abs

internal fun Progression.moveBar(from: Int, to: Int): Progression {
    if (from == to || from !in bars.indices || to !in bars.indices) return this
    val next = bars.toMutableList()
    next.add(to, next.removeAt(from))
    return copy(bars = next)
}

internal fun Progression.duplicateBar(index: Int): Progression {
    if (index !in bars.indices) return this
    val next = bars.toMutableList()
    next.add(index + 1, bars[index].copy(id = UUID.randomUUID().toString()))
    return copy(bars = next)
}

private data class BarBounds(val start: Float, val width: Int) {
    val center get() = start + width / 2f
}

/** Commit only on drop. Cancelling a drag leaves both the music and the edit selection intact. */
@Composable
internal fun LabBars(
    progression: Progression, selected: Int, playing: Int?, select: (Int) -> Unit, move: (Int, Int) -> Unit
) {
    val bars = progression.bars
    val scroll = rememberScrollState()
    val bounds = remember(bars) { mutableMapOf<Int, BarBounds>() }
    val reduced = LocalReducedGraphicsEffects.current
    val tick = rememberTickFeedback()
    val currentMove by rememberUpdatedState(move)
    val currentTick by rememberUpdatedState(tick)
    var dragging by remember(bars) { mutableIntStateOf(-1) }
    var destination by remember(bars) { mutableIntStateOf(-1) }
    var pointer by remember(bars) { mutableFloatStateOf(0f) }
    var edgeSpeed by remember(bars) { mutableFloatStateOf(0f) }
    fun updateTarget() {
        val at = pointer + scroll.value
        val next = bounds.minByOrNull { abs(it.value.center - at) }?.key ?: return
        if (next != destination) { destination = next; currentTick() }
    }
    LaunchedEffect(dragging, edgeSpeed) {
        if (dragging < 0 || edgeSpeed == 0f) return@LaunchedEffect
        while (dragging >= 0) {
            withFrameNanos { }
            if (scroll.scrollBy(edgeSpeed) == 0f) break
            updateTarget()
        }
    }
    LaunchedEffect(selected, bars, scroll.viewportSize) {
        withFrameNanos { }
        val position = bounds[selected] ?: return@LaunchedEffect
        val delta = when {
            position.start < scroll.value -> position.start - scroll.value
            position.start + position.width > scroll.value + scroll.viewportSize ->
                position.start + position.width - scroll.value - scroll.viewportSize
            else -> 0f
        }
        val target = (scroll.value + delta).toInt().coerceIn(0, scroll.maxValue)
        if (reduced) scroll.scrollTo(target) else scroll.animateScrollTo(target)
    }
    val before = stringResource(R.string.ui_move_left)
    val after = stringResource(R.string.ui_move_right)
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        bars.forEachIndexed { index, bar ->
            key(bar.id, index) {
                val actions = buildList {
                    if (index > 0) add(CustomAccessibilityAction(before) { currentMove(index, index - 1); true })
                    if (index < bars.lastIndex) add(CustomAccessibilityAction(after) { currentMove(index, index + 1); true })
                }
                val drop = destination == index && dragging != index
                FilterChip(
                    selected = selected == index,
                    onClick = { select(index) },
                    modifier = Modifier.onPlaced {
                        bounds[index] = BarBounds(it.positionInParent().x, it.size.width)
                    }.zIndex(if (dragging == index) 1f else 0f).graphicsLayer {
                        if (dragging == index) {
                            translationX = pointer + scroll.value - (bounds[index]?.center ?: 0f)
                            alpha = 0.86f
                        }
                    }.semantics { customActions = actions }
                        .pointerInput(bars, index) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    dragging = index
                                    destination = index
                                    pointer = (bounds[index]?.center ?: 0f) - scroll.value
                                    currentTick()
                                },
                                onDragEnd = {
                                    val to = destination
                                    dragging = -1
                                    destination = -1
                                    edgeSpeed = 0f
                                    if (to in bars.indices && index != to) currentMove(index, to)
                                },
                                onDragCancel = { dragging = -1; destination = -1; edgeSpeed = 0f }
                            ) { change, delta ->
                                change.consume()
                                pointer = (pointer + delta.x).coerceIn(0f, scroll.viewportSize.toFloat())
                                edgeSpeed = when {
                                    pointer < 28.dp.toPx() -> -4.dp.toPx()
                                    pointer > scroll.viewportSize - 28.dp.toPx() -> 4.dp.toPx()
                                    else -> 0f
                                }
                                updateTarget()
                            }
                        },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = if (drop) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surface
                    ),
                    leadingIcon = if (playing == index) ({ WorkbenchGlyph(WorkbenchIcon.Audio, modifier = Modifier.size(16.dp)) }) else null,
                    label = { Text((index + 1).toString() + " · " + bar.chord.displayName()) }
                )
            }
        }
    }
}
