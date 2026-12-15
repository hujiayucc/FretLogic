package com.hujiayucc.fretlogic.ui.workbench

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.audio.engine.AndroidGuitarAudioEngine
import com.hujiayucc.fretlogic.core.audio.engine.PlaybackTransport
import com.hujiayucc.fretlogic.ui.components.WorkbenchGlyph
import com.hujiayucc.fretlogic.ui.components.WorkbenchIcon
import com.hujiayucc.fretlogic.ui.components.WorkbenchIconButton

internal fun playbackFraction(bar: Int, step: Int, bars: Int, steps: Int): Float {
    if (bars < 1 || steps < 1) return 0f
    return ((bar + step.coerceIn(0, steps).toFloat() / steps) / bars).coerceIn(0f, 1f)
}

/** Tick collection stays here so a moving cursor never recomposes the entire workbench. */
@Composable
internal fun WorkbenchPlayer(
    audio: AndroidGuitarAudioEngine, transport: PlaybackTransport?, titleId: Int,
    compact: Boolean, toggle: () -> Unit, open: () -> Unit, stop: () -> Unit, modifier: Modifier = Modifier
) {
    val cursor by audio.playbackPosition.collectAsState()
    val title = stringResource(titleId)
    val source = stringResource(R.string.ui_now_playing, title)
    val bar = cursor?.barIndex ?: 0
    val bars = transport?.barCount ?: 0
    val steps = transport?.stepsPerBar ?: 0
    val fraction = playbackFraction(bar, if (cursor?.isCountIn == true) 0 else cursor?.stepIndex ?: 0, bars, steps)
    Surface(modifier, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 3.dp) {
        BoxWithConstraints {
            val showWave = maxWidth >= 410.dp
            val arrows = !compact && bars > 1 && transport != null &&
                transport.source != com.hujiayucc.fretlogic.core.audio.engine.PlaybackSource.PRACTICE && maxWidth >= 324.dp
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    WorkbenchIconButton(if (compact) WorkbenchIcon.Up else WorkbenchIcon.Down,
                        stringResource(if (compact) R.string.ui_expand_player else R.string.ui_collapse_player), onClick = toggle)
                    Row(Modifier.weight(1f).heightIn(min = 48.dp).clickable(onClick = open)
                        .semantics { contentDescription = source }, verticalAlignment = Alignment.CenterVertically) {
                        if (showWave) {
                            WorkbenchGlyph(WorkbenchIcon.Audio)
                            Spacer(Modifier.width(8.dp))
                        }
                        Column {
                            Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (bars > 0 && !compact) Text(if (cursor?.isCountIn == true)
                                stringResource(R.string.label_count_in, (cursor?.stepIndex ?: 0) / 2 + 1)
                                else (bar + 1).toString() + " / " + bars,
                                style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (arrows) {
                        WorkbenchIconButton(WorkbenchIcon.Previous, stringResource(R.string.ui_previous_bar),
                            enabled = transport.canSkip && bar > 0) { audio.skipToBar(transport.id, bar - 1) }
                    }
                    if (transport?.canPause == true) {
                        WorkbenchIconButton(if (transport.paused) WorkbenchIcon.Play else WorkbenchIcon.Pause,
                            stringResource(if (transport.paused) R.string.ui_resume else R.string.transcribe_sync_pause),
                            filled = true) { audio.setPaused(transport.id, !transport.paused) }
                    }
                    if (arrows) {
                        WorkbenchIconButton(WorkbenchIcon.Next, stringResource(R.string.ui_next_bar),
                            enabled = transport.canSkip && bar + 1 < bars) { audio.skipToBar(transport.id, bar + 1) }
                    }
                    WorkbenchIconButton(WorkbenchIcon.Stop, stringResource(R.string.label_stop), filled = true, onClick = stop)
                }
                if (bars > 0 && !compact) {
                    LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                }
            }
        }
    }
}
