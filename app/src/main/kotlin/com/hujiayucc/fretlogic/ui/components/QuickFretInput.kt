package com.hujiayucc.fretlogic.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.ui.score.tablatureDurationOptions
import com.hujiayucc.fretlogic.ui.shared.OptionMenu

internal data class InlineFretEntry(
    val id: Int, val score: TablatureScore, val measure: Int, val tick: Int, val stringNumber: Int,
    val field: TextFieldState = TextFieldState()
)

internal fun TablatureScore.nextEmptyStep(
    measure: Int, tick: Int, string: Int, delta: Int
): Pair<Int, Int>? {
    if (measure !in 1..measureCount || tick !in 0 until measureTicks || string !in 1..6 || delta == 0) return null
    val next = (measure - 1L) * measureTicks + tick + delta
    if (next < 0L || next >= measureCount.toLong() * measureTicks) return null
    val bar = (next / measureTicks).toInt() + 1
    val step = (next % measureTicks).toInt()
    if (events.any { event ->
            event.measure == bar && event.startTick == step && event.notes.any { it.stringNumber == string }
        }) return null
    return bar to step
}

@Composable
internal fun QuickFretInput(
    entry: InlineFretEntry, limit: Int, timed: Boolean, duration: Int, onDuration: (Int) -> Unit,
    onInvalid: (Int) -> Unit, commit: (String, Pair<Int, Int>?) -> Unit,
    expand: ((String) -> Unit)?, cancel: () -> Unit, modifier: Modifier, height: (Int) -> Unit
) {
    val score = entry.score
    val value = entry.field.text.toString().uppercase()
    val valid = validInlineFret(value, limit)
    val request = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val input = stringResource(R.string.score_cell_input_fret)
    val limitHandler by rememberUpdatedState(onInvalid)
    val validate = remember(limit) {
        InputTransformation {
            val upper = asCharSequence().toString().uppercase()
            if (upper.isEmpty() || validInlineFret(upper, limit)) {
                if (asCharSequence().toString() != upper) replace(0, length, upper)
            } else {
                if ((upper.toIntOrNull() ?: 0) > limit) limitHandler(limit)
                revertAllChanges()
            }
        }
    }
    val options = tablatureDurationOptions(score, entry.tick)
    val before = remember(entry, duration) { score.nextEmptyStep(entry.measure, entry.tick, entry.stringNumber, -duration) }
    val after = remember(entry, duration) { score.nextEmptyStep(entry.measure, entry.tick, entry.stringNumber, duration) }
    LaunchedEffect(entry.id) {
        request.requestFocus()
        keyboard?.show()
    }
    Surface(modifier.onSizeChanged { height(it.height) }, shape = MaterialTheme.shapes.large,
        shadowElevation = 4.dp, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(horizontal = 8.dp)) {
            val beat = score.beatPositionLabel(entry.tick)
            Text(stringResource(R.string.score_cell_location, entry.measure, beat, entry.stringNumber),
                style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 6.dp),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                BasicTextField(state = entry.field, modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    .focusRequester(request).semantics { contentDescription = input }.padding(vertical = 10.dp),
                    lineLimits = TextFieldLineLimits.SingleLine, inputTransformation = validate,
                    textStyle = MaterialTheme.typography.titleLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    onKeyboardAction = { if (valid) commit(value, null) },
                    decorator = { inner ->
                        Box(contentAlignment = Alignment.Center) {
                            if (value.isEmpty()) Text("0–" + limit, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            inner()
                        }
                    })
                if (valid) WorkbenchIconButton(WorkbenchIcon.Check, stringResource(R.string.score_apply_fret)) { commit(value, null) }
                else {
                    val quickX = stringResource(R.string.score_chord_quick_x)
                    TextButton({ commit("X", null) }, Modifier.size(48.dp).semantics { contentDescription = quickX },
                        contentPadding = PaddingValues(0.dp)) { Text("X") }
                    val muted = stringResource(R.string.score_import_art_dead)
                    TextButton({ commit("×", null) }, Modifier.size(48.dp).semantics { contentDescription = muted },
                        contentPadding = PaddingValues(0.dp)) { Text("×") }
                }
                if (expand != null) WorkbenchIconButton(WorkbenchIcon.More, stringResource(R.string.tab_choose_technique)) { expand(value) }
                WorkbenchIconButton(WorkbenchIcon.Close, stringResource(R.string.label_cancel), onClick = cancel)
            }
            if (timed) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                WorkbenchIconButton(WorkbenchIcon.Back, stringResource(R.string.ui_prev_step), enabled = before != null) {
                    if (before != null) commit(value, before)
                }
                WorkbenchIconButton(WorkbenchIcon.Forward, stringResource(R.string.ui_next_step), enabled = after != null) {
                    if (after != null) commit(value, after)
                }
                if (options.isNotEmpty()) Row(
                    Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val selected = options.firstOrNull { it.first == duration }?.second
                        ?: pluralStringResource(R.plurals.score_note_duration_ticks, duration, duration)
                    val label = stringResource(R.string.score_import_tab_duration)
                    OptionMenu("$label · $selected", options.map { it.second }) { onDuration(options[it].first) }
                }
            }
        }
    }
}
