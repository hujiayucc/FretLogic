package com.hujiayucc.fretlogic.ui.pages

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.audio.playback.PracticeConfig
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.ui.components.FretSlider
import com.hujiayucc.fretlogic.workbench.AudioDraft
import kotlin.math.roundToInt
import kotlin.math.roundToLong

internal fun TablatureScore.audioRange(draft: AudioDraft, first: Int, last: Int, lead: Boolean = false): LongRange {
    val beat = 60.0 / bpm
    val bar = measureTicks * beat / ticksPerBeat
    val duration = (draft.raw.durationSec * 1000).roundToLong()
    fun ms(seconds: Double) = ((seconds + draft.config.gridOffsetSec) * 1000).roundToLong().coerceIn(0, duration)
    return ms(first * bar - if (lead) beat * 4 / beatUnit else 0.0)..ms((last + 1) * bar)
}

@Composable
private fun PracticeSetting(label: Int, value: Int, min: Int, max: Int, change: (Int) -> Unit) {
    Row {
        TextButton({ change(value - 1) }, enabled = value > min) { Text("−") }
        TextButton({ change(value + 1) }, enabled = value < max) { Text("+") }
        Text(stringResource(label) + "  " + value, Modifier.padding(top = 12.dp))
    }
    if (max - min > 10) FretSlider(value.toFloat(), { change(it.roundToInt()) },
        valueRange = min.toFloat()..max.toFloat())
}

@Composable
internal fun PracticeDialog(
    bars: Int, selection: Set<Int>, bpm: Int, tab: TablatureScore?, draft: AudioDraft?,
    countIn: Boolean, close: () -> Unit, start: (PracticeConfig, Boolean) -> Unit
) {
    var first by remember { mutableIntStateOf(selection.minOrNull() ?: 1) }
    var last by remember { mutableIntStateOf(selection.maxOrNull() ?: bars) }
    var dual by remember { mutableStateOf(false) }
    val max = if (dual) bpm else if (tab == null) 200 else 240
    val min = if (dual) (bpm + 1) / 2 else 40
    var initial by remember(dual) { mutableIntStateOf((bpm * 0.7).roundToInt().coerceIn(min, max)) }
    var target by remember(dual) { mutableIntStateOf(bpm.coerceIn(min, max)) }
    var repeats by remember { mutableIntStateOf(3) }
    var step by remember { mutableIntStateOf(5) }
    var intro by remember { mutableStateOf(countIn) }
    val range = if (draft != null && tab != null) tab.audioRange(draft, first - 1, last - 1) else null
    AlertDialog(onDismissRequest = close, title = { Text(stringResource(R.string.practice_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (!draft?.raw?.sourceUri.isNullOrBlank()) Row {
                    Checkbox(dual, { dual = it })
                    Text(stringResource(R.string.practice_dual), Modifier.padding(top = 12.dp))
                }
                PracticeSetting(R.string.practice_from, first, 1, last) { first = it }
                PracticeSetting(R.string.practice_to, last, first, bars) { last = it }
                PracticeSetting(R.string.practice_initial, initial, min, max) { initial = it; target = maxOf(target, it) }
                PracticeSetting(R.string.practice_target, target, initial, max) { target = it }
                PracticeSetting(R.string.practice_repeat, repeats, 1, 20) { repeats = it }
                PracticeSetting(R.string.practice_step, step, 0, 20) { step = it }
                if (!dual) Row {
                    Checkbox(intro, { intro = it })
                    Text(stringResource(R.string.label_count_in, 1), Modifier.padding(top = 12.dp))
                }
            }
        }, confirmButton = {
            TextButton({ start(PracticeConfig(first - 1, last - 1, initial, target, repeats, step, intro && !dual), dual) },
                enabled = !dual || (range != null && range.last > range.first)) { Text(stringResource(R.string.label_play)) }
        }, dismissButton = { TextButton(close) { Text(stringResource(R.string.label_cancel)) } })
}

@Composable
internal fun ReviewControls(
    bars: List<com.hujiayucc.fretlogic.core.transcribe.mapping.ReviewBar>, pending: Set<Int>,
    mark: (Set<Int>, Boolean) -> Unit, play: (Int) -> Unit
) {
    var ordered by remember { mutableStateOf(true) }
    val items = remember(bars, ordered) { if (ordered) bars.sortedBy { it.measure } else bars }
    var selected by remember(bars) { mutableIntStateOf(items.firstOrNull { it.measure in pending }?.measure ?: items.first().measure) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val index = items.indexOfFirst { it.measure == selected }.coerceAtLeast(0)
    val current = items[index]
    LaunchedEffect(index) { listState.animateScrollToItem(index) }
    fun jump(delta: Int) {
        val next = (1..items.size).map { items[Math.floorMod(index + it * delta, items.size)] }
            .firstOrNull { it.measure in pending && it != current }
            ?: items[Math.floorMod(index + delta, items.size)]
        selected = next.measure
        play(selected)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(ordered, { ordered = true }, label = { Text(stringResource(R.string.review_order)) })
        FilterChip(!ordered, { ordered = false }, label = { Text(stringResource(R.string.review_priority)) })
    }
    androidx.compose.foundation.lazy.LazyRow(state = listState, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(items.size, key = { items[it].measure }) { i ->
            val bar = items[i]
            FilterChip(bar.measure == selected, { selected = bar.measure; play(selected) }, label = {
                Text(stringResource(R.string.review_item, bar.measure, bar.count) + if (bar.measure in pending) "" else " ✓")
            })
        }
    }
    Row {
        TextButton({ jump(-1) }) { Text(stringResource(R.string.review_prev)) }
        TextButton({ mark(current.sources, selected in pending) }) {
            Text(stringResource(if (selected in pending) R.string.review_done else R.string.review_undo))
        }
        TextButton({ jump(1) }) { Text(stringResource(R.string.review_next)) }
    }
}
