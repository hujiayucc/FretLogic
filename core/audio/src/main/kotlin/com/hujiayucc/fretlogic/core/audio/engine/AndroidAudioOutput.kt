package com.hujiayucc.fretlogic.core.audio.engine

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.VolumeShaper
import android.os.SystemClock
import android.os.Build
import com.hujiayucc.fretlogic.core.audio.model.AudioBitDepth
import com.hujiayucc.fretlogic.core.audio.model.SystemAudioRoute
import com.hujiayucc.fretlogic.core.audio.playback.PcmEncoder
import java.io.IOException
import java.nio.ByteBuffer

internal class AndroidAudioFocus(context: Context, private val stop: () -> Unit) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var audioFocusRequest: AudioFocusRequest? = null

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                stop()
            }
        }
    }

    fun request(): Boolean {
        if (audioFocusRequest == null) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            audioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener(focusChangeListener)
                .build()
        }
        return audioFocusRequest?.let { audioManager.requestAudioFocus(it) } == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    fun abandon() {
        audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
    }
}

private const val FRAMES_PER_BUFFER = 1024

internal fun framesPerBlock(rate: Int) = FRAMES_PER_BUFFER * ((rate + 47999) / 48000)

@JvmOverloads
internal fun systemOutput(
    rate: Int, stereo: Boolean, depth: AudioBitDepth,
    onRoutes: (List<SystemAudioRoute>?) -> Unit = {}
): AudioOutput? {
    val encoding = when (depth) {
        AudioBitDepth.PCM16 -> AudioFormat.ENCODING_PCM_16BIT
        AudioBitDepth.FLOAT32 -> AudioFormat.ENCODING_PCM_FLOAT
        AudioBitDepth.PCM24 -> if (Build.VERSION.SDK_INT >= 31) AudioFormat.ENCODING_PCM_24BIT_PACKED else return null
        AudioBitDepth.PCM32 -> if (Build.VERSION.SDK_INT >= 31) AudioFormat.ENCODING_PCM_32BIT else return null
        AudioBitDepth.AUTO -> error("Resolve depth first")
    }
    val channels = if (stereo) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
    val min = AudioTrack.getMinBufferSize(rate, channels, encoding)
    if (min <= 0) return null
    val samples = framesPerBlock(rate) * if (stereo) 2 else 1
    val track = try {
        AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(encoding).setSampleRate(rate)
                .setChannelMask(channels).build())
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(maxOf(min, samples * depth.bytes * if (stereo) 16 else 2))
            .setPerformanceMode(if (stereo) AudioTrack.PERFORMANCE_MODE_NONE else AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()
    } catch (_: RuntimeException) { return null }
    if (track.state != AudioTrack.STATE_INITIALIZED || track.sampleRate != rate || track.audioFormat != encoding) {
        track.release()
        return null
    }
    return object : AudioOutput(rate, track.bufferSizeInFrames, PcmEncoder(depth, samples), depth.bytes) {
        private val data = ByteBuffer.allocateDirect(samples * depth.bytes)
        private val routes = TrackRoutes(track, onRoutes)
        private var queued = 0L
        override val playbackHeadPosition get() = track.playbackHeadPosition
        override val underrunCount get() = track.underrunCount
        override fun play() {
            track.play()
            routes.start()
        }
        override fun holdPlayback() = track.pause()
        override fun continuePlayback() = track.play()
        override fun setVolume(volume: Float) { track.setVolume(volume) }
        override fun pause() {
            routes.stop()
            track.fadeAndPause()
        }
        override fun drain() {
            // Some HALs wait for a full start threshold even after play(). Prime very
            // short files with silence after the last source frame, then drain the tail.
            val channels = if (stereo) 2 else 1
            val silence = ByteArray(data.capacity())
            var left = (bufferSizeInFrames - queued).coerceAtLeast(0) + framesPerBlock(rate) * 2
            while (left > 0) {
                val frames = minOf(left, framesPerBlock(rate).toLong()).toInt()
                writeBytes(silence, frames * channels * depth.bytes)
                left -= frames
            }
        }
        override fun close() {
            try { pause() } finally { track.release() }
        }
        override fun writeBytes(bytes: ByteArray, count: Int) {
            data.clear()
            data.put(bytes, 0, count)
            data.flip()
            while (data.hasRemaining()) {
                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                if (track.write(data, data.remaining(), AudioTrack.WRITE_BLOCKING) <= 0) throw IOException()
            }
            queued += count / depth.bytes / (if (stereo) 2 else 1)
        }
    }
}

private val stopRamp by lazy {
    VolumeShaper.Configuration.Builder().setDuration(5)
        .setCurve(floatArrayOf(0f, 1f), floatArrayOf(1f, 0f)).build()
}

/** Fade already queued PCM before flushing it on an explicit stop, seek or device change. */
internal fun AudioTrack.fadeAndPause() {
    if (playState == AudioTrack.PLAYSTATE_PLAYING) {
        try {
            createVolumeShaper(stopRamp).use { shaper ->
                shaper.apply(VolumeShaper.Operation.PLAY)
                SystemClock.sleep(6)
                pause()
            }
        } catch (_: RuntimeException) {
            // Devices without a working volume shaper still need to release their output.
            pause()
        }
    }
    flush()
}
