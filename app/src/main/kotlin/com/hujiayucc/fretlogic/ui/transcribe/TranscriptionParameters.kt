package com.hujiayucc.fretlogic.ui.transcribe

import com.hujiayucc.fretlogic.ui.shared.WorkbenchSwitch
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.platform.LocalDensity
import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.transcribe.api.GridSubdivision
import com.hujiayucc.fretlogic.core.transcribe.api.PlayingStyle
import com.hujiayucc.fretlogic.core.transcribe.rhythm.TapTempoTracker

internal class TranscriptionParameters {
    var bpmText by mutableStateOf("")
    var clipStartText by mutableStateOf("")
    var clipEndText by mutableStateOf("")
    var timeSignature by mutableStateOf(4 to 4)
    var subdivision by mutableStateOf(GridSubdivision.SIXTEENTH)
    var playingStyle by mutableStateOf(PlayingStyle.AUTO)
    var detectChords by mutableStateOf(true)
    val validBpm get() = bpmText.isBlank() || (bpmText.toIntOrNull() ?: 0) in 40..240
    val start get() = clipStartText.seconds()
    val end get() = clipEndText.seconds()

    fun validClip(durationSec: Double?): Boolean {
        val from = start ?: if (clipStartText.isBlank()) 0.0 else return false
        val to = end ?: if (clipEndText.isBlank()) durationSec else return false
        return from >= 0.0 && (to == null || to > from && (durationSec == null || to <= durationSec))
    }

    companion object {
        val Saver = listSaver<TranscriptionParameters, Any>(
            save = { with(it) { listOf(bpmText, clipStartText, clipEndText, timeSignature.first,
                timeSignature.second, subdivision.name, playingStyle.name, detectChords) } },
            restore = { values ->
                TranscriptionParameters().apply {
                    bpmText = values[0] as String
                    clipStartText = values[1] as String
                    clipEndText = values[2] as String
                    timeSignature = (values[3] as Int) to (values[4] as Int)
                    subdivision = GridSubdivision.valueOf(values[5] as String)
                    playingStyle = PlayingStyle.valueOf(values[6] as String)
                    detectChords = values[7] as Boolean
                }
            }
        )
    }
}

private fun String.seconds() = trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

internal val GridSubdivision.label: String get() = when (this) {
    GridSubdivision.SIXTEENTH -> "1/16"
    GridSubdivision.EIGHTH -> "1/8"
    GridSubdivision.TRIPLET_EIGHTH -> "1/8T"
}


@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TranscriptionParameters.Fields(busy: Boolean) {
    val tapTempoTracker = remember { TapTempoTracker() }
    val field: @Composable (Modifier) -> Unit = { modifier ->
        OutlinedTextField(
            value = bpmText,
            onValueChange = { bpmText = it.filter(Char::isDigit).take(3) },
            enabled = !busy, isError = !validBpm,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            label = { Text(stringResource(R.string.transcribe_bpm_hint)) },
            modifier = modifier
        )
    }
    val tap: @Composable () -> Unit = {
        OutlinedButton(
            onClick = {
                tapTempoTracker.tap(SystemClock.elapsedRealtime())?.let { bpmText = it.toString() }
            },
            enabled = !busy
        ) { Text(stringResource(R.string.transcribe_tap_tempo)) }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth / LocalDensity.current.fontScale < 280.dp) {
            androidx.compose.foundation.layout.Column {
                field(Modifier.fillMaxWidth())
                tap()
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                field(Modifier.weight(1f))
                tap()
            }
        }
    }
    if (!validBpm) Text(stringResource(R.string.ui_invalid_bpm),
        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun SubdivisionChips(selected: GridSubdivision, enabled: Boolean, onChoose: (GridSubdivision) -> Unit) {
    Text(stringResource(R.string.ui_grid), style = MaterialTheme.typography.labelMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(GridSubdivision.SIXTEENTH, GridSubdivision.EIGHTH, GridSubdivision.TRIPLET_EIGHTH).forEach { sub ->
            FilterChip(
                selected = selected == sub, onClick = { onChoose(sub) }, enabled = enabled,
                label = { Text(sub.label) }
            )
        }
    }
    if (selected == GridSubdivision.TRIPLET_EIGHTH) {
        Text(stringResource(R.string.ui_triplets), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun TranscriptionParameters.Advanced(busy: Boolean, validClip: Boolean) {
    SubdivisionChips(subdivision, !busy) { subdivision = it }
    Text(stringResource(R.string.score_time_signature), style = MaterialTheme.typography.labelMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(4 to 4, 3 to 4, 6 to 8).forEach { ts ->
            FilterChip(
                selected = timeSignature == ts,
                onClick = { timeSignature = ts },
                enabled = !busy,
                label = { Text("${ts.first}/${ts.second}") }
            )
        }
    }

    Text(
        text = stringResource(R.string.transcribe_playing_style),
        style = MaterialTheme.typography.labelMedium
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        listOf(
            PlayingStyle.AUTO to R.string.transcribe_style_auto,
            PlayingStyle.FINGERSTYLE to R.string.transcribe_style_fingerstyle,
            PlayingStyle.STRUMMING to R.string.transcribe_style_strumming
        ).forEach { (style, labelRes) ->
            FilterChip(
                selected = playingStyle == style,
                onClick = { playingStyle = style },
                enabled = !busy,
                label = { Text(stringResource(labelRes)) }
            )
        }
    }

    WorkbenchSwitch(detectChords, { detectChords = it }, enabled = !busy) {
        Text(stringResource(R.string.transcribe_detect_chords), style = MaterialTheme.typography.bodyMedium)
    }

    Text(
        text = stringResource(R.string.transcribe_clip_range),
        style = MaterialTheme.typography.labelMedium
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = clipStartText,
            onValueChange = { clipStartText = it.replace(',', '.').filter { ch -> ch.isDigit() || ch == '.' }.take(9) },
            isError = !validClip,
            enabled = !busy,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            label = { Text(stringResource(R.string.transcribe_clip_start_hint)) },
            modifier = Modifier.weight(1f)
        )
        OutlinedTextField(
            value = clipEndText,
            onValueChange = { clipEndText = it.replace(',', '.').filter { ch -> ch.isDigit() || ch == '.' }.take(9) },
            isError = !validClip,
            enabled = !busy,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            label = { Text(stringResource(R.string.transcribe_clip_end_hint)) },
            modifier = Modifier.weight(1f)
        )
    }
}
