package com.hujiayucc.fretlogic.ui.transcribe

import com.hujiayucc.fretlogic.ui.shared.WorkbenchSwitch
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.hujiayucc.fretlogic.ui.shared.Disclosure
import com.hujiayucc.fretlogic.ui.shared.AdaptivePanes
import com.hujiayucc.fretlogic.ui.shared.rememberTickFeedback
import androidx.compose.ui.platform.LocalDensity
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.transcribe.api.PlayingStyle
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionConfig
import com.hujiayucc.fretlogic.core.transcribe.mapping.RecomputeConflictReason
import com.hujiayucc.fretlogic.core.transcribe.rhythm.TapTempoTracker
import com.hujiayucc.fretlogic.transcribe.SyncReviewUiState
import com.hujiayucc.fretlogic.ui.components.FretSlider
import com.hujiayucc.fretlogic.ui.theme.GlassSurface
import com.hujiayucc.fretlogic.workbench.PendingScoreRecompute
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TranscribeSyncReviewPanel(
    syncState: SyncReviewUiState,
    audioAvailable: Boolean = true,
    position: () -> Long = { syncState.currentAudioMs },
    onTogglePlayPause: () -> Unit,
    onSeekAudioMs: (Long) -> Unit,
    onSpeedChanged: (Float) -> Unit,
    onMixBalanceChanged: (Float) -> Unit,
    onSetLoopA: () -> Unit,
    onSetLoopB: () -> Unit,
    onClearLoop: () -> Unit,
    onConfigRecompute: ((TranscriptionConfig) -> TranscriptionConfig) -> Unit,
    historyAvailable: Boolean
) {
    val cfg = syncState.requestedConfig
    val activeBpm = (cfg.manualBpm ?: syncState.estimatedBpm).roundToInt().coerceIn(40, 240)
    val offsetMs = (cfg.gridOffsetSec * 1000.0).roundToInt()
    val tapTempoTracker = remember { TapTempoTracker() }
    val feedback = rememberTickFeedback()

    fun tempo(change: (Float) -> Float) {
        onConfigRecompute {
            it.copy(manualBpm = change(it.manualBpm ?: syncState.estimatedBpm).coerceIn(40f, 240f))
        }
        feedback()
    }

    fun nudge(deltaMs: Int) {
        onConfigRecompute {
            it.copy(gridOffsetSec = (((it.gridOffsetSec * 1000).roundToInt() + deltaMs).coerceIn(0, 2000)) / 1000.0)
        }
        feedback()
    }

    GlassSurface(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = stringResource(R.string.transcribe_draft_badge),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )

            if (!historyAvailable) {
                Text(stringResource(R.string.draft_history), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
            }

            AdaptivePanes(threshold = 680.dp * LocalDensity.current.fontScale.coerceAtLeast(1f), first = {
                if (audioAvailable) {
                    AudioPosition(syncState, position, onTogglePlayPause, onSeekAudioMs)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0.5f, 0.75f, 1f).forEach { speed ->
                            val name = stringResource(R.string.transcribe_sync_speed, speed)
                            FilterChip(
                                selected = kotlin.math.abs(syncState.speed - speed) < 0.02f,
                                onClick = { onSpeedChanged(speed); feedback() },
                                modifier = Modifier.semantics { contentDescription = name },
                                label = { Text(String.format(Locale.ROOT, "%.2f×", speed)) }
                            )
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val padding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        OutlinedButton({ onSetLoopA(); feedback() }, contentPadding = padding) {
                            Text(stringResource(R.string.transcribe_sync_loop_a))
                        }
                        OutlinedButton({ onSetLoopB(); feedback() }, contentPadding = padding) {
                            Text(stringResource(R.string.transcribe_sync_loop_b))
                        }
                        if (syncState.loopStartMs != null || syncState.loopEndMs != null) {
                            TextButton(onClearLoop, contentPadding = padding) {
                                Text(stringResource(R.string.transcribe_sync_loop_clear))
                            }
                        }
                    }
                    if (syncState.loopStartMs != null && syncState.loopEndMs != null) {
                        Text(
                            stringResource(R.string.transcribe_sync_loop_range,
                                syncState.loopStartMs / 1000.0, syncState.loopEndMs / 1000.0),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary
                        )
                    }
                    val mix = stringResource(R.string.transcribe_sync_mix)
                    Text(mix, style = MaterialTheme.typography.labelMedium)
                    FretSlider(syncState.mixBalance, onMixBalanceChanged,
                        Modifier.fillMaxWidth().semantics { contentDescription = mix })
                }
                val title = stringResource(R.string.transcribe_grid_offset, offsetMs)
                Text(title, style = MaterialTheme.typography.titleSmall)
                if (syncState.introWaveformPeaks.isNotEmpty()) {
                    GridOffsetWaveformAligner(
                        syncState.introWaveformPeaks, syncState.introWaveformBinSec, activeBpm, cfg.gridOffsetSec
                    ) { nextSec -> onConfigRecompute { it.copy(gridOffsetSec = nextSec) } }
                    Text(stringResource(R.string.transcribe_waveform_drag_hint),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ nudge(-10) }, enabled = offsetMs > 0, contentPadding = PaddingValues(6.dp)) { Text("−10 ms") }
                    FretSlider(
                        value = cfg.gridOffsetSec.toFloat(),
                        onValueChange = { next -> onConfigRecompute { it.copy(gridOffsetSec = next.toDouble()) } },
                        valueRange = 0f..2f,
                        modifier = Modifier.weight(1f).semantics { contentDescription = title }
                    )
                    TextButton({ nudge(10) }, enabled = offsetMs < 2000, contentPadding = PaddingValues(6.dp)) { Text("+10 ms") }
                }
            }, second = {
                Text(stringResource(R.string.transcribe_recompute_bpm, activeBpm), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val padding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    OutlinedButton({ tempo { it - 1f } }, enabled = activeBpm > 40, contentPadding = padding) {
                        Text("−1 BPM")
                    }
                    OutlinedButton({ tempo { it + 1f } }, enabled = activeBpm < 240, contentPadding = padding) {
                        Text("+1 BPM")
                    }
                    OutlinedButton({
                        tapTempoTracker.tap(SystemClock.elapsedRealtime())?.let { tapped -> tempo { tapped.toFloat() } }
                    }, contentPadding = padding) { Text(stringResource(R.string.transcribe_tap_tempo)) }
                    OutlinedButton({ tempo { it / 2f } }, enabled = activeBpm >= 80, contentPadding = padding) {
                        Text(stringResource(R.string.transcribe_half_bpm))
                    }
                    OutlinedButton({ tempo { it * 2f } }, enabled = activeBpm <= 120, contentPadding = padding) {
                        Text(stringResource(R.string.transcribe_double_bpm))
                    }
                    if (cfg.manualBpm != null) TextButton({
                        onConfigRecompute { it.copy(manualBpm = null) }
                    }) { Text(stringResource(R.string.transcribe_style_auto)) }
                }
                SubdivisionChips(cfg.subdivision, true) { sub ->
                    onConfigRecompute { it.copy(subdivision = sub) }
                }
                HorizontalDivider()
                Disclosure(stringResource(R.string.ui_advanced),
                    summary = stringResource(R.string.transcribe_playing_style) + " · " +
                        stringResource(R.string.transcribe_sensitivity)) {
                    WorkbenchSwitch(cfg.detectChords, { enabled ->
                        onConfigRecompute { it.copy(detectChords = enabled) }
                    }) {
                        Text(stringResource(R.string.transcribe_detect_chords), style = MaterialTheme.typography.bodyMedium)
                    }
                    Text(stringResource(R.string.transcribe_playing_style), style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            PlayingStyle.AUTO to R.string.transcribe_style_auto,
                            PlayingStyle.FINGERSTYLE to R.string.transcribe_style_fingerstyle,
                            PlayingStyle.STRUMMING to R.string.transcribe_style_strumming
                        ).forEach { (style, labelRes) ->
                            FilterChip(
                                selected = cfg.playingStyle == style,
                                onClick = { onConfigRecompute { it.copy(playingStyle = style) } },
                                label = { Text(stringResource(labelRes)) }
                            )
                        }
                    }
                    val label = stringResource(R.string.transcribe_sensitivity)
                    Text(label, style = MaterialTheme.typography.labelMedium)
                    FretSlider(
                        value = 1f - cfg.cleanerMinConfidence / 0.6f,
                        onValueChange = { value -> onConfigRecompute { it.copy(cleanerMinConfidence = (1f - value) * 0.6f) } },
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = label }
                    )
                }
            })
        }
    }
}

internal fun formatTimeSec(sec: Double): String {
    val tenths = (sec.coerceAtLeast(0.0) * 10.0).roundToInt()
    return String.format(Locale.ROOT, "%d:%02d.%d", tenths / 600, tenths / 10 % 60, tenths % 10)
}

@Composable
private fun GridOffsetWaveformAligner(
    peaks: List<Float>,
    binSec: Double,
    bpm: Int,
    gridOffsetSec: Double,
    onOffsetChanged: (Double) -> Unit
) {
    val windowDurationSec = (peaks.size * binSec).coerceAtLeast(1.0)
    val latestOffset by rememberUpdatedState(gridOffsetSec)
    val latestOnChange by rememberUpdatedState(onOffsetChanged)
    val waveColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    val beatColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.7f)
    val downbeatColor = MaterialTheme.colorScheme.primary
    val bgColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bgColor)
            .pointerInput(windowDurationSec) {
                var offset = latestOffset
                detectHorizontalDragGestures(onDragStart = { offset = latestOffset }) { change, dragAmount ->
                    change.consume()
                    val widthPx = size.width.toFloat().coerceAtLeast(1f)
                    val deltaSec = (dragAmount / widthPx) * windowDurationSec
                    offset = (offset + deltaSec).coerceIn(0.0, 2.0)
                    latestOnChange(offset)
                }
            }
    ) {
        val w = size.width
        val h = size.height
        val midY = h * 0.5f
        val barCount = peaks.size
        if (barCount > 0) {
            val stepX = w / barCount.toFloat()
            val strokeW = stepX.coerceAtLeast(1f)
            for (i in 0 until barCount) {
                val amp = peaks[i].coerceIn(0f, 1f) * (h * 0.44f)
                val x = (i + 0.5f) * stepX
                drawLine(
                    color = waveColor,
                    start = Offset(x, midY - amp),
                    end = Offset(x, midY + amp),
                    strokeWidth = strokeW
                )
            }
        }
        val beatSec = 60.0 / bpm.coerceIn(40, 240)
        var t = gridOffsetSec
        var beatIdx = 0
        while (t <= windowDurationSec && beatIdx < 64) {
            val x = ((t / windowDurationSec) * w).toFloat()
            if (x in 0f..w) {
                val isDownbeat = beatIdx == 0
                drawLine(
                    color = if (isDownbeat) downbeatColor else beatColor,
                    start = Offset(x, 0f),
                    end = Offset(x, h),
                    strokeWidth = if (isDownbeat) 3.dp.toPx() else 1.dp.toPx()
                )
            }
            t += beatSec
            beatIdx++
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RecomputeProposalCard(
    proposal: PendingScoreRecompute,
    current: com.hujiayucc.fretlogic.core.theory.codec.TablatureScore?,
    onResolve: (Boolean) -> Unit
) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { onResolve(false) },
        confirmButton = { OutlinedButton(onClick = { onResolve(false) }) { Text(stringResource(R.string.draft_keep)) } },
        dismissButton = { TextButton(onClick = { onResolve(true) }) { Text(stringResource(R.string.draft_apply)) } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.draft_conflict), style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.error)
                Text(stringResource(R.string.draft_conflict_body))
                Text(stringResource(R.string.draft_compare, noteCount(current), noteCount(proposal.result.score)))
                proposal.result.conflicts.groupBy { it.reason }.forEach { (reason, conflicts) ->
                    val label = when (reason) {
                        RecomputeConflictReason.EDIT_HISTORY_MISSING -> R.string.draft_history
                        RecomputeConflictReason.MEASURE_STRUCTURE_CHANGED -> R.string.draft_structure
                        RecomputeConflictReason.NOTE_POSITION_AMBIGUOUS,
                        RecomputeConflictReason.FINGERING_UNAVAILABLE -> R.string.draft_mapping
                        RecomputeConflictReason.EDIT_COLLISION,
                        RecomputeConflictReason.DURATION_OUT_OF_RANGE -> R.string.draft_overlap
                    }
                    val measures = conflicts.flatMap { it.measures }.distinct().sorted()
                    if (measures.isNotEmpty()) Text(
                        stringResource(label) + " · " + stringResource(R.string.draft_measures, measures.joinToString())
                    ) else Text(stringResource(label))
                }
            }
        }
    )
}

private fun noteCount(score: com.hujiayucc.fretlogic.core.theory.codec.TablatureScore?): Int =
    score?.events?.sumOf { it.notes.size } ?: 0


@Composable
private fun AudioPosition(
    syncState: SyncReviewUiState, position: () -> Long,
    onTogglePlayPause: () -> Unit, onSeekAudioMs: (Long) -> Unit
) {
    val duration = syncState.durationMs.coerceAtLeast(1L)
    val current = position().coerceIn(0L, duration)
    val time = "${formatTimeSec(current / 1000.0)} / ${formatTimeSec(duration / 1000.0)}"
    val speed = stringResource(R.string.transcribe_sync_speed, syncState.speed)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onClick = onTogglePlayPause, contentPadding = PaddingValues(horizontal = 16.dp)) {
            Text(stringResource(if (syncState.isPlaying) R.string.transcribe_sync_pause else R.string.transcribe_sync_play))
        }
        Column(Modifier.align(Alignment.CenterVertically)) {
            Text(time, style = MaterialTheme.typography.labelLarge)
            Text(speed, style = MaterialTheme.typography.bodySmall)
        }
    }
    val seek = stringResource(R.string.ui_seek_audio)
    FretSlider(
        value = current.toFloat() / duration,
        onValueChange = { fraction -> onSeekAudioMs((fraction * duration).toLong().coerceIn(0L, duration)) },
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = seek; stateDescription = time }
    )
}
