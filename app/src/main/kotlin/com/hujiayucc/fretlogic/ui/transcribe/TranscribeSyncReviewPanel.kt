package com.hujiayucc.fretlogic.ui.transcribe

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
import androidx.compose.material3.Switch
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
import com.hujiayucc.fretlogic.core.transcribe.api.GridSubdivision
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

            if (audioAvailable) {
                AudioPosition(syncState, position, onTogglePlayPause, onSeekAudioMs)

                // Speed & A-B Loop
                Text(
                    text = stringResource(R.string.transcribe_sync_speed, syncState.speed),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(0.50f, 0.75f, 1.00f).forEach { spd ->
                        FilterChip(
                            selected = kotlin.math.abs(syncState.speed - spd) < 0.02f,
                            onClick = { onSpeedChanged(spd) },
                            label = { Text(String.format(Locale.ROOT, "%.2fx", spd)) }
                        )
                    }
                    OutlinedButton(
                        onClick = onSetLoopA,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) { Text(stringResource(R.string.transcribe_sync_loop_a), maxLines = 1) }
                    OutlinedButton(
                        onClick = onSetLoopB,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) { Text(stringResource(R.string.transcribe_sync_loop_b), maxLines = 1) }
                    if (syncState.loopStartMs != null || syncState.loopEndMs != null) {
                        TextButton(
                            onClick = onClearLoop,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                        ) { Text(stringResource(R.string.transcribe_sync_loop_clear), maxLines = 1) }
                    }
                }
                if (syncState.loopStartMs != null && syncState.loopEndMs != null) {
                    Text(
                        text = stringResource(
                            R.string.transcribe_sync_loop_range,
                            syncState.loopStartMs / 1000.0,
                            syncState.loopEndMs / 1000.0
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                // Mix Balance Slider (Original Audio <-> Synthesized TAB)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.transcribe_sync_mix),
                        style = MaterialTheme.typography.bodySmall
                    )
                    FretSlider(
                        value = syncState.mixBalance,
                        onValueChange = onMixBalanceChanged,
                        modifier = Modifier.weight(1f)
                    )
                }

                HorizontalDivider()
            }
            // Live Recompute Panel (< 50ms)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = stringResource(R.string.transcribe_recompute_bpm, activeBpm),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
                TextButton(
                    onClick = { onConfigRecompute { it.copy(manualBpm = ((it.manualBpm ?: syncState.estimatedBpm).roundToInt() - 1).coerceIn(40, 240).toFloat()) } },
                    contentPadding = PaddingValues(horizontal = 6.dp)
                ) { Text("−") }
                TextButton(
                    onClick = { onConfigRecompute { it.copy(manualBpm = ((it.manualBpm ?: syncState.estimatedBpm).roundToInt() + 1).coerceIn(40, 240).toFloat()) } },
                    contentPadding = PaddingValues(horizontal = 6.dp)
                ) { Text("+") }
                OutlinedButton(
                    onClick = { onConfigRecompute { it.copy(manualBpm = ((it.manualBpm ?: syncState.estimatedBpm) * 0.5f).coerceIn(40f, 240f)) } },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) { Text(stringResource(R.string.transcribe_half_bpm)) }
                OutlinedButton(
                    onClick = { onConfigRecompute { it.copy(manualBpm = ((it.manualBpm ?: syncState.estimatedBpm) * 2f).coerceIn(40f, 240f)) } },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) { Text(stringResource(R.string.transcribe_double_bpm)) }
                OutlinedButton(
                    onClick = {
                        tapTempoTracker.tap(SystemClock.elapsedRealtime())?.let { tapped ->
                            onConfigRecompute { it.copy(manualBpm = tapped.toFloat()) }
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) { Text(stringResource(R.string.transcribe_tap_tempo), maxLines = 1) }
            }

            // Grid Offset fine-tuning (+/-10ms & interactive waveform drag alignment)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.transcribe_grid_offset, offsetMs),
                    style = MaterialTheme.typography.bodySmall
                )
                TextButton(
                    onClick = {
                        onConfigRecompute { it.copy(gridOffsetSec = (it.gridOffsetSec - 0.010).coerceAtLeast(0.0)) }
                    },
                    contentPadding = PaddingValues(horizontal = 6.dp)
                ) { Text("-10ms") }
                FretSlider(
                    value = cfg.gridOffsetSec.toFloat().coerceIn(0f, 1.5f),
                    onValueChange = { nextSec ->
                        onConfigRecompute { it.copy(gridOffsetSec = nextSec.toDouble()) }
                    },
                    valueRange = 0f..1.5f,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = {
                        onConfigRecompute { it.copy(gridOffsetSec = (it.gridOffsetSec + 0.010).coerceAtMost(2.0)) }
                    },
                    contentPadding = PaddingValues(horizontal = 6.dp)
                ) { Text("+10ms") }
            }
            if (syncState.introWaveformPeaks.isNotEmpty()) {
                GridOffsetWaveformAligner(
                    peaks = syncState.introWaveformPeaks,
                    binSec = syncState.introWaveformBinSec,
                    bpm = activeBpm,
                    gridOffsetSec = cfg.gridOffsetSec,
                    onOffsetChanged = { nextSec ->
                        onConfigRecompute { it.copy(gridOffsetSec = nextSec) }
                    }
                )
                Text(
                    text = stringResource(R.string.transcribe_waveform_drag_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Subdivision & Chord detection & Cleaner sensitivity
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(
                    GridSubdivision.SIXTEENTH to "1/16",
                    GridSubdivision.EIGHTH to "1/8",
                    GridSubdivision.TRIPLET_EIGHTH to "1/8T"
                ).forEach { (sub, label) ->
                    FilterChip(
                        selected = cfg.subdivision == sub,
                        onClick = { onConfigRecompute { it.copy(subdivision = sub) } },
                        label = { Text(label) }
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.transcribe_detect_chords),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Switch(
                        checked = cfg.detectChords,
                        onCheckedChange = { enabled -> onConfigRecompute { it.copy(detectChords = enabled) } }
                    )
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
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

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.transcribe_sensitivity),
                    style = MaterialTheme.typography.bodySmall
                )
                val sensitivity = (1f - (cfg.cleanerMinConfidence / 0.6f)).coerceIn(0f, 1f)
                FretSlider(
                    value = sensitivity,
                    onValueChange = { sens ->
                        val minConf = ((1f - sens.coerceIn(0f, 1f)) * 0.6f)
                        onConfigRecompute { it.copy(cleanerMinConfidence = minConf) }
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

private fun formatTimeSec(sec: Double): String {
    val clamped = sec.coerceAtLeast(0.0)
    val mins = (clamped / 60.0).toInt()
    val rem = clamped - mins * 60.0
    return String.format(Locale.ROOT, "%d:%04.1f", mins, rem)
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
                detectHorizontalDragGestures { change, dragAmount ->
                    change.consume()
                    val widthPx = size.width.toFloat().coerceAtLeast(1f)
                    val deltaSec = (dragAmount / widthPx) * windowDurationSec
                    val next = (latestOffset + deltaSec).coerceIn(0.0, 2.0)
                    latestOnChange(next)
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
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Button(
            onClick = onTogglePlayPause,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(
                stringResource(
                    if (syncState.isPlaying) R.string.transcribe_sync_pause else R.string.transcribe_sync_play
                ),
                maxLines = 1
            )
        }
        val durMs = syncState.durationMs.coerceAtLeast(1L)
        FretSlider(
            value = (position().toFloat() / durMs.toFloat()).coerceIn(0f, 1f),
            onValueChange = { frac -> onSeekAudioMs((frac * durMs).toLong()) },
            modifier = Modifier.weight(1f)
        )
        Text(
            text = "${formatTimeSec(position() / 1000.0)} / ${formatTimeSec(durMs / 1000.0)}",
            style = MaterialTheme.typography.labelSmall
        )
    }
}
