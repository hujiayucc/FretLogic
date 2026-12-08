package com.hujiayucc.fretlogic.transcribe

import android.content.Context
import android.os.SystemClock
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.transcribe.api.RawTranscription
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionConfig
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionPipeline
import com.hujiayucc.fretlogic.core.transcribe.rhythm.WaveformEnvelopeExtractor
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
import kotlin.math.abs

data class SyncReviewUiState(
    val isPlaying: Boolean = false,
    val speed: Float = 1.0f,
    val mixBalance: Float = 0.5f,
    val loopStartMs: Long? = null,
    val loopEndMs: Long? = null,
    val currentAudioMs: Long = 0L,
    val durationMs: Long = 0L,
    val currentTabTimeSec: Double = 0.0,
    val attachedCacheId: String? = null,
    val score: TablatureScore? = null,
    val config: TranscriptionConfig = TranscriptionConfig(),
    val estimatedBpm: Float = 100f,
    val introWaveformPeaks: List<Float> = emptyList(),
    val introWaveformBinSec: Double = 0.01
)

class DualTrackSyncController(
    context: Context,
    private val scope: CoroutineScope,
    private val pipeline: TranscriptionPipeline,
    private val onSynthVolumeChanged: (Float) -> Unit,
    private val onSynthSeekAndSync: (tabTimeSec: Double, isPlaying: Boolean, speed: Float) -> Unit,
    private val getSynthTimeSec: (() -> Double?)? = null,
    private val onScoreRecomputed: ((TablatureScore, TranscriptionConfig) -> Unit)? = null
) {
    private val player: ExoPlayer = ExoPlayer.Builder(context.applicationContext)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            false
        )
        .build()

    private val _state = MutableStateFlow(SyncReviewUiState())
    val state: StateFlow<SyncReviewUiState> = _state.asStateFlow()

    private var cachedRaw: RawTranscription? = null
    private var currentConfig: TranscriptionConfig = TranscriptionConfig()
    private var syncJob: Job? = null
    private var lastSynthSyncElapsedMs: Long = 0L
    private var synthExpectedActive: Boolean = false
    private var estimatedStartupLeadSec: Double = 0.085

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L }
                    ?: ((cachedRaw?.durationSec ?: 0.0) * 1000.0).toLong()
                _state.value = _state.value.copy(durationMs = dur)
            } else if (playbackState == Player.STATE_ENDED) {
                val loopA = _state.value.loopStartMs
                val loopB = _state.value.loopEndMs
                if (loopA != null && loopB != null) {
                    player.seekTo(loopA)
                    player.play()
                    forceSynthSync()
                } else {
                    syncJob?.cancel()
                    player.pause()
                    player.seekTo(0L)
                    synthExpectedActive = false
                    _state.value = _state.value.copy(isPlaying = false, currentAudioMs = 0L, currentTabTimeSec = 0.0)
                    onSynthSeekAndSync(0.0, false, _state.value.speed)
                }
            }
        }
    }

    init {
        player.addListener(playerListener)
    }

    fun attachDraft(raw: RawTranscription, config: TranscriptionConfig, initialScore: TablatureScore) {
        stopPlayback()
        cachedRaw = raw
        currentConfig = config
        val builder = MediaItem.Builder().setUri(raw.sourceUri.toUri())
        if (raw.clipStartSec > 0.0 || raw.clipEndSec != null) {
            val clipBuilder = MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs((raw.clipStartSec * 1000.0).toLong().coerceAtLeast(0L))
            raw.clipEndSec?.let { endSec ->
                clipBuilder.setEndPositionMs((endSec * 1000.0).toLong().coerceAtLeast(1L))
            }
            builder.setClippingConfiguration(clipBuilder.build())
        }
        player.setMediaItem(builder.build())
        player.playbackParameters = PlaybackParameters(_state.value.speed, 1.0f)
        player.prepare()
        applyMix(_state.value.mixBalance)
        val introPeaks = if (raw.introWaveformPeaks.isNotEmpty()) {
            raw.introWaveformPeaks
        } else {
            WaveformEnvelopeExtractor.synthesizePeaksFromNotes(raw.notes)
        }
        val introBinSec = if (raw.introWaveformPeaks.isNotEmpty() && raw.introWaveformBinSec > 0.0) {
            raw.introWaveformBinSec
        } else {
            0.01
        }
        _state.value = _state.value.copy(
            attachedCacheId = raw.cacheId,
            score = initialScore,
            config = config,
            estimatedBpm = raw.estimatedBpm,
            introWaveformPeaks = introPeaks,
            introWaveformBinSec = introBinSec,
            durationMs = (raw.durationSec * 1000.0).toLong(),
            currentAudioMs = 0L,
            currentTabTimeSec = 0.0,
            loopStartMs = null,
            loopEndMs = null
        )
    }

    fun recompute(newConfig: TranscriptionConfig) {
        val raw = cachedRaw ?: return
        currentConfig = newConfig
        scope.launch {
            val updated = withContext(Dispatchers.Default) {
                pipeline.recomputeFromRaw(raw, newConfig).score
            }
            _state.value = _state.value.copy(score = updated, config = newConfig)
            onScoreRecomputed?.invoke(updated, newConfig)
            if (player.isPlaying) {
                forceSynthSync()
            }
        }
    }

    fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 1.5f)
        player.playbackParameters = PlaybackParameters(clamped, 1.0f)
        _state.value = _state.value.copy(speed = clamped)
        if (player.isPlaying) {
            forceSynthSync()
        }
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

    fun currentAudioPositionMs(): Long = player.currentPosition.coerceAtLeast(0L)

    fun togglePlayPause() {
        if (player.isPlaying) {
            stopPlayback()
        } else {
            val loopA = _state.value.loopStartMs
            val loopB = _state.value.loopEndMs
            if (loopA != null && loopB != null && (player.currentPosition < loopA || player.currentPosition >= loopB)) {
                player.seekTo(loopA)
            }
            player.play()
            _state.value = _state.value.copy(isPlaying = true)
            if (player.isPlaying) {
                forceSynthSync()
            }
            startSyncLoop()
        }
    }

    fun seekToAudioMs(audioMs: Long) {
        val clamped = audioMs.coerceAtLeast(0L)
        player.seekTo(clamped)
        val tabTime = ((clamped / 1000.0) - currentConfig.gridOffsetSec).coerceAtLeast(0.0)
        _state.value = _state.value.copy(currentAudioMs = clamped, currentTabTimeSec = tabTime)
        if (player.isPlaying) {
            forceSynthSync()
        } else {
            onSynthSeekAndSync(tabTime, false, _state.value.speed)
        }
    }

    fun stopPlayback() {
        syncJob?.cancel()
        if (player.isPlaying) {
            player.pause()
        }
        synthExpectedActive = false
        _state.value = _state.value.copy(isPlaying = false)
        val tabTime = ((player.currentPosition / 1000.0) - currentConfig.gridOffsetSec).coerceAtLeast(0.0)
        onSynthSeekAndSync(tabTime, false, _state.value.speed)
    }

    fun release() {
        syncJob?.cancel()
        player.removeListener(playerListener)
        player.release()
    }

    private fun applyMix(balance: Float) {
        player.volume = (1f - balance).coerceIn(0f, 1f)
        onSynthVolumeChanged(balance.coerceIn(0f, 1f))
    }

    private fun startSyncLoop() {
        syncJob?.cancel()
        syncJob = scope.launch(Dispatchers.Main) {
            while (isActive && _state.value.isPlaying) {
                if (!player.isPlaying) {
                    delay(20L)
                    continue
                }
                val posMs = player.currentPosition.coerceAtLeast(0L)
                val loopA = _state.value.loopStartMs
                val loopB = _state.value.loopEndMs
                if (loopA != null && loopB != null && posMs >= loopB) {
                    player.seekTo(loopA)
                    forceSynthSync()
                    delay(20L)
                    continue
                }
                val rawTabTime = (posMs / 1000.0) - currentConfig.gridOffsetSec
                val clampedTabTime = rawTabTime.coerceAtLeast(0.0)
                _state.value = _state.value.copy(
                    currentAudioMs = posMs,
                    currentTabTimeSec = clampedTabTime
                )

                val scoreDurSec = scoreDurationSec()
                if (rawTabTime < 0.0 || (scoreDurSec > 0.0 && rawTabTime >= scoreDurSec)) {
                    if (synthExpectedActive) {
                        synthExpectedActive = false
                        onSynthSeekAndSync(clampedTabTime, false, _state.value.speed)
                    }
                } else {
                    val nowElapsed = SystemClock.elapsedRealtime()
                    val synthSec = getSynthTimeSec?.invoke()
                    val needStart = !synthExpectedActive || synthSec == null
                    val signedDrift = if (synthSec != null) rawTabTime - synthSec else 0.0
                    val driftExceeded = synthSec != null && abs(signedDrift) > 0.020
                    if ((needStart || driftExceeded) && (nowElapsed - lastSynthSyncElapsedMs) > 1200L) {
                        if (driftExceeded && synthExpectedActive) {
                            estimatedStartupLeadSec = (estimatedStartupLeadSec + signedDrift * 0.85).coerceIn(0.0, 0.35)
                        }
                        lastSynthSyncElapsedMs = nowElapsed
                        synthExpectedActive = true
                        val speed = _state.value.speed
                        val compensatedStart = (rawTabTime + estimatedStartupLeadSec * speed).coerceAtLeast(0.0)
                        onSynthSeekAndSync(compensatedStart, true, speed)
                    }
                }
                delay(20L)
            }
        }
    }

    private fun forceSynthSync() {
        val rawTabTime = (player.currentPosition.coerceAtLeast(0L) / 1000.0) - currentConfig.gridOffsetSec
        val scoreDurSec = scoreDurationSec()
        lastSynthSyncElapsedMs = SystemClock.elapsedRealtime()
        if (rawTabTime < 0.0 || (scoreDurSec > 0.0 && rawTabTime >= scoreDurSec)) {
            synthExpectedActive = false
            onSynthSeekAndSync(rawTabTime.coerceAtLeast(0.0), false, _state.value.speed)
        } else {
            synthExpectedActive = true
            val speed = _state.value.speed
            val compensatedStart = (rawTabTime + estimatedStartupLeadSec * speed).coerceAtLeast(0.0)
            onSynthSeekAndSync(compensatedStart, true, speed)
        }
    }

    private fun scoreDurationSec(): Double {
        val s = _state.value.score ?: return 0.0
        return (s.measureCount.toDouble() * s.measureTicks) * 60.0 / (s.bpm.coerceIn(40, 240) * s.ticksPerBeat)
    }
}
