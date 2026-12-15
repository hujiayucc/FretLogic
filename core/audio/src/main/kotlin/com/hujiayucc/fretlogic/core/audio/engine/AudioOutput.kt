package com.hujiayucc.fretlogic.core.audio.engine

import com.hujiayucc.fretlogic.core.audio.playback.PcmEncoder
import java.io.Closeable

internal abstract class AudioOutput(
    val sampleRate: Int, val bufferSizeInFrames: Int,
    private val encoder: PcmEncoder, private val sampleBytes: Int
) : Closeable {
    abstract val playbackHeadPosition: Int
    abstract val underrunCount: Int
    abstract fun play()
    abstract fun pause()
    // pause() tears down routes and may flush buffers. A temporary hold must preserve both.
    open fun holdPlayback() {}
    open fun continuePlayback() {}
    abstract fun writeBytes(bytes: ByteArray, count: Int)
    open fun setVolume(volume: Float) {}
    open fun drain() {}

    fun write(mix: DoubleArray, offset: Int, count: Int): Int {
        writeBytes(encoder.encode(mix, offset, count), count * sampleBytes)
        return count
    }
}
