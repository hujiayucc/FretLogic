package com.hujiayucc.fretlogic.core.transcribe.decode

import java.io.Closeable

class SpeexResampler(
    private val inSampleRate: Int,
    private val outSampleRate: Int = 22050,
    quality: Int = 5
) : Closeable {

    private var handle: Long = nativeCreate(inSampleRate, outSampleRate, quality.coerceIn(0, 10))

    init {
        check(handle != 0L) { "Failed to initialize SpeexResampler ($inSampleRate -> $outSampleRate)" }
    }

    fun process(monoChunk: FloatArray, length: Int = monoChunk.size): FloatArray {
        check(handle != 0L) { "SpeexResampler already closed" }
        if (length <= 0) return FloatArray(0)
        return nativeProcess(handle, monoChunk, length, inSampleRate, outSampleRate)
    }

    override fun close() {
        if (handle != 0L) {
            nativeDestroy(handle)
            handle = 0L
        }
    }

    private external fun nativeCreate(inRate: Int, outRate: Int, quality: Int): Long
    private external fun nativeProcess(
        handle: Long,
        input: FloatArray,
        inputLen: Int,
        inRate: Int,
        outRate: Int
    ): FloatArray
    private external fun nativeDestroy(handle: Long)

    companion object {
        init {
            System.loadLibrary("fretlogic_resampler")
        }
    }
}
