package com.hujiayucc.fretlogic.ui.score

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.codec.TablatureTechnique.*
import com.hujiayucc.fretlogic.ui.components.WorkbenchGlyph
import com.hujiayucc.fretlogic.ui.components.WorkbenchIcon
import com.hujiayucc.fretlogic.ui.shared.LocalWorkbenchPageActive
import com.hujiayucc.fretlogic.ui.shared.OptionMenu

@get:StringRes
internal val TablatureTechnique.label: Int
    get() = when (this) {
        PICK -> R.string.score_import_art_pick
        STRUM_DOWN -> R.string.technique_strum_down
        STRUM_UP -> R.string.technique_strum_up
        ARP_ROLL -> R.string.score_art_roll_up
        ARP_DOWN -> R.string.score_art_roll_down
        HAMMER -> R.string.score_import_art_hammer
        PULL -> R.string.score_import_art_pull
        TIE -> R.string.tab_tie
        SLIDE -> R.string.score_import_art_slide
        SLIDE_UP -> R.string.tab_up
        SLIDE_DOWN -> R.string.tab_down
        LEGATO_SLIDE -> R.string.tab_legato
        SLIDE_IN -> R.string.score_import_art_slide_in
        SLIDE_OUT -> R.string.score_import_art_slide_out
        VIBRATO -> R.string.score_import_art_vibrato
        VIBRATO_WIDE -> R.string.tab_wide
        BEND_UP -> R.string.score_import_art_bend
        BEND_QUARTER -> R.string.score_import_art_bend_quarter
        BEND_HALF_UP -> R.string.score_import_art_bend_half
        BEND_UP_REL -> R.string.score_import_art_bend_rel
        BEND_HOLD_UP -> R.string.score_import_art_bend_hold
        PREBEND -> R.string.tab_prebend
        PREBEND_REL -> R.string.score_import_art_prebend_rel
        VIB_BEND_TAIL -> R.string.score_import_art_vib_bend_tail
        TAP -> R.string.score_import_art_tap
        TRILL -> R.string.score_import_art_trill
        GRACE_NOTE -> R.string.tab_grace
        TREMOLO -> R.string.tab_tremolo
        HARMONIC -> R.string.score_import_art_harmonic
        ARTIFICIAL_HARM -> R.string.tab_artificial
        PINCH_HARM -> R.string.tab_pinch
        TAPPED_HARM -> R.string.tab_tapped
        SLAP_HARMONIC -> R.string.tab_slap_harm
        PALM_MUTE -> R.string.score_import_art_palm_mute
        LET_RING -> R.string.score_import_art_let_ring
        DEAD_NOTE -> R.string.score_import_art_dead
        GHOST_NOTE -> R.string.tab_ghost
        ACCENT -> R.string.tab_accent
        STACCATO -> R.string.tab_staccato
        PERC_SLAP -> R.string.tab_slap
        PERC_TAP -> R.string.tab_body
        SLAP_STRUM -> R.string.tab_slap_strum
    }

private val techniqueGroups = TablatureTechnique.entries.groupBy {
    when (it) {
        PICK, STRUM_DOWN, STRUM_UP, ARP_ROLL, ARP_DOWN, GHOST_NOTE, ACCENT, STACCATO -> R.string.tab_group_attack
        HAMMER, PULL, TIE, SLIDE, SLIDE_UP, SLIDE_DOWN, LEGATO_SLIDE, SLIDE_IN, SLIDE_OUT -> R.string.tab_group_link
        BEND_UP, BEND_QUARTER, BEND_HALF_UP, BEND_UP_REL, BEND_HOLD_UP, PREBEND, PREBEND_REL,
        VIB_BEND_TAIL, VIBRATO, VIBRATO_WIDE -> R.string.tab_group_bend
        HARMONIC, ARTIFICIAL_HARM, PINCH_HARM, TAPPED_HARM, SLAP_HARMONIC -> R.string.tab_group_harm
        PALM_MUTE, LET_RING, DEAD_NOTE -> R.string.tab_group_sustain
        TAP, TRILL, GRACE_NOTE, TREMOLO -> R.string.tab_group_ornament
        PERC_SLAP, PERC_TAP, SLAP_STRUM -> R.string.tab_group_percussion
    }
}

@Composable
internal fun TablatureTechniquePicker(
    selected: TablatureTechnique, modifier: Modifier = Modifier, select: (TablatureTechnique) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val active = LocalWorkbenchPageActive.current
    LaunchedEffect(active) { if (!active) expanded = false }
    val description = stringResource(R.string.tab_choose_technique)
    Box(modifier) {
        TextButton(onClick = { expanded = true }, modifier = Modifier.semantics { contentDescription = description }) {
            Text(stringResource(selected.label))
        }
        DropdownMenu(expanded && active, onDismissRequest = { expanded = false }) {
            for ((title, items) in techniqueGroups) {
                Text(stringResource(title), Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                for (item in items) {
                    val isSelected = item == selected
                    DropdownMenuItem(
                        text = { Text(stringResource(item.label)) },
                        modifier = Modifier.semantics { this.selected = isSelected },
                        trailingIcon = if (isSelected) ({ WorkbenchGlyph(WorkbenchIcon.Check) }) else null,
                        onClick = { expanded = false; select(item) }
                    )
                }
            }
        }
    }
}

@Composable
internal fun HarmonicNodePicker(fret: Int, node: Int?, change: (Int?) -> Unit) {
    val options = (listOf(4, 5, 7, 9, 12, 19, 24).map { it + fret } + listOfNotNull(node)).distinct().sorted()
    val automatic = stringResource(R.string.label_auto) + " (" + (fret + 12) + ")"
    OptionMenu(stringResource(R.string.tab_node) + " · " + (node?.toString() ?: automatic),
        listOf(automatic) + options.map(Int::toString)) { change(options.getOrNull(it - 1)) }
}

internal fun TablatureNoteEvent.withTechnique(articulation: TablatureTechnique): TablatureNoteEvent = copy(
    art = articulation.wireId,
    chordReference = chordReference && !articulation.isUnpitched && !articulation.hasNode && !articulation.isConnection,
    harmonicNodeFret = harmonicNodeFret?.takeIf { articulation.hasNode }
)
