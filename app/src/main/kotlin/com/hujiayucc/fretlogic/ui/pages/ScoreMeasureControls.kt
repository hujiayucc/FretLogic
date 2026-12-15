package com.hujiayucc.fretlogic.ui.pages

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.hujiayucc.fretlogic.ui.shared.OptionMenu
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationMarkKind
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationScoreMark
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.model.ChordVoicing
import com.hujiayucc.fretlogic.ui.components.WorkbenchGlyph
import com.hujiayucc.fretlogic.ui.components.WorkbenchIcon
import com.hujiayucc.fretlogic.ui.components.displayLabel

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SelectedMeasureFooter(
    tab: TablatureScore,
    measure: Int,
    capo: Int,
    referenceChordVoicings: Map<String, ChordVoicing>,
    hasClipboard: Boolean,
    canPlayFromMeasure: Boolean,
    canDeleteMeasure: Boolean,
    onEditCell: (TablatureCellPosition) -> Unit,
    onEditChord: (TablatureChordPosition) -> Unit,
    onEditNumberedNotationMark: ((NumberedNotationScoreMark?) -> Unit)?,
    onEditInstruments: (Int) -> Unit,
    onEnterMultiSelect: (Int) -> Unit,
    onPasteAfter: (Int) -> Unit,
    onPasteReplace: (Int) -> Unit,
    onPlayFromMeasure: (Int) -> Unit,
    onRequestDeleteMeasure: (Int) -> Unit
) {
    val measureMarks = tab.chordMarksInMeasure(measure)
    val numberedNotationMarks = tab.numberedNotationMarks.filter { it.measure == measure }
    val openingMark = tab.effectiveChordMarkFor(measure, 0)
    val openingVoicing = openingMark?.let { referenceChordVoicings[it.chordSymbol] }
    val fingeringCompact = openingVoicing?.strings?.joinToString(" ") {
        it.displayFret(capo)?.toString() ?: "×"
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        val headerText = when {
            measureMarks.size > 1 -> "${stringResource(R.string.score_import_tab_measure, measure)} · ${
                pluralStringResource(R.plurals.score_chord_measure_count, measureMarks.size, measureMarks.size)
            }"
            measureMarks.size == 1 -> {
                val soleMark = measureMarks.single()
                val soleVoicing = referenceChordVoicings[soleMark.chordSymbol]
                val soleFingering = soleVoicing?.strings?.joinToString(" ") {
                    it.displayFret(capo)?.toString() ?: "×"
                }
                if (soleFingering != null) {
                    "${stringResource(R.string.score_import_tab_measure, measure)} · ${
                        stringResource(R.string.score_chord_active_summary, soleMark.chordSymbol, soleFingering)
                    }"
                } else {
                    "${stringResource(R.string.score_import_tab_measure, measure)} · ${soleMark.chordSymbol}"
                }
            }
            openingMark != null && fingeringCompact != null ->
                "${stringResource(R.string.score_import_tab_measure, measure)} · ${
                    stringResource(R.string.score_chord_inherited_summary, openingMark.chordSymbol, fingeringCompact)
                }"
            openingMark != null ->
                "${stringResource(R.string.score_import_tab_measure, measure)} · ${openingMark.chordSymbol}"
            else -> stringResource(R.string.score_import_tab_measure, measure)
        }
        Text(headerText, style = MaterialTheme.typography.labelMedium)
        if (onEditNumberedNotationMark != null) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                numberedNotationMarks.forEach { mark ->
                    val position = if (
                        mark.kind == NumberedNotationMarkKind.REPEAT_END ||
                        mark.kind == NumberedNotationMarkKind.FINAL_BARLINE
                    ) {
                        stringResource(R.string.score_numbered_notation_mark_end_of_measure)
                    } else {
                        tab.beatPositionLabel(mark.startTick)
                    }
                    FilterChip(
                        selected = false,
                        onClick = { onEditNumberedNotationMark(mark) },
                        label = { Text("$position · ${mark.displayLabel()}") }
                    )
                }
                AssistChip(
                    onClick = { onEditNumberedNotationMark(null) },
                    leadingIcon = { WorkbenchGlyph(WorkbenchIcon.Plus, Modifier.size(18.dp)) },
                    label = { Text(stringResource(R.string.score_numbered_notation_mark_button)) }
                )
            }
        }
        if (measureMarks.isNotEmpty()) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                itemsIndexed(measureMarks) { _, mark ->
                    val beatLabel = tab.beatPositionLabel(mark.startTick)
                    FilterChip(
                        selected = false,
                        onClick = { onEditChord(TablatureChordPosition(measure, mark.startTick)) },
                        label = {
                            Text(stringResource(R.string.score_chord_beat_chip, beatLabel, mark.chordSymbol))
                        }
                    )
                }
                if (measureMarks.size < tab.measureTicks) {
                    item(key = "add_chord_$measure") {
                        AssistChip(
                            onClick = {
                                onEditChord(TablatureChordPosition(measure, tab.nextAvailableChordTick(measure)))
                            },
                            leadingIcon = { WorkbenchGlyph(WorkbenchIcon.Plus, Modifier.size(18.dp)) },
                            label = { Text(stringResource(R.string.score_chord_add)) }
                        )
                    }
                }
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            CellPositionSelector(tab, measure, onEditCell)
            if (measureMarks.isEmpty()) {
                TextButton(onClick = { onEditChord(TablatureChordPosition(measure, 0)) }) {
                    Text(stringResource(R.string.score_chord_add), maxLines = 1)
                }
            }
            TextButton(onClick = { onEditInstruments(measure) }) {
                Text(stringResource(R.string.score_instruments), maxLines = 1)
            }
            TextButton(onClick = { onEnterMultiSelect(measure) }) {
                Text(stringResource(R.string.score_multi_select), maxLines = 1)
            }
            if (hasClipboard) {
                TextButton(onClick = { onPasteAfter(measure) }) {
                    Text(stringResource(R.string.score_paste_after, measure), maxLines = 1)
                }
                TextButton(onClick = { onPasteReplace(measure) }) {
                    Text(stringResource(R.string.score_paste_replace_from, measure), maxLines = 1)
                }
            }
            if (canPlayFromMeasure) {
                TextButton(onClick = { onPlayFromMeasure(measure) }) {
                    Text(stringResource(R.string.score_play_from_measure, measure), maxLines = 1)
                }
            }
            if (canDeleteMeasure) {
                TextButton(onClick = { onRequestDeleteMeasure(measure) }) {
                    Text(
                        stringResource(R.string.score_delete_measure, measure),
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MultiMeasureSelectionBar(
    measureCount: Int,
    selectedMeasures: Set<Int>,
    onSelectAll: () -> Unit,
    onFillRange: () -> Unit,
    onEditInstruments: () -> Unit,
    onPractice: () -> Unit,
    onCopy: () -> Unit,
    onCut: () -> Unit,
    onClear: () -> Unit,
    onDelete: () -> Unit,
    onDone: () -> Unit
) {
    val hasSelection = selectedMeasures.isNotEmpty()
    val minSelected = selectedMeasures.minOrNull()
    val maxSelected = selectedMeasures.maxOrNull()
    val consecutive = minSelected != null && maxSelected != null && maxSelected - minSelected + 1 == selectedMeasures.size

    Column(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                pluralStringResource(R.plurals.score_multi_selected_count, selectedMeasures.size, selectedMeasures.size),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.align(Alignment.CenterVertically)
            )
            FilterChip(
                selected = selectedMeasures.size == measureCount && measureCount > 0,
                onClick = onSelectAll,
                label = { Text(stringResource(R.string.score_multi_select_all), maxLines = 1) }
            )
            if (minSelected != null && maxSelected != null && (maxSelected - minSelected + 1) > selectedMeasures.size) {
                AssistChip(
                    onClick = onFillRange,
                    label = { Text(stringResource(R.string.score_multi_select_range, minSelected, maxSelected), maxLines = 1) }
                )
            }
            TextButton(onClick = onDone) {
                Text(stringResource(R.string.score_multi_done), maxLines = 1)
            }
        }
        if (hasSelection && !consecutive) {
            Text(stringResource(R.string.practice_contiguous), style = MaterialTheme.typography.bodySmall)
        }
        com.hujiayucc.fretlogic.ui.shared.ChipRow {
            OutlinedButton(onClick = onEditInstruments, enabled = hasSelection) {
                Text(stringResource(R.string.score_instruments))
            }
            OutlinedButton(onClick = onPractice, enabled = consecutive) {
                Text(stringResource(R.string.practice_title))
            }
            OutlinedButton(onClick = onCopy, enabled = hasSelection) {
                Text(stringResource(R.string.score_multi_copy), maxLines = 1)
            }
            OutlinedButton(onClick = onCut, enabled = hasSelection) {
                Text(stringResource(R.string.score_multi_cut), maxLines = 1)
            }
            TextButton(onClick = onClear, enabled = hasSelection) {
                Text(stringResource(R.string.score_multi_clear), maxLines = 1)
            }
            TextButton(onClick = onDelete, enabled = hasSelection) {
                Text(
                    stringResource(R.string.score_multi_delete),
                    color = if (hasSelection) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                    maxLines = 1
                )
            }
        }
    }
}

/** An alternative to aiming at a specific string and tick on the staff. */
@Composable
private fun CellPositionSelector(tab: TablatureScore, measure: Int, choose: (TablatureCellPosition) -> Unit) {
    var open by remember(measure, tab) { mutableStateOf(false) }
    TextButton({ open = true }) { Text(stringResource(R.string.ui_note_position)) }
    if (!open) return
    val beats = remember(tab) { (0 until tab.measureTicks).map(tab::beatPositionLabel) }
    var tick by remember { mutableIntStateOf(0) }
    var stringNumber by remember { mutableIntStateOf(1) }
    val note = tab.events.asSequence().filter { it.measure == measure && it.startTick == tick }
        .flatMap { it.notes.asSequence() }.firstOrNull { it.stringNumber == stringNumber }
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(R.string.score_import_tab_measure, measure)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OptionMenu(stringResource(R.string.score_import_tab_beat) + " " + beats[tick], beats) { tick = it }
                OptionMenu(stringResource(R.string.score_import_tab_string) + " " + stringNumber, (1..6).map(Int::toString)) {
                    stringNumber = it + 1
                }
                if (note != null) {
                    val value = when {
                        note.chordReference -> stringResource(R.string.score_chord_reference_x)
                        note.art == "DEAD_NOTE" -> stringResource(R.string.score_import_art_dead)
                        else -> stringResource(R.string.score_import_tab_fret) + " " + note.fret
                    }
                    Text(value, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            TextButton({ open = false; choose(TablatureCellPosition(measure, tick, stringNumber)) }) {
                Text(stringResource(if (note == null) R.string.score_cell_add_note else R.string.score_cell_editor_title))
            }
        },
        dismissButton = { TextButton({ open = false }) { Text(stringResource(R.string.label_cancel)) } }
    )
}
