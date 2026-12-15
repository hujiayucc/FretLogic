package com.hujiayucc.fretlogic.ui.score

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureTechnique
import com.hujiayucc.fretlogic.core.theory.codec.technique
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.ui.components.WorkbenchGlyph
import com.hujiayucc.fretlogic.ui.components.WorkbenchIcon
import com.hujiayucc.fretlogic.ui.shared.OptionMenu

@Composable
internal fun TablatureEventEditor(
    events: List<TablatureScoreEvent>,
    score: TablatureScore,
    maximumFret: Int = 24,
    onEventChanged: (Int, TablatureScoreEvent) -> Unit,
    onNoteAdded: (TablatureScoreEvent) -> Unit,
    onNoteRemoved: (Int) -> Unit,
    onNoteDurationChanged: (Int, Int, Int) -> Unit = { _, _, _ -> },
    initialMeasure: Int = 1,
    measureFretLimits: Map<Int, Int> = emptyMap()
) {
    var measure by remember(score, initialMeasure) {
        mutableIntStateOf(initialMeasure.coerceIn(1, score.measureCount))
    }
    val measures = (1..score.measureCount).map { stringResource(R.string.score_import_tab_measure, it) }
    val beatTickOptions = (0 until score.measureTicks).map { tick -> score.beatPositionLabel(tick) }
    val strings = remember { (1..6).map(Int::toString) }
    val chordReferenceOption = stringResource(R.string.score_chord_reference_x)
    val limit = measureFretLimits[measure] ?: maximumFret
    val frets = remember(limit, chordReferenceOption) {
        (0..limit).map(Int::toString) + chordReferenceOption
    }
    val notesInMeasure = events.withIndex().filter { it.value.measure == measure }
    val occupied = notesInMeasure.mapTo(hashSetOf()) { (_, event) ->
        event.startTick * 6 + event.notes.single().stringNumber - 1
    }
    val conflictKeys = notesInMeasure
        .groupBy { (_, event) -> event.startTick to event.notes.single().stringNumber }
        .filterValues { it.size > 1 }
        .keys
    val free = (0 until score.measureTicks * 6).firstOrNull { it !in occupied }
    val removeNote = stringResource(R.string.score_import_tab_remove_note)
    val beatLabelPrefix = stringResource(R.string.score_import_tab_beat)
    val stringLabelPrefix = stringResource(R.string.score_import_tab_string)
    val fretLabelPrefix = stringResource(R.string.score_import_tab_fret)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OptionMenu(measures[measure - 1], measures) { measure = it + 1 }
        notesInMeasure.forEach { (index, event) ->
            key(index) {
                val note = event.notes.single()
                val durationOptions = tablatureDurationOptions(score, event.startTick)
                val fretLabel = if (note.chordReference) chordReferenceOption else note.fret.toString()
                val noteDuration = note.durationTicks ?: event.durationTicks
                val durationLabel = durationOptions.firstOrNull { it.first == noteDuration }?.second
                    ?: pluralStringResource(R.plurals.score_note_duration_ticks, noteDuration, noteDuration)
                val hasConflict = (event.startTick to note.stringNumber) in conflictKeys
                val rowBorderColor = if (hasConflict) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, rowBorderColor, RoundedCornerShape(8.dp))
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        OptionMenu(
                            "$beatLabelPrefix ${score.beatPositionLabel(event.startTick.coerceIn(0, score.measureTicks - 1))}",
                            beatTickOptions,
                            Modifier.weight(1f)
                        ) { newTick ->
                            val clampedDuration = note.durationTicks?.coerceAtMost(score.measureTicks - newTick)
                            onEventChanged(
                                index,
                                event.copy(
                                    startTick = newTick,
                                    notes = listOf(note.copy(durationTicks = clampedDuration))
                                )
                            )
                        }
                        OptionMenu(durationLabel, durationOptions.map { it.second }, Modifier.weight(1.2f)) { option ->
                            onNoteDurationChanged(index, event.startTick, durationOptions[option].first)
                        }
                        IconButton(
                            onClick = { onNoteRemoved(index) },
                            modifier = Modifier.semantics { contentDescription = removeNote },
                            colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) { WorkbenchGlyph(WorkbenchIcon.Minus) }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        OptionMenu("$stringLabelPrefix ${note.stringNumber}", strings, Modifier.weight(0.85f)) {
                            onEventChanged(index, event.copy(notes = listOf(note.copy(stringNumber = it + 1))))
                        }
                        OptionMenu("$fretLabelPrefix $fretLabel", frets, Modifier.weight(1f)) {
                            val updatedNote = if (it > limit) {
                                val type = note.technique
                                val compatible = if (type.isConnection || type.isUnpitched || type.hasNode)
                                    TablatureTechnique.PICK else type
                                note.withTechnique(compatible).copy(fret = 0, chordReference = true)
                            } else {
                                note.copy(fret = it, chordReference = false,
                                    harmonicNodeFret = note.harmonicNodeFret?.plus(it - note.fret))
                            }
                            onEventChanged(index, event.copy(notes = listOf(updatedNote)))
                        }
                        TablatureTechniquePicker(note.technique, Modifier.weight(1.4f)) {
                            onEventChanged(index, event.copy(notes = listOf(note.withTechnique(it))))
                        }
                    }
                    if (note.technique.hasNode) HarmonicNodePicker(note.fret, note.harmonicNodeFret) {
                        onEventChanged(index, event.copy(notes = listOf(note.copy(harmonicNodeFret = it))))
                    }
                    if (note.technique != TablatureTechnique.PICK) {
                        TextButton({ onEventChanged(index, event.copy(notes = listOf(note.withTechnique(TablatureTechnique.PICK)))) }) {
                            Text(stringResource(R.string.tab_clear_technique))
                        }
                    }
                }
            }
        }
        TextButton(
            enabled = free != null,
            onClick = {
                free?.let { position ->
                    val startTick = position / 6
                    onNoteAdded(TablatureScoreEvent(
                        measure, startTick, 1, "PICK",
                        listOf(TablatureNoteEvent(
                            stringNumber = position % 6 + 1,
                            fret = 0,
                            durationTicks = minOf(score.ticksPerBeat, score.measureTicks - startTick).coerceAtLeast(1)
                        ))
                    ))
                }
            }
        ) { Text(stringResource(R.string.score_import_tab_add_note)) }
    }
}

@Composable
internal fun tablatureDurationOptions(score: TablatureScore, startTick: Int = 0): List<Pair<Int, String>> =
    durationResources(score.ticksPerBeat, score.measureTicks - startTick).map { (ticks, title) ->
        ticks to stringResource(title)
    }

/** Only show note values that the score resolution can represent exactly. */
internal fun durationResources(quarter: Int, remaining: Int): List<Pair<Int, Int>> = buildList {
    fun addNote(numerator: Int, denominator: Int, label: Int) {
        val ticks = quarter * numerator
        if (ticks % denominator == 0 && ticks / denominator in 1..remaining) add(ticks / denominator to label)
    }
    addNote(4, 1, R.string.score_note_duration_whole)
    addNote(3, 1, R.string.score_note_duration_dotted_half)
    addNote(2, 1, R.string.score_note_duration_half)
    addNote(3, 2, R.string.score_note_duration_dotted_quarter)
    addNote(1, 1, R.string.score_note_duration_quarter)
    addNote(3, 4, R.string.score_note_duration_dotted_eighth)
    addNote(1, 2, R.string.score_note_duration_eighth)
    addNote(1, 3, R.string.score_note_duration_triplet_eighth)
    addNote(1, 4, R.string.score_note_duration_sixteenth)
}
