package com.hujiayucc.fretlogic.transcribe

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.ExoPlayer
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.transcribe.api.RawTranscription
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionConfig
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionPipeline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SyncReviewUiState(
    val isPlaying: Boolean = false,
    val speed: Float = 1.0f,
    val mixBalance: Float = 0.5f,
    val loopStartMs: Long? = null,
    val loopEndMs: Long? = null,
    val currentTabTimeSec: Double = 0.0,
    val score: TablatureScore? = null
)

class DualTrackSyncController(
    context: Context,
    private val scope: CoroutineScope,
    private val pipeline: TranscriptionPipeline,
    private val onSynthVolumeChanged: (Float) -> Unit,
    private val onSynthSeekAndSync: (tabTimeSec: Double, isPlaying: Boolean, speed: Float) -> Unit
) {
    private val player: ExoPlayer = ExoPlayer.Builder(context).build()
    private val _state = MutableStateFlow(SyncReviewUiState())
    val state: StateFlow<SyncReviewUiState> = _state.asStateFlow()

    private var cachedRaw: RawTranscription? = null
    private var currentConfig: TranscriptionConfig = TranscriptionConfig()
    private var syncJob: Job? = null

    fun attachDraft(raw: RawTranscription, config: TranscriptionConfig, initialScore: TablatureScore) {
        cachedRaw = raw
        currentConfig = config
        player.setMediaItem(MediaItem.fromUri(Uri.parse(raw.sourceUri)))
        player.prepare()
        applyMix(_state.value.mixBalance)
        _state.value = _state.value.copy(score = initialScore)
    }

    fun recompute(newConfig: TranscriptionConfig) {
        val raw = cachedRaw ?: return
        currentConfig = newConfig
        scope.launch {
            val updated = withContext(Dispatchers.Default) {
                pipeline.recomputeFromRaw(raw, newConfig).score
            }
            _state.value = _state.value.copy(score = updated)
        }
    }

    fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 1.5f)
        player.playbackParameters = PlaybackParameters(clamped, 1.0f)
        _state.value = _state.value.copy(speed = clamped)
        syncSynthNow()
    }

    fun setMixBalance(balance: Float) {
        val b = balance.coerceIn(0f, 1f)
        applyMix(b)
        _state.value = _state.value.copy(mixBalance = b)
    }

    fun setAbLoop(startMs: Long?, endMs: Long?) {
        val valid = if (startMs != null && endMs != null && endMs > startMs + 200L) startMs to endMs else null
        _state.value = _state.value.copy(loopStartMs = valid?.first, loopEndMs = valid?.second)
    }

    fun togglePlayPause() {
        if (player.isPlaying) {
            player.pause()
            syncJob?.cancel()
            _state.value = _state.value.copy(isPlaying = false)
            syncSynthNow()
        } else {
            player.play()
            _state.value = _state.value.copy(isPlaying = true)
            startSyncLoop()
        }
    }

    fun seekToAudioMs(audioMs: Long) {
        player.seekTo(audioMs.coerceAtLeast(0L))
        syncSynthNow()
    }

    fun release() {
        syncJob?.cancel()
        player.release()
    }

    private fun applyMix(balance: Float) {
        player.volume = (1f - balance).coerceIn(0f, 1f)
        onSynthVolumeChanged(balance.coerceIn(0f, 1f))
    }

    private fun startSyncLoop() {
        syncJob?.cancel()
        syncJob = scope.launch(Dispatchers.Main) {
            while (isActive && player.isPlaying) {
                val posMs = player.currentPosition
                val loopA = _state.value.loopStartMs
                val loopB = _state.value.loopEndMs
                if (loopA != null && loopB != null && posMs >= loopB) {
                    player.seekTo(loopA)
                }
                val tabTime = (player.currentPosition / 1000.0) - currentConfig.gridOffsetSec
                _state.value = _state.value.copy(currentTabTimeSec = tabTime.coerceAtLeast(0.0))
                onSynthSeekAndSync(tabTime.coerceAtLeast(0.0), true, _state.value.speed)
                delay(20L)
            }
        }
    }

    private fun syncSynthNow() {
        val tabTime = ((player.currentPosition / 1000.0) - currentConfig.gridOffsetSec).coerceAtLeast(0.0)
        _state.value = _state.value.copy(currentTabTimeSec = tabTime)
        onSynthSeekAndSync(tabTime, player.isPlaying, _state.value.speed)
    }
}
