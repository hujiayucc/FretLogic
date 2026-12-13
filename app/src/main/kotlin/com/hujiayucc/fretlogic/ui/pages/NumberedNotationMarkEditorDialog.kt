package com.hujiayucc.fretlogic.ui.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationMarkKind
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationScoreMark
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.ui.components.displayLabel
import com.hujiayucc.fretlogic.ui.shared.OptionMenu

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
