package com.hujiayucc.fretlogic.ui.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.theory.codec.ScoreDocumentCodec
import com.hujiayucc.fretlogic.core.theory.codec.TablatureDraftMetadata
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationMarkKind
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationScoreMark
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.engine.VoicingGenerator
import com.hujiayucc.fretlogic.core.theory.model.ChordQualitySpec
import com.hujiayucc.fretlogic.core.theory.model.ChordSpec
import com.hujiayucc.fretlogic.core.theory.model.ChordVoicing
import com.hujiayucc.fretlogic.core.theory.model.Progression
import com.hujiayucc.fretlogic.core.theory.model.ProgressionBar
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import com.hujiayucc.fretlogic.core.transcribe.mapping.SamePitchStringSwitcher
import com.hujiayucc.fretlogic.ui.components.ChordDiagramCanvas
import com.hujiayucc.fretlogic.ui.components.FretLabel
import com.hujiayucc.fretlogic.ui.components.displayLabel
import com.hujiayucc.fretlogic.ui.score.tablatureDurationOptions
import com.hujiayucc.fretlogic.ui.score.tablatureTechniqueOptions
import com.hujiayucc.fretlogic.ui.shared.OptionMenu
import java.util.UUID

internal data class TablatureCellPosition(val measure: Int, val tick: Int, val stringNumber: Int)
internal data class TablatureChordPosition(val measure: Int, val tick: Int)
internal val scoreSweepTechniques = setOf("STRUM_DOWN", "STRUM_UP", "ARP_ROLL", "ARP_DOWN")

internal fun exportScoreJson(
    tab: TablatureScore?,
    progression: Progression?,
    tuning: Tuning,
    capo: Int,
    bpm: Int,
    draftMetadata: TablatureDraftMetadata? = null
): String = when {
    tab != null -> ScoreDocumentCodec.encodeTablature(tab, tuning.id, tuning.openMidiNotes, capo, bpm, draftMetadata)
    progression != null -> ScoreDocumentCodec.encodeProgression(progression, tuning.id, tuning.openMidiNotes, capo, bpm)
    else -> error("There is no score to export")
}

@Composable
private fun ChordVoicingPreviewSection(
    voicing: ChordVoicing,
    chord: ChordSpec?,
    capo: Int,
    leftHanded: Boolean,
    onAuditionVoicing: (ChordVoicing) -> Unit,
    onAuditionNote: (Int) -> Unit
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
        onNote = { stringState -> stringState.midiNote?.let(onAuditionNote) },
        modifier = Modifier.fillMaxWidth().height(140.dp)
    )
}

@Composable
internal fun DeleteMeasureDialog(
    measureToDelete: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.score_delete_measure, measureToDelete)) },
        text = { Text(stringResource(R.string.score_delete_measure_confirm, measureToDelete)) },
        confirmButton = {
            TextButton(onConfirm) {
                Text(stringResource(R.string.score_delete_confirm), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onDismiss) { Text(stringResource(R.string.label_cancel)) }
        }
    )
}

@Composable
internal fun DeleteMultiMeasuresDialog(
    count: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(pluralStringResource(R.plurals.score_multi_delete_title, count, count)) },
        text = { Text(pluralStringResource(R.plurals.score_multi_delete_confirm, count, count)) },
        confirmButton = {
            TextButton(onConfirm) {
                Text(stringResource(R.string.score_delete_confirm), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onDismiss) { Text(stringResource(R.string.label_cancel)) }
        }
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
    onAuditionNote: (Int) -> Unit,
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
                        onAuditionVoicing = onAuditionVoicing,
                        onAuditionNote = onAuditionNote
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

@Composable
internal fun TablatureCellEditorDialog(
    cellPosition: TablatureCellPosition,
    cellScore: TablatureScore,
    maximumFret: Int,
    tuning: Tuning,
    capo: Int,
    referenceChordVoicings: Map<String, ChordVoicing>,
    onAudition: (measure: Int, tick: Int, stringNumber: Int, fret: Int, chordReference: Boolean) -> Unit,
    onInsertBeat: (TablatureCellPosition, Int) -> Unit,
    onDeleteBeat: (TablatureCellPosition, Int) -> Unit,
    onDeleteNote: (TablatureCellPosition) -> Unit,
    onSave: (
        position: TablatureCellPosition,
        originalNote: TablatureNoteEvent?,
        tick: Int,
        stringNumber: Int,
        fret: Int,
        art: String,
        chordReference: Boolean,
        duration: Int,
        applyArtToBeat: Boolean
    ) -> Unit,
    onDismiss: () -> Unit
) {
    val originalNote = cellScore.events.asSequence()
        .filter { it.measure == cellPosition.measure && it.startTick == cellPosition.tick }
        .flatMap { it.notes.asSequence() }
        .firstOrNull { it.stringNumber == cellPosition.stringNumber }
    val originalEvent = cellScore.events.firstOrNull {
        it.measure == cellPosition.measure && it.startTick == cellPosition.tick && it.notes.isNotEmpty()
    }
    val originalEventDuration = originalNote?.durationTicks ?: originalEvent?.durationTicks ?: 1
    var selectedTick by remember(cellPosition) {
        mutableIntStateOf(cellPosition.tick.coerceIn(0, cellScore.measureTicks - 1))
    }
    val beatTickOptions = remember(cellScore) {
        (0 until cellScore.measureTicks).map { cellScore.beatPositionLabel(it) }
    }
    val durationOptions = tablatureDurationOptions(cellScore, selectedTick)
    val durationLabels = durationOptions.map { it.second }
    val stringOptions = remember { (1..6).map(Int::toString) }
    val chordReferenceOption = stringResource(R.string.score_chord_reference_x)
    val fretOptions = remember(maximumFret, chordReferenceOption) {
        (0..maximumFret).map(Int::toString) + chordReferenceOption
    }
    val techniques = tablatureTechniqueOptions()
    val techniqueLabels = techniques.map { it.second }
    var selectedDuration by remember(cellPosition, originalNote, originalEventDuration) {
        mutableIntStateOf(originalEventDuration.coerceAtMost(cellScore.measureTicks - selectedTick).coerceAtLeast(1))
    }
    var selectedString by remember(cellPosition, originalNote) {
        mutableIntStateOf(originalNote?.stringNumber ?: cellPosition.stringNumber)
    }
    var selectedFret by remember(cellPosition, originalNote) {
        mutableIntStateOf(originalNote?.fret ?: 0)
    }
    var selectedChordReference by remember(cellPosition, originalNote) {
        mutableStateOf(originalNote?.chordReference == true)
    }
    var selectedArt by remember(cellPosition, originalNote) {
        mutableStateOf(originalNote?.art ?: "PICK")
    }
    var applyArtToBeat by remember(cellPosition, originalNote) {
        mutableStateOf(false)
    }
    val siblingNotesAtSelectedTick = cellScore.events.asSequence()
        .filter { it.measure == cellPosition.measure && it.startTick == selectedTick }
        .flatMap { it.notes.asSequence() }
        .filterNot { it.stringNumber == selectedString }
        .toList()
    val totalStringsOnSelectedBeat = siblingNotesAtSelectedTick.size + 1
    val showSyncBeatTechnique = siblingNotesAtSelectedTick.isNotEmpty() && (
        selectedArt in scoreSweepTechniques || siblingNotesAtSelectedTick.any { it.art in scoreSweepTechniques }
    )
    val selectedTechnique = techniques.firstOrNull { it.first == selectedArt }?.second ?: selectedArt
    val selectedFretLabel = if (selectedChordReference) chordReferenceOption else selectedFret.toString()
    val selectedDurationLabel = durationOptions.firstOrNull { it.first == selectedDuration }?.second
        ?: pluralStringResource(R.plurals.score_note_duration_ticks, selectedDuration, selectedDuration)
    val activeChordForCell = cellScore.effectiveChordMarkFor(cellPosition.measure, selectedTick)
    val chordFretOnSelectedString = activeChordForCell?.let { mark ->
        referenceChordVoicings[mark.chordSymbol]
            ?.strings?.getOrNull(tuning.stringCount - selectedString)
            ?.let { state -> state.displayFret(capo)?.toString() ?: "×" }
    }
    val finalTick = cellScore.measureTicks - 1
    val canInsertBeat = selectedTick < finalTick &&
        cellScore.events.none {
            it.measure == cellPosition.measure && it.startTick == finalTick && it.notes.isNotEmpty()
        } &&
        cellScore.chordMarks.none { it.measure == cellPosition.measure && it.startTick == finalTick } &&
        cellScore.numberedNotationMarks.none {
            it.measure == cellPosition.measure && it.startTick == finalTick && !it.kind.atMeasureBoundary
        }
    val canDeleteBeat = selectedTick < cellScore.measureTicks - 1 || cellScore.events.any {
        it.measure == cellPosition.measure && it.startTick == selectedTick && it.notes.isNotEmpty()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.score_cell_editor_title)) },
        text = {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    stringResource(
                        R.string.score_cell_location,
                        cellPosition.measure,
                        cellScore.beatPositionLabel(selectedTick),
                        selectedString
                    )
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    OptionMenu(
                        "${stringResource(R.string.score_import_tab_beat)} ${cellScore.beatPositionLabel(selectedTick)}",
                        beatTickOptions,
                        Modifier.weight(1f)
                    ) { newTick ->
                        selectedTick = newTick
                        selectedDuration = selectedDuration.coerceAtMost(cellScore.measureTicks - newTick).coerceAtLeast(1)
                    }
                    OptionMenu(
                        "${stringResource(R.string.score_import_tab_duration)} · $selectedDurationLabel",
                        durationLabels,
                        Modifier.weight(1.5f)
                    ) { selectedDuration = durationOptions[it].first }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    OptionMenu(
                        "${stringResource(R.string.score_import_tab_string)} $selectedString",
                        stringOptions,
                        Modifier.weight(0.9f)
                    ) { selectedString = it + 1 }
                    OptionMenu(
                        "${stringResource(R.string.score_import_tab_fret)} $selectedFretLabel",
                        fretOptions,
                        Modifier.weight(1.1f)
                    ) {
                        if (it > maximumFret) {
                            selectedChordReference = true
                            selectedFret = 0
                        } else {
                            selectedChordReference = false
                            selectedFret = it
                        }
                    }
                    OptionMenu(selectedTechnique, techniqueLabels, Modifier.weight(1.4f)) {
                        val chosenArt = techniques[it].first
                        if (chosenArt != selectedArt && chosenArt in scoreSweepTechniques && siblingNotesAtSelectedTick.isNotEmpty()) {
                            applyArtToBeat = true
                        } else if (chosenArt !in scoreSweepTechniques && siblingNotesAtSelectedTick.none { n -> n.art in scoreSweepTechniques }) {
                            applyArtToBeat = false
                        }
                        selectedArt = chosenArt
                    }
                }
                if (showSyncBeatTechnique) {
                    FilterChip(
                        selected = applyArtToBeat,
                        onClick = { applyArtToBeat = !applyArtToBeat },
                        label = {
                            Text(pluralStringResource(R.plurals.score_cell_apply_art_to_beat, totalStringsOnSelectedBeat, totalStringsOnSelectedBeat))
                        }
                    )
                }
                if (selectedChordReference && activeChordForCell != null && chordFretOnSelectedString != null) {
                    Text(
                        stringResource(
                            R.string.score_chord_reference_fret_hint,
                            activeChordForCell.chordSymbol,
                            chordFretOnSelectedString,
                            selectedString
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                val currentEventForSwitch = originalEvent ?: TablatureScoreEvent(
                    measure = cellPosition.measure,
                    startTick = selectedTick,
                    durationTicks = selectedDuration,
                    art = selectedArt,
                    notes = listOf(TablatureNoteEvent(selectedString, selectedFret, selectedArt))
                )
                val previewNoteForSwitch = (originalNote ?: TablatureNoteEvent(selectedString, selectedFret, selectedArt))
                    .copy(stringNumber = selectedString, fret = selectedFret)
                val samePitchAlternative = if (!selectedChordReference && selectedString in 1..tuning.stringCount) {
                    SamePitchStringSwitcher.nextAlternativePosition(
                        event = currentEventForSwitch,
                        targetNote = previewNoteForSwitch,
                        tuningMidi = tuning.openMidiNotes,
                        capoFret = capo,
                        maxFret = maximumFret + capo
                    )
                } else null
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = {
                            onAudition(
                                cellPosition.measure,
                                selectedTick,
                                selectedString,
                                selectedFret,
                                selectedChordReference
                            )
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text(stringResource(R.string.score_audition_note)) }
                    OutlinedButton(
                        enabled = samePitchAlternative != null,
                        onClick = {
                            samePitchAlternative?.let { alt ->
                                selectedString = alt.stringNumber
                                selectedFret = alt.fret
                                onAudition(
                                    cellPosition.measure,
                                    selectedTick,
                                    alt.stringNumber,
                                    alt.fret,
                                    false
                                )
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text(stringResource(R.string.transcribe_same_pitch_switch)) }
                }
                if (!selectedChordReference && samePitchAlternative == null) {
                    Text(
                        stringResource(R.string.transcribe_same_pitch_none),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = { onInsertBeat(cellPosition, selectedTick) },
                        enabled = canInsertBeat,
                        modifier = Modifier.weight(1f)
                    ) { Text(stringResource(R.string.score_cell_insert_beat)) }
                    TextButton(
                        onClick = { onDeleteBeat(cellPosition, selectedTick) },
                        enabled = canDeleteBeat,
                        modifier = Modifier.weight(1f)
                    ) { Text(stringResource(R.string.score_cell_delete_beat), color = MaterialTheme.colorScheme.error) }
                }
                Text(
                    stringResource(R.string.score_cell_delete_beat_hint),
                    style = MaterialTheme.typography.bodySmall
                )
                if (!canInsertBeat) {
                    Text(
                        stringResource(R.string.score_cell_insert_blocked),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (originalNote != null) {
                    TextButton(
                        onClick = { onDeleteNote(cellPosition) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.score_cell_delete_note), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        cellPosition,
                        originalNote,
                        selectedTick,
                        selectedString,
                        selectedFret,
                        selectedArt,
                        selectedChordReference,
                        selectedDuration,
                        showSyncBeatTechnique && applyArtToBeat
                    )
                }
            ) {
                Text(stringResource(if (originalNote == null) R.string.score_cell_add_note else R.string.score_cell_save_note))
            }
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
    onAuditionNote: (Int) -> Unit,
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
                                label = { Text(stringResource(R.string.score_chord_new_beat)) }
                            )
                        }
                    }
                }
                OptionMenu(
                    title = "${stringResource(R.string.score_import_tab_beat)} · $selectedBeatLabel ▾",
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
                        onAuditionVoicing = onAuditionVoicing,
                        onAuditionNote = onAuditionNote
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

@Composable
internal fun NumberedNotationMarkEditorDialog(
    score: TablatureScore,
    measure: Int,
    originalMark: NumberedNotationScoreMark?,
    onSave: (NumberedNotationScoreMark) -> Unit,
    onDelete: (NumberedNotationScoreMark) -> Unit,
    onDismiss: () -> Unit
) {
    val kinds = NumberedNotationMarkKind.entries
    val kindLabels = kinds.map { kind ->
        NumberedNotationScoreMark(measure, 0, kind, if (kind == NumberedNotationMarkKind.TEMPO) score.bpm.toString() else "")
            .displayLabel()
    }
    val beatTicks = remember(score, measure) { (0 until score.measureTicks).toList() }
    val beatLabels = beatTicks.map(score::beatPositionLabel)
    var selectedKindIndex by remember(originalMark) {
        mutableIntStateOf(kinds.indexOf(originalMark?.kind).coerceAtLeast(0))
    }
    var selectedTickIndex by remember(originalMark, beatTicks) {
        mutableIntStateOf(beatTicks.indexOf(originalMark?.startTick).coerceAtLeast(0))
    }
    var tempoValue by remember(originalMark, score.bpm) {
        mutableStateOf(originalMark?.value?.takeIf(String::isNotBlank) ?: score.bpm.toString())
    }
    val selectedKind = kinds[selectedKindIndex.coerceIn(kinds.indices)]
    val validTempo = tempoValue.toIntOrNull()?.let { it in 40..240 } == true
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.score_numbered_notation_mark_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OptionMenu(
                    "${stringResource(R.string.score_numbered_notation_mark_kind)} · ${kindLabels[selectedKindIndex.coerceIn(kindLabels.indices)]}",
                    kindLabels
                ) { selectedKindIndex = it }
                if (!selectedKind.atMeasureBoundary) {
                    OptionMenu(
                        "${stringResource(R.string.score_numbered_notation_mark_beat)} · ${beatLabels[selectedTickIndex.coerceIn(beatLabels.indices)]}",
                        beatLabels
                    ) { selectedTickIndex = it }
                }
                if (selectedKind == NumberedNotationMarkKind.TEMPO) {
                    OutlinedTextField(
                        value = tempoValue,
                        onValueChange = { value ->
                            if (value.length <= 3 && value.all(Char::isDigit)) tempoValue = value
                        },
                        label = { Text(stringResource(R.string.score_numbered_notation_mark_value)) },
                        singleLine = true,
                        isError = tempoValue.isNotBlank() && !validTempo
                    )
                }
                originalMark?.let { mark ->
                    TextButton(
                        onClick = { onDelete(mark) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            stringResource(R.string.score_numbered_notation_mark_delete),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selectedKind != NumberedNotationMarkKind.TEMPO || validTempo,
                onClick = {
                    onSave(
                        NumberedNotationScoreMark(
                            measure = measure,
                            startTick = if (selectedKind.atMeasureBoundary) 0 else beatTicks[selectedTickIndex],
                            kind = selectedKind,
                            value = if (selectedKind == NumberedNotationMarkKind.TEMPO) tempoValue else ""
                        )
                    )
                }
            ) { Text(stringResource(R.string.label_apply)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.label_cancel)) } }
    )
}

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
    onEditChord: (TablatureChordPosition) -> Unit,
    onEditNumberedNotationMark: ((NumberedNotationScoreMark?) -> Unit)?,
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
                    label = { Text("+ ${stringResource(R.string.score_numbered_notation_mark_button)}") }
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
                            label = { Text("+ ${stringResource(R.string.score_chord_add)}") }
                        )
                    }
                }
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (measureMarks.isEmpty()) {
                TextButton(onClick = { onEditChord(TablatureChordPosition(measure, 0)) }) {
                    Text(stringResource(R.string.score_chord_add), maxLines = 1)
                }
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
    onCopy: () -> Unit,
    onCut: () -> Unit,
    onClear: () -> Unit,
    onDelete: () -> Unit,
    onDone: () -> Unit
) {
    val hasSelection = selectedMeasures.isNotEmpty()
    val minSelected = selectedMeasures.minOrNull()
    val maxSelected = selectedMeasures.maxOrNull()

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
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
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
