package com.hujiayucc.fretlogic.ui.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.engine.VoicingGenerator
import com.hujiayucc.fretlogic.core.theory.model.ChordQualitySpec
import com.hujiayucc.fretlogic.core.theory.model.ChordSpec
import com.hujiayucc.fretlogic.core.theory.model.ChordVoicing
import com.hujiayucc.fretlogic.core.theory.model.Progression
import com.hujiayucc.fretlogic.core.theory.model.ProgressionBar
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import com.hujiayucc.fretlogic.ui.components.WorkbenchGlyph
import com.hujiayucc.fretlogic.ui.components.WorkbenchIcon
import com.hujiayucc.fretlogic.ui.components.ChordDiagramCanvas
import com.hujiayucc.fretlogic.ui.components.FretLabel
import com.hujiayucc.fretlogic.ui.shared.OptionMenu
import java.util.UUID

@Composable
private fun ChordVoicingPreviewSection(
    voicing: ChordVoicing,
    chord: ChordSpec?,
    capo: Int,
    leftHanded: Boolean,
    onAuditionVoicing: (ChordVoicing) -> Unit
) {
    val fingeringSummary = voicing.strings.joinToString(" ") {
        it.displayFret(capo)?.toString() ?: "×"
    }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.score_chord_voicing_preview, fingeringSummary),
                style = MaterialTheme.typography.bodySmall
            )
            if (capo > 0 && chord != null) {
                Text(
                    stringResource(
                        R.string.score_chord_capo_shape_sounding,
                        capo,
                        chord.displayName(),
                        voicing.chord.displayName()
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        TextButton({ onAuditionVoicing(voicing) }) {
            Text(stringResource(R.string.score_chord_audition))
        }
    }
    ChordDiagramCanvas(
        voicing = voicing,
        leftHanded = leftHanded,
        labelMode = FretLabel.FINGER,
        description = stringResource(R.string.score_chord_voicing_preview, fingeringSummary),
        activeStrings = emptySet(),
        onNote = { stringState ->
            if (stringState.midiNote != null) onAuditionVoicing(voicing.copy(strings = voicing.strings.map {
                if (it.stringIndex == stringState.stringIndex) it else it.copy(absoluteFret = null, midiNote = null)
            }))
        },
        modifier = Modifier.fillMaxWidth().height(140.dp)
    )
}

@Composable
internal fun ProgressionChordEditorDialog(
    chords: Progression,
    editingIndex: Int?,
    adding: Boolean,
    quickChords: List<String>,
    customChordQualities: List<ChordQualitySpec>,
    tuning: Tuning,
    capo: Int,
    leftHanded: Boolean,
    currentStartBar: Int?,
    onAuditionVoicing: (ChordVoicing) -> Unit,
    onSave: (Progression, Int?) -> Unit,
    onDismiss: () -> Unit
) {
    val initialSymbol = editingIndex?.let { chords.bars[it].chord.displayName() }.orEmpty()
    var chordText by remember(editingIndex, adding, initialSymbol) { mutableStateOf(initialSymbol) }
    val parsedChord = remember(chordText, customChordQualities) {
        ChordParser.parse(chordText.trim(), customChordQualities)
    }
    val parsedVoicing by produceState<ChordVoicing?>(null, parsedChord, tuning, capo) {
        value = parsedChord?.let { chord ->
            calculate { VoicingGenerator.generateShapeOnCapo(chord, tuning, capo, limit = 1).firstOrNull() }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (editingIndex != null) stringResource(R.string.score_chord_edit_bar, editingIndex + 1)
                else stringResource(R.string.score_chord_add)
            )
        },
        text = {
            Column(
                Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = chordText,
                    onValueChange = { chordText = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.score_chord_name)) },
                    singleLine = true,
                    isError = chordText.isNotBlank() && parsedChord == null
                )
                if (chordText.isNotBlank() && parsedChord == null) {
                    Text(
                        stringResource(R.string.score_chord_invalid),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Text(stringResource(R.string.score_chord_quick_picks), style = MaterialTheme.typography.labelMedium)
                LazyRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(quickChords) { _, quickSymbol ->
                        FilterChip(
                            selected = chordText.trim().equals(quickSymbol, ignoreCase = true),
                            onClick = { chordText = quickSymbol },
                            label = { Text(quickSymbol) }
                        )
                    }
                }
                parsedVoicing?.let { voicing ->
                    ChordVoicingPreviewSection(
                        voicing = voicing,
                        chord = parsedChord,
                        capo = capo,
                        leftHanded = leftHanded,
                        onAuditionVoicing = onAuditionVoicing
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = parsedChord != null,
                onClick = {
                    val chord = parsedChord ?: return@TextButton
                    val updatedBars = if (editingIndex != null) {
                        chords.bars.mapIndexed { index, bar ->
                            if (index == editingIndex) bar.copy(chord = chord, romanHint = null, customVoicing = null) else bar
                        }
                    } else {
                        chords.bars + ProgressionBar(id = "score_bar_${UUID.randomUUID()}", chord = chord)
                    }
                    onSave(
                        chords.copy(bars = updatedBars),
                        if (editingIndex == null) updatedBars.lastIndex else currentStartBar
                    )
                    onDismiss()
                }
            ) { Text(stringResource(R.string.label_save)) }
        },
        dismissButton = {
            TextButton(onDismiss) { Text(stringResource(R.string.label_cancel)) }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TablatureChordMarkEditorDialog(
    chordPosition: TablatureChordPosition,
    chordScore: TablatureScore,
    quickChords: List<String>,
    customChordQualities: List<ChordQualitySpec>,
    tuning: Tuning,
    capo: Int,
    leftHanded: Boolean,
    onAuditionVoicing: (ChordVoicing) -> Unit,
    onDelete: (measure: Int, tick: Int) -> Unit,
    onSave: (measure: Int, fromTick: Int?, toTick: Int, chordSymbol: String) -> Unit,
    onDismiss: () -> Unit
) {
    val measureMarks = chordScore.chordMarksInMeasure(chordPosition.measure)
    val marksByTick = measureMarks.associateBy { it.startTick }
    val initialTick = chordPosition.tick.coerceIn(0, chordScore.measureTicks - 1)
    var editingSourceTick by remember(chordPosition) {
        mutableStateOf(initialTick.takeIf { it in marksByTick })
    }
    var selectedTick by remember(chordPosition) {
        mutableIntStateOf(initialTick)
    }
    val inheritedMark = chordScore.effectiveChordMarkFor(chordPosition.measure, initialTick)
    var chordSymbol by remember(chordPosition) {
        mutableStateOf((marksByTick[initialTick] ?: inheritedMark)?.chordSymbol.orEmpty())
    }
    val candidateChord = remember(chordSymbol, customChordQualities) {
        ChordParser.parse(chordSymbol.trim(), customChordQualities)
    }
    val candidateVoicing by produceState<ChordVoicing?>(null, candidateChord, tuning, capo) {
        value = candidateChord?.let { chord ->
            calculate { VoicingGenerator.generateShapeOnCapo(chord, tuning, capo, limit = 1).firstOrNull() }
        }
    }
    val canSaveChord = chordScore.withMovedChordMark(
        measure = chordPosition.measure,
        fromTick = editingSourceTick,
        toTick = selectedTick,
        chordSymbol = chordSymbol,
        customQualities = customChordQualities
    ).isSuccess
    val conflictingMark = marksByTick[selectedTick]?.takeIf { it.startTick != editingSourceTick }
    val tickIndices = remember(chordScore.measureTicks) { (0 until chordScore.measureTicks).toList() }
    val tickOptionLabels = tickIndices.map { t ->
        val beatText = chordScore.beatPositionLabel(t)
        val existing = marksByTick[t]
        if (existing != null && existing.startTick != editingSourceTick) {
            stringResource(R.string.score_chord_beat_occupied, beatText, existing.chordSymbol)
        } else {
            stringResource(R.string.score_chord_beat_label, beatText)
        }
    }
    val selectedBeatLabel = stringResource(R.string.score_chord_beat_label, chordScore.beatPositionLabel(selectedTick))

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.score_chord_editor_measure_title, chordPosition.measure)) },
        text = {
            Column(
                Modifier.heightIn(max = 540.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (measureMarks.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        measureMarks.forEach { mark ->
                            val beatLabel = chordScore.beatPositionLabel(mark.startTick)
                            FilterChip(
                                selected = editingSourceTick == mark.startTick,
                                onClick = {
                                    editingSourceTick = mark.startTick
                                    selectedTick = mark.startTick
                                    chordSymbol = mark.chordSymbol
                                },
                                label = {
                                    Text(stringResource(R.string.score_chord_beat_chip, beatLabel, mark.chordSymbol))
                                }
                            )
                        }
                        if (measureMarks.size < chordScore.measureTicks) {
                            FilterChip(
                                selected = editingSourceTick == null,
                                onClick = {
                                    val nextTick = chordScore.nextAvailableChordTick(chordPosition.measure)
                                    editingSourceTick = null
                                    selectedTick = nextTick
                                    if (chordSymbol.isBlank()) {
                                        chordSymbol = chordScore.effectiveChordMarkFor(chordPosition.measure, nextTick)
                                            ?.chordSymbol.orEmpty()
                                    }
                                },
                                leadingIcon = { WorkbenchGlyph(WorkbenchIcon.Plus, Modifier.size(18.dp)) },
                                label = { Text(stringResource(R.string.score_chord_new_beat)) }
                            )
                        }
                    }
                }
                OptionMenu(
                    title = "${stringResource(R.string.score_import_tab_beat)} · $selectedBeatLabel",
                    icon = WorkbenchIcon.Down,
                    options = tickOptionLabels,
                    modifier = Modifier.fillMaxWidth()
                ) { index ->
                    val nextTick = tickIndices.getOrNull(index) ?: return@OptionMenu
                    selectedTick = nextTick
                }
                if (conflictingMark != null) {
                    Text(
                        stringResource(
                            R.string.score_chord_replace_warning,
                            chordScore.beatPositionLabel(selectedTick),
                            conflictingMark.chordSymbol
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                OutlinedTextField(
                    value = chordSymbol,
                    onValueChange = { chordSymbol = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.score_chord_name)) },
                    singleLine = true,
                    isError = chordSymbol.isNotBlank() && candidateChord == null
                )
                if (chordSymbol.isNotBlank() && candidateChord == null) {
                    Text(
                        stringResource(R.string.score_chord_invalid),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Text(stringResource(R.string.score_chord_quick_picks), style = MaterialTheme.typography.labelMedium)
                LazyRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(quickChords) { _, quickSymbol ->
                        FilterChip(
                            selected = chordSymbol.trim().equals(quickSymbol, ignoreCase = true),
                            onClick = { chordSymbol = quickSymbol },
                            label = { Text(quickSymbol) }
                        )
                    }
                }
                candidateVoicing?.let { voicing ->
                    ChordVoicingPreviewSection(
                        voicing = voicing,
                        chord = candidateChord,
                        capo = capo,
                        leftHanded = leftHanded,
                        onAuditionVoicing = onAuditionVoicing
                    )
                }
                Text(
                    stringResource(R.string.score_chord_reference_hint),
                    style = MaterialTheme.typography.bodySmall
                )
                val deletableTick = editingSourceTick
                if (deletableTick != null && deletableTick in marksByTick) {
                    TextButton(
                        onClick = { onDelete(chordPosition.measure, deletableTick) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.score_chord_delete), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        chordPosition.measure,
                        editingSourceTick,
                        selectedTick,
                        chordSymbol
                    )
                },
                enabled = canSaveChord
            ) { Text(stringResource(R.string.label_save)) }
        },
        dismissButton = {
            TextButton(onDismiss) { Text(stringResource(R.string.label_cancel)) }
        }
    )
}
