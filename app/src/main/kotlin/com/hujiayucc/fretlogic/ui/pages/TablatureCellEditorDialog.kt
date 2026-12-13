package com.hujiayucc.fretlogic.ui.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.theory.model.ChordVoicing
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import com.hujiayucc.fretlogic.core.transcribe.mapping.SamePitchStringSwitcher
import com.hujiayucc.fretlogic.ui.score.tablatureDurationOptions
import com.hujiayucc.fretlogic.ui.score.TablatureTechniquePicker
import com.hujiayucc.fretlogic.ui.score.HarmonicNodePicker
import com.hujiayucc.fretlogic.core.theory.codec.TablatureTechnique
import com.hujiayucc.fretlogic.core.theory.codec.TablaturePosition
import com.hujiayucc.fretlogic.core.theory.codec.technique
import com.hujiayucc.fretlogic.ui.shared.OptionMenu

@Composable
internal fun TablatureCellEditorDialog(
    cellPosition: TablatureCellPosition,
    cellScore: TablatureScore,
    maximumFret: Int,
    tuning: Tuning,
    capo: Int,
    referenceChordVoicings: Map<String, ChordVoicing>,
    onAudition: (measure: Int, tick: Int, note: TablatureNoteEvent, source: TablaturePosition?) -> Unit,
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
        applyArtToBeat: Boolean,
        edit: TabTechniqueEdit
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
    val incoming = cellScore.techniqueSpans.firstOrNull { it.end == cellPosition.position() }
    val originalRange = cellScore.rangeForEditor(cellPosition.position())
    var selectedDuration by remember(cellPosition, originalNote, originalEventDuration) {
        mutableIntStateOf(originalEventDuration.coerceAtMost(cellScore.measureTicks - selectedTick).coerceAtLeast(1))
    }
    var selectedString by remember(cellPosition, originalNote) {
        mutableIntStateOf(originalNote?.stringNumber ?: cellPosition.stringNumber)
    }
    var selectedFret by remember(cellPosition, originalNote) {
        mutableIntStateOf(originalNote?.fret ?: cellPosition.initialValue.toIntOrNull() ?: 0)
    }
    var selectedChordReference by remember(cellPosition, originalNote) {
        mutableStateOf(originalNote?.chordReference ?: (cellPosition.initialValue == "X"))
    }
    var selectedArt by remember(cellPosition, originalNote) {
        mutableStateOf(incoming?.art ?: originalRange?.art ?: originalNote?.art ?:
            if (cellPosition.initialValue == "×") "DEAD_NOTE" else "PICK")
    }
    val articulation = TablatureTechnique.fromWireId(selectedArt) ?: TablatureTechnique.PICK
    var nodeOffset by remember(cellPosition, originalNote) {
        mutableStateOf(originalNote?.harmonicNodeFret?.let { it - originalNote.fret })
    }
    val node = nodeOffset?.takeIf { articulation.hasNode }?.plus(selectedFret)
    var extend by remember(cellPosition) { mutableStateOf(originalRange != null) }
    var endMeasure by remember(cellPosition) { mutableIntStateOf(originalRange?.end?.measure ?: cellPosition.measure) }
    var endTick by remember(cellPosition) { mutableIntStateOf(originalRange?.end?.tick ?: (cellScore.measureTicks - 1)) }
    val rangeEnd = if (extend && articulation.isRange) TablaturePosition(endMeasure, endTick) else null
    val target = TablaturePosition(cellPosition.measure, selectedTick, selectedString)
    val proposed = TablatureNoteEvent(selectedString, selectedFret, selectedArt, chordReference = selectedChordReference,
        harmonicNodeFret = node)
    val source = remember(cellScore, cellPosition, target, proposed) {
        cellScore.connectionSource(cellPosition.position(), target, proposed)
    }
    val errorLabel = when {
        target != cellPosition.position() && cellScore.events.any { event ->
            event.measure == target.measure && event.startTick == selectedTick && event.notes.any { it.stringNumber == selectedString }
        } -> R.string.tab_occupied
        articulation.isConnection && source == null &&
            !(target == cellPosition.position() && originalNote?.art == selectedArt && originalNote.fret == selectedFret) -> R.string.tab_invalid
        rangeEnd != null && !cellScore.rangeAvailable(target, rangeEnd, originalRange) -> R.string.tab_range_conflict
        else -> null
    }
    var applyArtToBeat by remember(cellPosition, originalNote) {
        mutableStateOf(false)
    }
    val siblingNotesAtSelectedTick = cellScore.events.asSequence()
        .filter { it.measure == cellPosition.measure && it.startTick == selectedTick }
        .flatMap { it.notes.asSequence() }
        .filterNot { it.stringNumber == selectedString ||
            (selectedTick == cellPosition.tick && it.stringNumber == cellPosition.stringNumber) }
        .filter { note ->
            (note.technique.isSweep || note.art == "PICK") &&
                cellScore.techniqueSpans.none { it.end == target.copy(stringNumber = note.stringNumber) }
        }
        .toList()
    val totalStringsOnSelectedBeat = siblingNotesAtSelectedTick.size + 1
    val showSyncBeatTechnique = siblingNotesAtSelectedTick.isNotEmpty() && (articulation.isSweep ||
        (selectedArt == "PICK" && siblingNotesAtSelectedTick.any { it.technique.isSweep }))
    fun chooseTechnique(next: TablatureTechnique) {
        applyArtToBeat = false
        if (!next.hasNode) nodeOffset = null
        if (!next.isRange) extend = false
        if (next.hasNode || next.isUnpitched || next.isConnection) selectedChordReference = false
        selectedArt = next.wireId
    }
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
                            if (articulation.isConnection || articulation.hasNode || articulation.isUnpitched) {
                                chooseTechnique(TablatureTechnique.PICK)
                            }
                            selectedChordReference = true
                            selectedFret = 0
                        } else {
                            selectedChordReference = false
                            selectedFret = it
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TablatureTechniquePicker(articulation, Modifier.weight(1f), ::chooseTechnique)
                    if (articulation != TablatureTechnique.PICK) {
                        TextButton({ chooseTechnique(TablatureTechnique.PICK) }) { Text(stringResource(R.string.tab_clear_technique)) }
                    }
                }
                if (source != null) Text(stringResource(R.string.tab_source, source.measure,
                    cellScore.beatPositionLabel(source.tick)), style = MaterialTheme.typography.bodySmall)
                if (articulation.hasNode) HarmonicNodePicker(selectedFret, node) { nodeOffset = it?.minus(selectedFret) }
                if (articulation.isRange) {
                    FilterChip(selected = extend, onClick = { extend = !extend },
                        label = { Text(stringResource(R.string.tab_range)) })
                    if (extend) {
                        Text(stringResource(R.string.tab_end))
                        Row {
                            OptionMenu(stringResource(R.string.score_import_tab_measure, endMeasure),
                                (cellPosition.measure..cellScore.measureCount).map {
                                    stringResource(R.string.score_import_tab_measure, it)
                                }, Modifier.weight(1f)) { endMeasure = cellPosition.measure + it }
                            OptionMenu(stringResource(R.string.score_import_tab_beat) + " " + beatTickOptions[endTick],
                                beatTickOptions, Modifier.weight(1f)) { endTick = it }
                        }
                    }
                }
                if (errorLabel != null) Text(stringResource(errorLabel), color = MaterialTheme.colorScheme.error)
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
                val samePitchAlternative = if (!selectedChordReference && !articulation.isUnpitched && selectedString in 1..tuning.stringCount) {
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
                            onAudition(cellPosition.measure, selectedTick, proposed, source)
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text(stringResource(R.string.score_audition_note)) }
                    OutlinedButton(
                        enabled = samePitchAlternative != null,
                        onClick = {
                            samePitchAlternative?.let { alt ->
                                selectedString = alt.stringNumber
                                selectedFret = alt.fret
                                onAudition(cellPosition.measure, selectedTick, proposed.copy(
                                    stringNumber = alt.stringNumber, fret = alt.fret,
                                    harmonicNodeFret = nodeOffset?.plus(alt.fret)
                                ), null)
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
                enabled = errorLabel == null,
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
                        showSyncBeatTechnique && applyArtToBeat,
                        TabTechniqueEdit(node, source, rangeEnd, originalRange)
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
