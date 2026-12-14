package com.hujiayucc.fretlogic.core.audio.hifi

import java.io.InputStream

internal object NativeAudio {
    init { System.loadLibrary("fretlogic_hifi") }

    external fun speed(fd: Int): Int
    external fun open(fd: Int, out: Int, feedback: Int, packet: Int, intervalHz: Int,
        rate: Int, frameBytes: Int, capacity: Int, highSpeed: Boolean): Long
    external fun write(handle: Long, bytes: ByteArray, size: Int): Boolean
    external fun start(handle: Long): Boolean
    external fun played(handle: Long): Long
    external fun finish(handle: Long): Boolean
    external fun close(handle: Long)
    external fun decode(reader: FlacReader): Boolean
}

/** JNI callbacks run synchronously on the playback thread. No filesystem path is required. */
internal class FlacReader(
    private val input: InputStream, private val accept: (Int, Int, ByteArray, Int) -> Unit
) {
    fun read(buffer: ByteArray, count: Int): Int {
        if (Thread.interrupted()) throw InterruptedException()
        return input.read(buffer, 0, count)
    }

    fun samples(rate: Int, bits: Int, buffer: ByteArray, count: Int) = accept(rate, bits, buffer, count)
}
