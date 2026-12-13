package com.hujiayucc.fretlogic.ui.pages

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset
import com.hujiayucc.fretlogic.core.audio.playback.soundBank
import com.hujiayucc.fretlogic.core.theory.model.InstrumentId
import com.hujiayucc.fretlogic.core.theory.model.orderedInstruments
import com.hujiayucc.fretlogic.ui.shared.instrumentName

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ScoreInstrumentSheet(
    measures: Set<Int>,
    initial: List<InstrumentId>?,
    global: SoundBankPreset,
    canPreview: Boolean,
    onPreview: (List<InstrumentId>) -> Unit,
    onApply: (List<InstrumentId>) -> Unit,
    onDismiss: () -> Unit
) {
    // null represents a mixed selection: opening the sheet must not implicitly clear it.
    var pending by remember(measures, initial) { mutableStateOf(initial) }
    val sheet = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
            .navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val scope = measures.singleOrNull()?.let { stringResource(R.string.score_import_tab_measure, it) }
                ?: pluralStringResource(R.plurals.score_multi_selected_count, measures.size, measures.size)
            Text("${stringResource(R.string.score_instruments)} · $scope", style = MaterialTheme.typography.titleLarge)
            Text(when {
                pending == null -> stringResource(R.string.score_instruments_mixed)
                pending.isNullOrEmpty() -> stringResource(R.string.score_instruments_follow, stringResource(global.instrumentName))
                else -> stringResource(R.string.score_instruments_hint)
            }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (id in InstrumentId.entries) {
                val selected = id in pending.orEmpty()
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(selected, role = Role.Checkbox) { checked ->
                    val current = pending.orEmpty()
                    pending = if (checked) (current + id).orderedInstruments() else current - id
                }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Checkbox(checked = selected, onCheckedChange = null)
                    Text(stringResource(id.soundBank.instrumentName))
                }
            }
            HorizontalDivider()
            TextButton(onClick = { onApply(emptyList()) }, enabled = initial == null || initial.isNotEmpty() || !pending.isNullOrEmpty()) {
                Text(stringResource(R.string.score_instruments_reset))
            }
            FlowRow(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                OutlinedButton(onClick = { onPreview(pending.orEmpty()) }, enabled = canPreview && pending != null) {
                    Text(stringResource(R.string.label_listen))
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.label_cancel)) }
                Button(onClick = { onApply(pending.orEmpty()) }, enabled = pending != null && pending != initial) {
                    Text(stringResource(R.string.label_apply))
                }
            }
        }
    }
}
