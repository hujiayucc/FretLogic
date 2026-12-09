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
        require(length >= 0 && length <= monoChunk.size) {
            "Invalid chunk length $length for buffer size ${monoChunk.size}"
        }
        if (length == 0) return FloatArray(0)
        return nativeProcess(handle, monoChunk, length, inSampleRate, outSampleRate)
    }

    fun flush(): FloatArray {
        if (handle == 0L) return FloatArray(0)
        val latency = nativeGetInputLatency(handle)
        if (latency <= 0) return FloatArray(0)
        return nativeProcess(handle, FloatArray(latency), latency, inSampleRate, outSampleRate)
    }

    override fun close() {
        if (handle != 0L) {
            nativeDestroy(handle)
            handle = 0L
        }
    }

    private external fun nativeCreate(inRate: Int, outRate: Int, quality: Int): Long
    private external fun nativeGetInputLatency(handle: Long): Int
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
            val overridePath = System.getProperty("fretlogic.resampler.libPath")
            if (!overridePath.isNullOrBlank()) {
                System.load(overridePath)
            } else {
                System.loadLibrary("fretlogic_resampler")
            }
        }
    }
}
