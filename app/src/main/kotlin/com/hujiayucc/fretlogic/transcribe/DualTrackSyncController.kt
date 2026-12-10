package com.hujiayucc.fretlogic.transcribe

import android.content.Context
import android.os.SystemClock
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.transcribe.api.RawTranscription
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionConfig
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionPipeline
import com.hujiayucc.fretlogic.core.transcribe.rhythm.WaveformEnvelopeExtractor
import kotlinx.coroutines.CancellationException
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
    val requestedConfig: TranscriptionConfig = config,
    val estimatedBpm: Float = 100f,
    val introWaveformPeaks: List<Float> = emptyList(),
    val introWaveformBinSec: Double = 0.01
)

internal class RecomputeRequestGeneration {
    private var value = 0L

    fun begin(): Long = ++value

    fun isCurrent(request: Long): Boolean = request == value

    fun invalidate() {
        value++
    }
}

class DualTrackSyncController(
    context: Context,
    private val scope: CoroutineScope,
    private val pipeline: TranscriptionPipeline,
    private val onSynthVolumeChanged: (Float) -> Unit,
    private val onSynthSeekAndSync: (tabTimeSec: Double, isPlaying: Boolean, speed: Float) -> Unit,
    private val getSynthTimeSec: (() -> Double?)? = null,
    private val onScoreRecomputed: ((TablatureScore, TranscriptionConfig) -> Unit)? = null,
    private val onError: () -> Unit = {}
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
    private var recomputeJob: Job? = null
    private val recomputeGeneration = RecomputeRequestGeneration()
    private var released = false
    private var syncJob: Job? = null
    private var lastSynthSyncElapsedMs: Long = 0L
    private var synchronizedAudioPositionMs = 0.0
    private var synchronizedAudioPositionAtMs = 0L
    private var synchronizedAudioClockValid = false
    private var synthExpectedActive: Boolean = false
    private var estimatedStartupLeadSec: Double = 0.085

    private val playerListener = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            if (cachedRaw != null) {
                stopPlayback()
                onError()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying && player.playWhenReady && _state.value.isPlaying) {
                resetSynchronizedAudioClock(player.currentPosition.coerceAtLeast(0L))
                forceSynthSync()
            } else if (synthExpectedActive) {
                resetSynchronizedAudioClock(player.currentPosition.coerceAtLeast(0L))
                stopSynth()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L }
                    ?: ((cachedRaw?.durationSec ?: 0.0) * 1000.0).toLong()
                _state.value = _state.value.copy(durationMs = dur)
            } else if (playbackState == Player.STATE_ENDED) {
                val loopA = _state.value.loopStartMs
                val loopB = _state.value.loopEndMs
                if (player.playWhenReady && loopA != null && loopB != null) {
                    player.seekTo(loopA)
                    player.play()
                    forceSynthSync()
                } else {
                    stopPlayback()
                    player.seekTo(0L)
                    _state.value = _state.value.copy(currentAudioMs = 0L, currentTabTimeSec = 0.0)
                    onSynthSeekAndSync(0.0, false, _state.value.speed)
                }
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            resetSynchronizedAudioClock(newPosition.positionMs.coerceAtLeast(0L))
        }
    }

    init {
        player.addListener(playerListener)
    }

    fun attachDraft(raw: RawTranscription, config: TranscriptionConfig, initialScore: TablatureScore) {
        detachDraft()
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
        resetSynchronizedAudioClock(0L)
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
            requestedConfig = config,
            estimatedBpm = raw.estimatedBpm,
            introWaveformPeaks = introPeaks,
            introWaveformBinSec = introBinSec,
            durationMs = (raw.durationSec * 1000.0).toLong(),
            currentAudioMs = 0L,
            currentTabTimeSec = 0.0,
            loopStartMs = null,
            loopEndMs = null
        )
        player.prepare()
    }

    fun recompute(change: (TranscriptionConfig) -> TranscriptionConfig) {
        val raw = cachedRaw ?: return
        val newConfig = change(_state.value.requestedConfig)
        if (newConfig == _state.value.requestedConfig) return
        val version = recomputeGeneration.begin()
        recomputeJob?.cancel()
        _state.value = _state.value.copy(requestedConfig = newConfig)
        recomputeJob = scope.launch {
            try {
                delay(16)
                val recomputed = withContext(Dispatchers.Default) {
                    pipeline.recomputeFromRaw(raw, newConfig).score
                }
                if (!recomputeGeneration.isCurrent(version) || cachedRaw !== raw) return@launch
                val previous = _state.value.score
                val updated = if (previous != null && previous.numberedNotationMarks.isNotEmpty()) {
                    recomputed.withNumberedNotationMarksFrom(previous)
                } else recomputed
                currentConfig = newConfig
                val tabTime = (currentAudioPositionMs() / 1000.0 - newConfig.gridOffsetSec).coerceAtLeast(0.0)
                _state.value = _state.value.copy(score = updated, config = newConfig, currentTabTimeSec = tabTime)
                onScoreRecomputed?.invoke(updated, newConfig)
                if (player.isPlaying) forceSynthSync()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (recomputeGeneration.isCurrent(version) && cachedRaw === raw) {
                    _state.value = _state.value.copy(requestedConfig = currentConfig)
                    onError()
                }
            }
        }
    }

    fun updateEditedScore(score: TablatureScore) {
        if (cachedRaw == null) return
        invalidateRecompute()
        stopPlayback()
        currentConfig = currentConfig.copy(manualBpm = score.bpm.toFloat())
        _state.value = _state.value.copy(score = score, config = currentConfig, requestedConfig = currentConfig)
    }

    fun detachDraft() {
        invalidateRecompute()
        stopPlayback()
        cachedRaw = null
        player.clearMediaItems()
        currentConfig = TranscriptionConfig()
        _state.value = SyncReviewUiState(speed = _state.value.speed, mixBalance = _state.value.mixBalance)
    }

    private fun invalidateRecompute() {
        recomputeGeneration.invalidate()
        recomputeJob?.cancel()
        _state.value = _state.value.copy(requestedConfig = currentConfig)
    }

    fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 1.5f)
        val currentPosition = synchronizedAudioPositionMs()
        player.playbackParameters = PlaybackParameters(clamped, 1.0f)
        resetSynchronizedAudioClock(currentPosition)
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

    fun currentAudioPositionMs(): Long = synchronizedAudioPositionMs()

    @Synchronized
    private fun synchronizedAudioPositionMs(): Long {
        val rawPositionMs = player.currentPosition.coerceAtLeast(0L)
        val nowElapsedMs = SystemClock.elapsedRealtime()
        if (!player.isPlaying || player.playbackState != Player.STATE_READY) {
            resetSynchronizedAudioClock(rawPositionMs, nowElapsedMs)
            return rawPositionMs
        }

        if (!synchronizedAudioClockValid) {
            resetSynchronizedAudioClock(rawPositionMs, nowElapsedMs, valid = true)
            return rawPositionMs
        }

        val elapsedMs = (nowElapsedMs - synchronizedAudioPositionAtMs).coerceAtLeast(0L)
        val expectedPositionMs = synchronizedAudioPositionMs + elapsedMs * player.playbackParameters.speed
        // ExoPlayer exposes its current position from the application looper. It can return a
        // stale snapshot for multiple polls even while playback remains READY and isPlaying.
        // Keep the active media clock monotonic from elapsed realtime and let Player seek/state
        // callbacks establish a new anchor instead of absorbing a stale positive jump.
        val estimatedPositionMs = maxOf(synchronizedAudioPositionMs, expectedPositionMs)
        resetSynchronizedAudioClock(estimatedPositionMs.toLong(), nowElapsedMs, true)
        return estimatedPositionMs.toLong()
    }

    @Synchronized
    private fun resetSynchronizedAudioClock(
        positionMs: Long,
        nowElapsedMs: Long = SystemClock.elapsedRealtime(),
        valid: Boolean = false
    ) {
        synchronizedAudioPositionMs = positionMs.toDouble()
        synchronizedAudioPositionAtMs = nowElapsedMs
        synchronizedAudioClockValid = valid
    }

    fun togglePlayPause() {
        if (cachedRaw == null) return
        if (player.playWhenReady) {
            stopPlayback()
        } else {
            val loopA = _state.value.loopStartMs
            val loopB = _state.value.loopEndMs
            if (loopA != null && loopB != null && (player.currentPosition < loopA || player.currentPosition >= loopB)) {
                player.seekTo(loopA)
                resetSynchronizedAudioClock(loopA)
            } else {
                resetSynchronizedAudioClock(player.currentPosition.coerceAtLeast(0L))
            }
            _state.value = _state.value.copy(isPlaying = true)
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            player.play()
            startSyncLoop()
        }
    }

    fun seekToAudioMs(audioMs: Long) {
        val clamped = audioMs.coerceAtLeast(0L)
        player.seekTo(clamped)
        resetSynchronizedAudioClock(clamped, valid = player.isPlaying)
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
        val audioMs = currentAudioPositionMs()
        val tabTime = (audioMs / 1000.0 - currentConfig.gridOffsetSec).coerceAtLeast(0.0)
        _state.value = _state.value.copy(isPlaying = false, currentAudioMs = audioMs, currentTabTimeSec = tabTime)
        player.pause()
        if (synthExpectedActive) stopSynth()
    }

    private fun stopSynth() {
        synthExpectedActive = false
        onSynthSeekAndSync(_state.value.currentTabTimeSec, false, _state.value.speed)
    }

    fun release() {
        if (released) return
        released = true
        detachDraft()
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
                val posMs = synchronizedAudioPositionMs()
                val nowElapsed = SystemClock.elapsedRealtime()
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
        val rawTabTime = (synchronizedAudioPositionMs() / 1000.0) - currentConfig.gridOffsetSec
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
