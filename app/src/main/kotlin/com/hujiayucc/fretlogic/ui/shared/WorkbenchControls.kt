package com.hujiayucc.fretlogic.ui.shared

import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.contentDescription
import com.hujiayucc.fretlogic.ui.theme.LocalFretLogicTheme
import com.hujiayucc.fretlogic.core.theory.model.ChordToneRole
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.ui.components.WorkbenchGlyph
import com.hujiayucc.fretlogic.ui.components.WorkbenchIcon
import com.hujiayucc.fretlogic.ui.theme.LocalReducedGraphicsEffects

internal val LocalWorkbenchHaptics = staticCompositionLocalOf { false }
internal val LocalWorkbenchWidth = staticCompositionLocalOf { 360.dp }

@Composable
internal fun rememberTickFeedback(): () -> Unit {
    val enabled = LocalWorkbenchHaptics.current
    val feedback = LocalHapticFeedback.current
    return remember(feedback, enabled) {
        { if (enabled) feedback.performHapticFeedback(HapticFeedbackType.SegmentTick) }
    }
}

/** The label and switch form one focusable control with a single change callback. */
@Composable
internal fun WorkbenchSwitch(
    checked: Boolean, change: (Boolean) -> Unit, enabled: Boolean = true,
    label: @Composable ColumnScope.() -> Unit
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val color = LocalContentColor.current
        CompositionLocalProvider(LocalContentColor provides if (enabled) color else color.copy(alpha = 0.38f)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp), content = label)
        }
        Switch(checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
internal fun Disclosure(
    title: String,
    initiallyOpen: Boolean = false,
    summary: String? = null,
    enabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    var open by rememberSaveable { mutableStateOf(initiallyOpen) }
    Disclosure(title, open, { open = it }, summary, enabled, content)
}

@Composable
internal fun Disclosure(
    title: String,
    open: Boolean,
    onOpenChange: (Boolean) -> Unit,
    summary: String? = null,
    enabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    val state = stringResource(if (open) R.string.ui_expanded else R.string.ui_collapsed)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { stateDescription = state }
            .clickable(enabled = enabled, role = Role.Button) { onOpenChange(!open) }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (summary != null && !open) Text(summary, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        WorkbenchGlyph(if (open) WorkbenchIcon.Up else WorkbenchIcon.Down)
    }
    val body: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
    if (LocalReducedGraphicsEffects.current) {
        if (open) body()
    } else {
        AnimatedVisibility(open, enter = expandVertically(tween(200)) + fadeIn(tween(150)),
            exit = shrinkVertically(tween(180)) + fadeOut(tween(130))) { body() }
    }
}

@Composable
internal fun NumberButton(
    label: String, value: Int, range: IntRange, modifier: Modifier = Modifier,
    display: String = value.toString(), enabled: Boolean = true, change: (Int) -> Unit
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    TextButton({ editing = true }, modifier.semantics { contentDescription = "$label · $value" },
        enabled = enabled, contentPadding = PaddingValues(horizontal = 6.dp)) {
        Text(display)
    }
    if (editing && enabled && LocalWorkbenchPageActive.current) {
        var text by rememberSaveable { mutableStateOf(value.toString()) }
        val input = text.toIntOrNull()
        val valid = input != null && input in range
        AlertDialog(onDismissRequest = { editing = false }, title = { Text(label) }, text = {
            OutlinedTextField(text, { if (it.length <= 8 && it.all(Char::isDigit)) text = it },
                label = { Text("${range.first} – ${range.last}") }, isError = !valid, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        }, confirmButton = {
            TextButton({ editing = false; if (input != null && input != value) change(input) }, enabled = valid) {
                Text(stringResource(R.string.label_apply))
            }
        }, dismissButton = {
            TextButton({ editing = false }) { Text(stringResource(R.string.label_cancel)) }
        })
    }
}

@Composable
internal fun ToolSelector(choices: List<String>, selected: Int, modifier: Modifier = Modifier, select: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tick = rememberTickFeedback()
    Row(modifier.horizontalScroll(rememberScrollState()).selectableGroup().clip(MaterialTheme.shapes.medium)
        .background(colors.surfaceContainerHigh).padding(2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        choices.forEachIndexed { index, name ->
            val active = index == selected
            Box(Modifier.clip(MaterialTheme.shapes.small)
                .background(if (active) colors.primaryContainer else colors.surfaceContainerHigh)
                .selectable(active, role = Role.RadioButton, onClick = {
                    if (!active) { tick(); select(index) }
                }).sizeIn(minWidth = 56.dp, minHeight = 48.dp).padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center) {
                Text(name, color = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
internal fun ChordToneLegend() {
    val legend = listOf(
        ChordToneRole.ROOT to R.string.tone_root,
        ChordToneRole.THIRD to R.string.tone_third,
        ChordToneRole.FIFTH to R.string.tone_fifth,
        ChordToneRole.SEVENTH to R.string.tone_seventh,
        ChordToneRole.TENSION to R.string.tone_tension
    )
    val tokens = LocalFretLogicTheme.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        legend.forEach { (role, name) ->
            val icon = when (role) {
                ChordToneRole.ROOT -> WorkbenchIcon.ToneRoot
                ChordToneRole.TENSION -> WorkbenchIcon.ToneTension
                else -> WorkbenchIcon.Tone
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                CompositionLocalProvider(LocalContentColor provides tokens.tone(role)) {
                    WorkbenchGlyph(icon, Modifier.size(16.dp), active = true)
                }
                Text(stringResource(name), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
