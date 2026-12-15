package com.hujiayucc.fretlogic.ui.pages

import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import com.hujiayucc.fretlogic.ui.theme.LocalReducedGraphicsEffects
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import com.hujiayucc.fretlogic.ui.shared.ChipRow
import com.hujiayucc.fretlogic.ui.shared.Disclosure
import com.hujiayucc.fretlogic.ui.shared.NumberButton
import com.hujiayucc.fretlogic.ui.shared.rememberTickFeedback
import com.hujiayucc.fretlogic.ui.components.WorkbenchGlyph
import com.hujiayucc.fretlogic.ui.components.WorkbenchIcon
import com.hujiayucc.fretlogic.ui.components.WorkbenchIconButton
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
    val title = stringResource(label)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f))
        WorkbenchIconButton(WorkbenchIcon.Minus, "$title −1", enabled = value > min) { change(value - 1) }
        NumberButton(title, value, min..max, change = change)
        WorkbenchIconButton(WorkbenchIcon.Plus, "$title +1", enabled = value < max) { change(value + 1) }
    }
    if (max - min > 10) FretSlider(value.toFloat(), { change(it.roundToInt()) },
        modifier = Modifier.semantics { contentDescription = title; stateDescription = value.toString() },
        valueRange = min.toFloat()..max.toFloat())
}

@Composable
private fun PracticeCheckbox(label: Int, checked: Boolean, change: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(checked, role = Role.Checkbox, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Checkbox(checked, onCheckedChange = null)
        Text(stringResource(label))
    }
}

@Composable
internal fun PracticeDialog(
    bars: Int, selection: Set<Int>, bpm: Int, tab: TablatureScore?, draft: AudioDraft?,
    countIn: Boolean, currentBar: Int, close: () -> Unit, start: (PracticeConfig, Boolean) -> Unit
) {
    val current = currentBar.coerceIn(1, bars)
    val chosen = selection.filter { it in 1..bars }.toSet()
    var first by rememberSaveable { mutableIntStateOf(chosen.minOrNull() ?: current) }
    var last by rememberSaveable { mutableIntStateOf(chosen.maxOrNull() ?: current) }
    val linked = draft != null && tab != null && !draft.raw.sourceUri.isNullOrBlank()
    var useAudio by rememberSaveable { mutableStateOf(false) }
    val dual = useAudio && linked
    val max = if (dual) bpm else if (tab == null) 200 else 240
    val min = if (dual) maxOf(20, (bpm + 1) / 2) else 40
    var tempo by rememberSaveable { mutableIntStateOf((bpm * 0.7).roundToInt().coerceIn(min, max)) }
    var goal by rememberSaveable { mutableIntStateOf(bpm.coerceIn(min, max)) }
    val initial = tempo.coerceIn(min, max)
    val target = goal.coerceIn(initial, max)
    var repeats by rememberSaveable { mutableIntStateOf(3) }
    var step by rememberSaveable { mutableIntStateOf(5) }
    var intro by rememberSaveable { mutableStateOf(countIn) }
    val range = if (draft != null && tab != null) tab.audioRange(draft, first - 1, last - 1) else null
    val valid = !dual || (range != null && range.last > range.first)
    AlertDialog(onDismissRequest = close, title = { Text(stringResource(R.string.practice_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ChipRow {
                    if (chosen.size > 1) FilterChip(first == chosen.min() && last == chosen.max(),
                        { first = chosen.min(); last = chosen.max() }, { Text(stringResource(R.string.ui_selection)) })
                    FilterChip(first == current && last == current, { first = current; last = current },
                        { Text(stringResource(R.string.score_import_tab_measure, current)) })
                    if (bars > 1 && chosen.size != bars) FilterChip(first == 1 && last == bars,
                        { first = 1; last = bars }, { Text(stringResource(R.string.score_multi_select_all)) })
                }
                Text(stringResource(R.string.score_measure_range, first, last), style = MaterialTheme.typography.titleSmall)
                if (linked) PracticeCheckbox(R.string.practice_dual, dual) { useAudio = it }
                PracticeSetting(R.string.practice_initial, initial, min, max) { tempo = it; goal = maxOf(goal, it) }
                PracticeSetting(R.string.practice_target, target, initial, max) { goal = it }
                Disclosure(stringResource(R.string.ui_advanced), summary = stringResource(R.string.ui_ramp, repeats, step)) {
                    PracticeSetting(R.string.practice_from, first, 1, last) { first = it }
                    PracticeSetting(R.string.practice_to, last, first, bars) { last = it }
                    PracticeSetting(R.string.practice_repeat, repeats, 1, 20) { repeats = it }
                    PracticeSetting(R.string.practice_step, step, 0, 20) { step = it }
                    if (!dual) PracticeCheckbox(R.string.label_prebeat, intro) { intro = it }
                }
                if (!valid) Text(stringResource(R.string.practice_unavailable), color = MaterialTheme.colorScheme.error)
            }
        }, confirmButton = {
            TextButton({ start(PracticeConfig(first - 1, last - 1, initial, target, repeats, step, intro && !dual), dual) },
                enabled = valid) { Text(stringResource(R.string.label_play)) }
        }, dismissButton = { TextButton(close) { Text(stringResource(R.string.label_cancel)) } })
}

@Composable
internal fun PracticeStatus(
    plan: PracticeConfig, round: Int, tempo: Int, minimum: Int, paused: Boolean, canPause: Boolean,
    change: (Int) -> Boolean, toggle: () -> Unit, stop: () -> Unit
) {
    var pending by remember(plan, round) { mutableStateOf<Int?>(null) }
    val tick = rememberTickFeedback()
    val next = pending ?: tempo
    fun adjust(amount: Int) {
        val result = (next + amount).coerceIn(minimum, plan.targetBpm)
        if (result != next && change(result)) {
            pending = result
            tick()
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Text(stringResource(R.string.practice_status, plan.first + 1, plan.last + 1, round, tempo),
            style = MaterialTheme.typography.labelLarge)
        pending?.let { Text(stringResource(R.string.ui_next_round, it), style = MaterialTheme.typography.labelMedium) }
        LinearProgressIndicator(progress = { (tempo.toFloat() / plan.targetBpm).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
        ChipRow {
            val lower = stringResource(R.string.score_bpm_decrease) + " · " +
                stringResource(R.string.ui_next_round, maxOf(minimum, next - 5))
            val higher = stringResource(R.string.score_bpm_increase) + " · " +
                stringResource(R.string.ui_next_round, minOf(plan.targetBpm, next + 5))
            TextButton({ adjust(-5) }, Modifier.semantics { contentDescription = lower }, enabled = next > minimum) { Text("−5") }
            TextButton({ adjust(5) }, Modifier.semantics { contentDescription = higher }, enabled = next < plan.targetBpm) { Text("+5") }
            if (canPause) WorkbenchIconButton(if (paused) WorkbenchIcon.Play else WorkbenchIcon.Pause,
                stringResource(if (paused) R.string.ui_resume else R.string.transcribe_sync_pause),
                filled = true, onClick = toggle)
            WorkbenchIconButton(WorkbenchIcon.Stop, stringResource(R.string.label_stop), filled = true, onClick = stop)
        }
    }
}

@Composable
internal fun ReviewControls(
    bars: List<com.hujiayucc.fretlogic.core.transcribe.mapping.ReviewBar>, pending: Set<Int>,
    mark: (Set<Int>, Boolean) -> Unit, play: (Int) -> Unit
) {
    if (bars.isEmpty()) return
    val feedback = rememberTickFeedback()
    var ordered by remember { mutableStateOf(true) }
    val items = remember(bars, ordered) { if (ordered) bars.sortedBy { it.measure } else bars }
    var selected by remember(bars) { mutableIntStateOf(items.firstOrNull { it.measure in pending }?.measure ?: items.first().measure) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val index = items.indexOfFirst { it.measure == selected }.coerceAtLeast(0)
    val current = items[index]
    val reduced = LocalReducedGraphicsEffects.current
    LaunchedEffect(index, reduced) {
        if (reduced) listState.scrollToItem(index) else listState.animateScrollToItem(index)
    }
    fun jump(delta: Int) {
        val next = (1..items.size).map { items[Math.floorMod(index + it * delta, items.size)] }
            .firstOrNull { it.measure in pending && it != current }
            ?: items[Math.floorMod(index + delta, items.size)]
        selected = next.measure
        feedback()
        play(selected)
    }
    Text(stringResource(R.string.review_bars, pending.size), style = MaterialTheme.typography.labelLarge)
    ChipRow {
        FilterChip(ordered, { ordered = true }, label = { Text(stringResource(R.string.review_order)) })
        FilterChip(!ordered, { ordered = false }, label = { Text(stringResource(R.string.review_priority)) })
    }
    val checkedLabel = stringResource(R.string.review_done)
    androidx.compose.foundation.lazy.LazyRow(state = listState, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(items.size, key = { items[it].measure }) { i ->
            val bar = items[i]
            val checked = bar.measure !in pending
            FilterChip(
                selected = bar.measure == selected,
                onClick = { selected = bar.measure; play(selected) },
                label = { Text(stringResource(R.string.review_item, bar.measure, bar.count)) },
                modifier = Modifier.semantics { if (checked) stateDescription = checkedLabel },
                trailingIcon = if (checked) ({ WorkbenchGlyph(WorkbenchIcon.Check, Modifier.size(18.dp)) }) else null
            )
        }
    }
    ChipRow {
        TextButton({ jump(-1) }) { Text(stringResource(R.string.review_prev)) }
        TextButton({ feedback(); mark(current.sources, selected in pending) }) {
            Text(stringResource(if (selected in pending) R.string.review_done else R.string.review_undo))
        }
        TextButton({ jump(1) }) { Text(stringResource(R.string.review_next)) }
    }
}
