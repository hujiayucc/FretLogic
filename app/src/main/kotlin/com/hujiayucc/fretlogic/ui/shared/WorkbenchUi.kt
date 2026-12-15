package com.hujiayucc.fretlogic.ui.shared

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import java.util.UUID
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.ui.components.WorkbenchGlyph
import com.hujiayucc.fretlogic.ui.components.WorkbenchIcon
import com.hujiayucc.fretlogic.ui.components.WorkbenchIconButton
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.application.AppContainer
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import com.hujiayucc.fretlogic.core.theory.util.PitchSpelling

internal val keyRoots = PitchSpelling.CIRCLE_OF_FIFTHS.map { it.majorPrimary }
internal val modeLabels = listOf(
    R.string.label_mode_major,
    R.string.label_mode_minor,
    R.string.label_mode_harmonic,
    R.string.label_mode_dorian,
    R.string.label_mode_mixolydian
)
internal val presetLabels = listOf(
    R.string.preset_pop_axis,
    R.string.preset_canon,
    R.string.preset_fifties_doowop,
    R.string.preset_jazz_ii_v_i,
    R.string.preset_minor_ii_v_i,
    R.string.preset_city_pop,
    R.string.preset_blues_12_bar,
    R.string.preset_andalusian,
    R.string.preset_vi_iv_i_v,
    R.string.preset_royal_road
)
internal val rhythmLabels = listOf(
    R.string.rhythm_folk,
    R.string.rhythm_ballad,
    R.string.rhythm_arpeggio,
    R.string.rhythm_bossa
)
internal val voiceLabels = listOf(R.string.label_ergonomics, R.string.label_strict_harmony)
private val tuningLabels = listOf(
    R.string.tuning_standard,
    R.string.tuning_drop_d,
    R.string.tuning_open_g,
    R.string.tuning_dadgad,
    R.string.tuning_half_step
)

internal val LocalWorkbenchPageActive = staticCompositionLocalOf { true }

private object RetainedPayloadStore {
    private const val MAX_ENTRIES = 16
    private val entries = object : LinkedHashMap<String, Any?>(MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Any?>?): Boolean = size > MAX_ENTRIES
    }

    @Synchronized
    fun <T> getOrPut(key: String, defaultValue: () -> T): T {
        @Suppress("UNCHECKED_CAST")
        return if (entries.containsKey(key)) entries[key] as T
        else defaultValue().also { entries[key] = it }
    }

    @Synchronized
    fun remove(key: String) {
        entries.remove(key)
    }
}

internal class RetainedStateHolder<T>(
    private val key: String,
    val state: MutableState<T>
) {
    var value: T
        get() = state.value
        set(v) { state.value = v }

    fun release() {
        RetainedPayloadStore.remove(key)
    }
}

/**
 * Retains large in-memory dialog state across configuration changes via a tiny UUID in the saved
 * Bundle, avoiding Android TransactionTooLargeException on large text/JSON payloads.
 */
@Composable
internal fun <T> rememberRetainedState(init: () -> T): RetainedStateHolder<T> {
    val key = rememberSaveable { UUID.randomUUID().toString() }
    return remember(key) {
        RetainedStateHolder(key, RetainedPayloadStore.getOrPut(key) { mutableStateOf(init()) })
    }
}

@Composable
internal fun tuningName(tuning: Tuning): String =
    tuning.presetId?.let { stringResource(tuningLabels[it.ordinal]) } ?: (tuning.customName ?: tuning.id)

@Composable
internal fun TuningMenu(container: AppContainer, tuning: Tuning, select: (Tuning?) -> Unit) {
    val tunings = TuningCatalog.builtInTunings + container.library.customTunings
    val options = tunings.map { tuningName(it) } + stringResource(R.string.label_custom_tuning)
    OptionMenu(tuningName(tuning), options) { select(tunings.getOrNull(it)) }
}

@Composable
internal fun OptionMenu(
    title: String,
    options: List<String>,
    modifier: Modifier = Modifier,
    icon: WorkbenchIcon? = null,
    iconOnly: Boolean = false,
    onSelect: (Int) -> Unit
) {
    val pageActive = LocalWorkbenchPageActive.current
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(pageActive) {
        if (!pageActive) open = false
    }
    Box(modifier) {
        if (iconOnly && icon != null) {
            WorkbenchIconButton(icon, title) { open = true }
        } else {
            TextButton({ open = true }, contentPadding = PaddingValues(horizontal = 7.dp, vertical = 4.dp)) {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (icon != null) WorkbenchGlyph(icon, Modifier.size(18.dp))
            }
        }
        DropdownMenu(open && pageActive, { open = false }) {
            options.forEachIndexed { index, label ->
                DropdownMenuItem(text = { Text(label) }, onClick = { open = false; onSelect(index) })
            }
        }
    }
}

@Composable
internal fun ChipRow(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

@Composable
internal fun InputDialog(
    title: String,
    initial: String,
    field: String,
    errorLabel: String,
    validate: (String) -> Boolean,
    onSave: (String) -> Unit,
    dismiss: () -> Unit
) {
    val pageActive = LocalWorkbenchPageActive.current
    var draft by rememberSaveable { mutableStateOf(initial) }
    val valid = validate(draft.trim())
    LaunchedEffect(pageActive) {
        if (!pageActive) dismiss()
    }
    if (pageActive) {
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text(title) },
            text = {
                OutlinedTextField(
                    draft,
                    { draft = it },
                    label = { Text(field) },
                    isError = draft.isNotBlank() && !valid,
                    supportingText = if (draft.isNotBlank() && !valid) ({ Text(errorLabel) }) else null
                )
            },
            confirmButton = {
                TextButton({ onSave(draft.trim()); dismiss() }, enabled = valid) {
                    Text(stringResource(R.string.label_apply))
                }
            },
            dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.label_cancel)) } }
        )
    }
}
