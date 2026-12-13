package com.hujiayucc.fretlogic.ui.transcribe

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
import androidx.compose.material3.Switch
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
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TranscriptionParameters.Fields(busy: Boolean) {
    val tapTempoTracker = remember { TapTempoTracker() }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedTextField(
            value = bpmText,
            onValueChange = { bpmText = it.filter(Char::isDigit).take(3) },
            enabled = !busy,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            label = { Text(stringResource(R.string.transcribe_bpm_hint)) },
            modifier = Modifier.weight(1f)
        )
        OutlinedButton(
            onClick = {
                tapTempoTracker.tap(SystemClock.elapsedRealtime())?.let { tapped ->
                    bpmText = tapped.toString()
                }
            },
            enabled = !busy
        ) {
            Text(stringResource(R.string.transcribe_tap_tempo), maxLines = 1)
        }
    }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        listOf(
            GridSubdivision.SIXTEENTH to "1/16",
            GridSubdivision.EIGHTH to "1/8",
            GridSubdivision.TRIPLET_EIGHTH to "1/8T"
        ).forEach { (sub, label) ->
            FilterChip(
                selected = subdivision == sub,
                onClick = { subdivision = sub },
                enabled = !busy,
                label = { Text(label) }
            )
        }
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

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.transcribe_detect_chords),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium
        )
        Switch(
            checked = detectChords,
            onCheckedChange = { detectChords = it },
            enabled = !busy
        )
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
            onValueChange = { clipStartText = it.filter { ch -> ch.isDigit() || ch == '.' }.take(7) },
            enabled = !busy,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            label = { Text(stringResource(R.string.transcribe_clip_start_hint)) },
            modifier = Modifier.weight(1f)
        )
        OutlinedTextField(
            value = clipEndText,
            onValueChange = { clipEndText = it.filter { ch -> ch.isDigit() || ch == '.' }.take(7) },
            enabled = !busy,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            label = { Text(stringResource(R.string.transcribe_clip_end_hint)) },
            modifier = Modifier.weight(1f)
        )
    }
}
