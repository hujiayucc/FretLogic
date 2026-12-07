package com.hujiayucc.fretlogic.ui.score

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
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
    initialMeasure: Int = 1
) {
    var measure by remember(score, initialMeasure) {
        mutableIntStateOf(initialMeasure.coerceIn(1, score.measureCount))
    }
    val measures = (1..score.measureCount).map { stringResource(R.string.score_import_tab_measure, it) }
    val beatTickOptions = (0 until score.measureTicks).map { tick -> score.beatPositionLabel(tick) }
    val strings = remember { (1..6).map(Int::toString) }
    val chordReferenceOption = stringResource(R.string.score_chord_reference_x)
    val frets = remember(maximumFret, chordReferenceOption) {
        (0..maximumFret).map(Int::toString) + chordReferenceOption
    }
    val techniques = tablatureTechniqueOptions()
    val techniqueOptions = techniques.map { it.second }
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
                        TextButton(
                            onClick = { onNoteRemoved(index) },
                            modifier = Modifier.semantics { contentDescription = removeNote },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) { Text("−", color = MaterialTheme.colorScheme.error) }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        OptionMenu("$stringLabelPrefix ${note.stringNumber}", strings, Modifier.weight(0.85f)) {
                            onEventChanged(index, event.copy(notes = listOf(note.copy(stringNumber = it + 1))))
                        }
                        OptionMenu("$fretLabelPrefix $fretLabel", frets, Modifier.weight(1f)) {
                            val updatedNote = if (it > maximumFret) {
                                note.copy(fret = 0, chordReference = true)
                            } else {
                                note.copy(fret = it, chordReference = false)
                            }
                            onEventChanged(index, event.copy(notes = listOf(updatedNote)))
                        }
                        val selected = techniques.firstOrNull { it.first == note.art }?.second ?: note.art
                        OptionMenu(selected, techniqueOptions, Modifier.weight(1.4f)) {
                            onEventChanged(index, event.copy(notes = listOf(note.copy(art = techniques[it].first))))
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
internal fun tablatureDurationOptions(score: TablatureScore, startTick: Int = 0): List<Pair<Int, String>> {
    val candidates = buildList {
        val quarter = score.ticksPerBeat
        add(4 * quarter to stringResource(R.string.score_note_duration_whole))
        add(3 * quarter to stringResource(R.string.score_note_duration_dotted_half))
        add(2 * quarter to stringResource(R.string.score_note_duration_half))
        if (quarter % 2 == 0) add(3 * quarter / 2 to stringResource(R.string.score_note_duration_dotted_quarter))
        add(quarter to stringResource(R.string.score_note_duration_quarter))
        if (quarter % 2 == 0) add(3 * quarter / 4 to stringResource(R.string.score_note_duration_dotted_eighth))
        if (quarter % 2 == 0) add(quarter / 2 to stringResource(R.string.score_note_duration_eighth))
        if (quarter % 4 == 0) add(quarter / 4 to stringResource(R.string.score_note_duration_sixteenth))
    }
    val remainingTicks = score.measureTicks - startTick
    return candidates
        .filter { (ticks, _) -> ticks in 1..remainingTicks }
        .distinctBy { it.first }
        .sortedByDescending { it.first }
}

@Composable
internal fun tablatureTechniqueOptions(): List<Pair<String, String>> = listOf(
    "PICK" to stringResource(R.string.score_import_art_pick),
    "STRUM_DOWN" to stringResource(R.string.technique_strum_down),
    "STRUM_UP" to stringResource(R.string.technique_strum_up),
    "ARP_ROLL" to stringResource(R.string.score_art_roll_up),
    "ARP_DOWN" to stringResource(R.string.score_art_roll_down),
    "HAMMER" to stringResource(R.string.score_import_art_hammer),
    "PULL" to stringResource(R.string.score_import_art_pull),
    "SLIDE" to stringResource(R.string.score_import_art_slide),
    "SLIDE_IN" to stringResource(R.string.score_import_art_slide_in),
    "SLIDE_OUT" to stringResource(R.string.score_import_art_slide_out),
    "VIBRATO" to stringResource(R.string.score_import_art_vibrato),
    "BEND_UP" to stringResource(R.string.score_import_art_bend),
    "BEND_QUARTER" to stringResource(R.string.score_import_art_bend_quarter),
    "BEND_HALF_UP" to stringResource(R.string.score_import_art_bend_half),
    "BEND_UP_REL" to stringResource(R.string.score_import_art_bend_rel),
    "BEND_HOLD_UP" to stringResource(R.string.score_import_art_bend_hold),
    "PREBEND_REL" to stringResource(R.string.score_import_art_prebend_rel),
    "VIB_BEND_TAIL" to stringResource(R.string.score_import_art_vib_bend_tail),
    "TAP" to stringResource(R.string.score_import_art_tap),
    "TRILL" to stringResource(R.string.score_import_art_trill),
    "HARMONIC" to stringResource(R.string.score_import_art_harmonic),
    "PALM_MUTE" to stringResource(R.string.score_import_art_palm_mute),
    "LET_RING" to stringResource(R.string.score_import_art_let_ring),
    "DEAD_NOTE" to stringResource(R.string.score_import_art_dead)
)
