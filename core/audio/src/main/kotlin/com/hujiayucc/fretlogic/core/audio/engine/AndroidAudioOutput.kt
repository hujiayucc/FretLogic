package com.hujiayucc.fretlogic.core.audio.engine

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import com.hujiayucc.fretlogic.core.audio.playback.ScorePcmRenderer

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

internal fun framesPerBlock(rate: Int) = if (rate >= 96000) 2 * FRAMES_PER_BUFFER else FRAMES_PER_BUFFER

internal fun openOutput(requestedRate: Int, stereo: Boolean = false): AudioTrack? =
    createAudioTrack(requestedRate, stereo) ?: if (requestedRate == 96000) {
        createAudioTrack(ScorePcmRenderer.SAMPLE_RATE, stereo)
    } else null

internal fun createAudioTrack(sampleRate: Int, stereo: Boolean = false): AudioTrack? {
    val channels = if (stereo) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
    val minBufBytes = AudioTrack.getMinBufferSize(
        sampleRate,
        channels,
        AudioFormat.ENCODING_PCM_16BIT
    )
    if (minBufBytes <= 0) return null

    val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    val format = AudioFormat.Builder()
        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
        .setSampleRate(sampleRate)
        .setChannelMask(channels)
        .build()

    val bufferBytes = if (stereo) 16 * framesPerBlock(sampleRate) * 4 else framesPerBlock(sampleRate) * 4
    val builder = AudioTrack.Builder()
        .setAudioAttributes(attrs)
        .setAudioFormat(format)
        .setTransferMode(AudioTrack.MODE_STREAM)
        .setBufferSizeInBytes(maxOf(minBufBytes, bufferBytes))
        .setPerformanceMode(if (stereo) AudioTrack.PERFORMANCE_MODE_NONE else AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)

    return try {
        builder.build()
    } catch (_: UnsupportedOperationException) {
        null
    }
}

internal fun releaseAudioTrack(t: AudioTrack?) {
    if (t != null) {
        try {
            if (t.state == AudioTrack.STATE_INITIALIZED) {
                t.pause()
                t.flush()
            }
            t.release()
        } catch (_: IllegalStateException) {
        }
    }
}
