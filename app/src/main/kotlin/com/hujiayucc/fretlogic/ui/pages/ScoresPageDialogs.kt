package com.hujiayucc.fretlogic.ui.pages

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.theory.codec.ScoreDocumentCodec
import com.hujiayucc.fretlogic.core.theory.codec.TablatureDraftMetadata
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.model.Progression
import com.hujiayucc.fretlogic.core.theory.model.Tuning

internal data class TablatureCellPosition(val measure: Int, val tick: Int, val stringNumber: Int, val initialValue: String = "")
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
