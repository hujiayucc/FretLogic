package com.hujiayucc.fretlogic.core.audio.hifi

import com.hujiayucc.fretlogic.core.audio.model.MAX_PCM_RATE
import com.hujiayucc.fretlogic.core.audio.model.AudioBitDepth
import java.io.DataInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal data class SourceFormat(val rate: Int, val pcm: AudioBitDepth?) {
    val description get() = if (pcm == null) "DSD${rate / 44100}" else "$rate Hz / ${pcm.bytes * 8} bit"
    init {
        if (pcm == null) require(rate in listOf(2822400, 5644800, 11289600, 22579200))
        else require(rate in 8000..MAX_PCM_RATE)
    }
}

private fun integer(bits: Int) = when (bits) {
    16 -> AudioBitDepth.PCM16
    24 -> AudioBitDepth.PCM24
    32 -> AudioBitDepth.PCM32
    else -> error("Unsupported PCM precision")
}

/** The sink gets stereo, little-endian integer PCM or interleaved MSB-first DSD octets. */
internal class LosslessReader(input: InputStream, private val sink: (SourceFormat, ByteArray, Int) -> Unit) {
    private val stream = DataInputStream(input.buffered(65536))
    private fun block(n: Int) = ByteArray(n).also { stream.readFully(it) }
    private fun id() = block(4).decodeToString()
    private fun littleLong() = java.lang.Long.reverseBytes(stream.readLong()).also { require(it >= 0) }
    private fun littleInt() = Integer.reverseBytes(stream.readInt()).toLong() and 0xffffffffL
    private fun skip(size: Long) {
        require(size >= 0)
        var left = size
        while (left > 0) {
            if (Thread.interrupted()) throw InterruptedException()
            val n = stream.skip(left)
            if (n == 0L) stream.readUnsignedByte()
            left -= n.coerceAtLeast(1)
        }
    }

    fun play() {
        stream.mark(4)
        when (val type = id()) {
            "RIFF", "RF64" -> wav(type == "RF64")
            "DSD " -> dsf()
            "FRM8" -> dff()
            "fLaC" -> {
                stream.reset()
                require(NativeAudio.decode(FlacReader(stream) { rate, bits, bytes, size ->
                    sink(SourceFormat(rate, integer(bits)), bytes, size)
                }))
            }
            else -> error("Unknown file")
        }
    }

    private fun copy(format: SourceFormat, size: Long) {
        val frame = 2 * (format.pcm?.bytes ?: 1)
        require(size > 0 && size % frame == 0L)
        val bytes = ByteArray(frame * 4096)
        var left = size
        while (left > 0) {
            val count = minOf(bytes.size.toLong(), left).toInt()
            stream.readFully(bytes, 0, count)
            sink(format, bytes, count)
            left -= count
        }
    }

    private fun wav(rf64: Boolean) {
        littleInt()
        require(id() == "WAVE")
        var format: SourceFormat? = null
        var dataSize = 0L
        while (true) {
            val tag = id()
            val size = littleInt()
            when (tag) {
                "ds64" -> {
                    require(rf64 && size >= 28)
                    littleLong()
                    dataSize = littleLong()
                    skip(size - 16)
                }
                "fmt " -> {
                    require(size in 16..4096)
                    val fmt = block(size.toInt())
                    val code = fmt.le(0, 2)
                    require(fmt.le(2, 2) == 2)
                    val depth = integer(fmt.le(14, 2))
                    require(fmt.le(12, 2) == 2 * depth.bytes)
                    if (code == 65534) {
                        require(fmt.size >= 40 && fmt.le(18, 2) == depth.bytes * 8 &&
                            fmt.copyOfRange(24, 40).contentEquals(byteArrayOf(
                                1,0,0,0,0,0,16,0,-128,0,0,-86,0,56,-101,113)))
                    } else require(code == 1)
                    format = SourceFormat(fmt.le(4, 4), depth)
                }
                "data" -> return copy(requireNotNull(format), if (rf64 && size == 0xffffffffL) dataSize else size)
                else -> skip(size)
            }
            skip(size and 1)
        }
    }

    private fun dsf() {
        require(littleLong() == 28L)
        skip(16)
        require(id() == "fmt " && littleLong() == 52L)
        val fmt = ByteBuffer.wrap(block(40)).order(ByteOrder.LITTLE_ENDIAN)
        require(fmt.int == 1 && fmt.int == 0 && fmt.int == 2 && fmt.int == 2)
        val format = SourceFormat(fmt.int, null)
        val order = fmt.int
        require(order == 1 || order == 8)
        val samples = fmt.long
        val stride = fmt.int
        require(stride == 4096 && samples > 0 && samples % 8 == 0L && id() == "data")
        var left = samples / 8
        require(littleLong() == 12L + (left + stride - 1) / stride * stride * 2)
        val planar = ByteArray(stride * 2)
        val output = ByteArray(stride * 2)
        while (left > 0) {
            stream.readFully(planar)
            val n = minOf(left, stride.toLong()).toInt()
            for (i in 0 until n) for (c in 0..1) {
                val b = planar[c * stride + i]
                output[2 * i + c] = if (order == 8) b else (Integer.reverse(b.toInt()) ushr 24).toByte()
            }
            sink(format, output, 2 * n)
            left -= n
        }
    }

    private fun dff() {
        var remaining = stream.readLong() - 4
        require(id() == "DSD ")
        var rate = 0
        var stereo = false
        var uncompressed = false
        while (remaining >= 12) {
            val name = id()
            val size = stream.readLong()
            require(size in 0..remaining - 12)
            when (name) {
                "PROP" -> {
                    require(size in 4..1048576 && id() == "SND ")
                    var left = size - 4
                    while (left >= 12) {
                        val tag = id()
                        val n = stream.readLong()
                        require(n in 0..left - 12)
                        when (tag) {
                            "FS  " -> { require(n == 4L); rate = stream.readInt() }
                            "CHNL" -> {
                                require(n == 10L)
                                stereo = stream.readUnsignedShort() == 2 &&
                                    id() in listOf("SLFT", "MLFT") && id() in listOf("SRGT", "MRGT")
                                require(stereo)
                            }
                            "CMPR" -> { require(n >= 4); uncompressed = id() == "DSD "; skip(n - 4) }
                            else -> skip(n)
                        }
                        skip(n and 1)
                        left -= 12 + n + (n and 1)
                    }
                    require(left == 0L)
                }
                "DSD " -> {
                    require(stereo && uncompressed)
                    return copy(SourceFormat(rate, null), size)
                }
                "DST " -> error("Compressed DFF")
                else -> skip(size)
            }
            skip(size and 1)
            remaining -= 12 + size + (size and 1)
        }
        error("Missing DSD")
    }
}

/** Preserve every source bit. One DoP marker per stereo frame, including across reads. */
internal class DsdPacker(private val wire: Wire, private val slot: Int) {
    private var marker = 0x05
    private val width = if (wire == Wire.DOP) 2 else 4
    private val pending = ByteArray(width * 2)
    private var used = 0
    private val output = ByteArray(16384)
    fun pack(data: ByteArray, count: Int, send: (ByteArray, Int) -> Unit) {
        var n = 0
        for (i in 0 until count) {
            pending[used++] = data[i]
            if (used != pending.size) continue
            for (c in 0..1) {
                if (wire == Wire.DOP && slot == 4) output[n++] = 0
                for (j in 0 until width) {
                    val at = if (wire == Wire.DSD_BE) j else width - j - 1
                    output[n++] = pending[at * 2 + c]
                }
                if (wire == Wire.DOP) output[n++] = marker.toByte()
            }
            marker = marker xor 255
            used = 0
            if (n + slot * 2 > output.size) {
                send(output, n)
                n = 0
            }
        }
        if (n > 0) send(output, n)
    }

    fun finish(send: (ByteArray, Int) -> Unit) {
        // Only complete the final USB word, using the DSD idle pattern.
        if (used > 0) pack(ByteArray(pending.size - used) { 0x69 }, pending.size - used, send)
    }
}
