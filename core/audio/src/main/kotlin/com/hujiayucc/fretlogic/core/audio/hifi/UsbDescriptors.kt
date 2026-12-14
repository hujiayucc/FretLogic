package com.hujiayucc.fretlogic.core.audio.hifi

import com.hujiayucc.fretlogic.core.audio.model.AudioBitDepth
import com.hujiayucc.fretlogic.core.audio.model.AudioQualityMode

internal enum class Wire { PCM, DSD_LE, DSD_BE, DOP }

internal data class UsbProfile(
    val control: Int, val clock: Int, val writable: Boolean,
    val id: Int, val alt: Int, val endpoint: Int, val feedback: Int,
    val packet: Int, val intervalHz: Int, val rate: Int,
    val bits: Int, val slot: Int, val wire: Wire, val feature: Int
) {
    val description get() = when (wire) {
        Wire.PCM -> "$rate Hz / $bits bit"
        Wire.DOP -> "DoP ${rate * 16 / 44100} ($rate Hz)"
        else -> "DSD${rate * 32 / 44100} Native"
    }
}

internal fun ByteArray.u(at: Int) = this[at].toInt() and 255
internal fun ByteArray.le(at: Int, n: Int): Int {
    var value = 0
    for (i in 0 until n) value = value or (u(at + i) shl (8 * i))
    return value
}

internal fun interface ClassRead {
    fun read(request: Int, value: Int, index: Int, size: Int): ByteArray?
}

/** Only standard stereo Type I and known DSD alternates. Reject ambiguous clocks and implicit feedback. */
internal object UsbDescriptors {
    private val rates = AudioQualityMode.entries.mapNotNull { it.config?.sampleRateHz }
    private val nativeRates = listOf(88200, 176400, 352800, 705600)

    fun nativeWire(vendor: Int, product: Int, revision: Int): Wire? = when {
        vendor == 0x2772 && product == 0x0230 -> Wire.DSD_BE
        vendor == 0x16d0 && product == 0x0a23 -> Wire.DSD_BE
        vendor == 0x16d0 && product == 0x071a -> when (revision) {
            0x0199 -> Wire.DSD_LE
            0x019b, 0x0203 -> Wire.DSD_BE
            else -> null
        }
        else -> null
    }

    private fun clockRates(io: ClassRead, index: Int): List<Int> {
        val count = io.read(2, 256, index, 2)?.le(0, 2) ?: 0
        val ranges = if (count in 1..128) io.read(2, 256, index, 2 + count * 12) else null
        if (ranges == null) return listOfNotNull(io.read(1, 256, index, 4)?.le(0, 4))
        return (rates + nativeRates).distinct().filter { rate ->
            (0 until count).any {
                val start = 2 + it * 12
                val low = ranges.le(start, 4)
                val high = ranges.le(start + 4, 4)
                val step = ranges.le(start + 8, 4)
                low > 0 && rate in low..high && (step == 0 || (step > 0 && (rate - low) % step == 0))
            }
        }
    }

    fun parse(raw: ByteArray, highSpeed: Boolean, io: ClassRead): List<UsbProfile> =
        parse(raw, highSpeed, null, io)

    fun parse(raw: ByteArray, highSpeed: Boolean, controlId: Int?, io: ClassRead): List<UsbProfile> {
        require(raw.size >= 18 && raw.u(1) == 1)
        val vendor = raw.le(8, 2)
        val product = raw.le(10, 2)
        val native = nativeWire(vendor, product, raw.le(12, 2))
        val groups = mutableListOf<MutableList<ByteArray>>()
        var offset = 0
        var config = false
        while (offset < raw.size) {
            val size = raw.u(offset)
            require(size >= 2 && size <= raw.size - offset)
            val d = raw.copyOfRange(offset, offset + size)
            if (d.u(1) == 2) {
                if (config) break
                config = true
            }
            if (d.u(1) == 4) groups.add(mutableListOf())
            groups.lastOrNull()?.add(d)
            offset += size
        }
        val clocks = mutableMapOf<Int, List<Int>>()
        val result = mutableListOf<UsbProfile>()
        var control = -1
        var units = emptyList<ByteArray>()
        for (group in groups) {
            val intf = group.first()
            if (intf.u(5) != 1) continue
            if (intf.u(6) == 1) {
                control = intf.u(2)
                units = group.filter { it.u(1) == 0x24 && it.size >= 4 }
                continue
            }
            if (controlId != null && control != controlId) continue
            if (control < 0 || intf.u(6) != 2 || intf.u(3) == 0 || intf.u(7) !in listOf(0, 32)) continue
            val uac2 = intf.u(7) == 32
            val general = group.find { it.u(1) == 0x24 && it.u(2) == 1 } ?: continue
            val format = group.find { it.u(1) == 0x24 && it.u(2) == 2 && it.u(3) == 1 } ?: continue
            val ep = group.singleOrNull { it.u(1) == 5 && it.u(2) in 1..15 && it.u(3) and 0x33 == 1 } ?: continue
            val feedback = group.find { it.u(1) == 5 && it.u(2) >= 128 && it.u(3) and 0x33 == 0x11 }?.u(2) ?: 0
            if (ep.u(3) and 12 == 4 && feedback == 0) continue
            if (ep.u(6) !in 1..4) continue
            val hz = (if (highSpeed) 8000 else 1000) shr (ep.u(6) - 1)
            val w = ep.le(4, 2)
            val packet = (w and 2047) * (1 + ((w shr 11) and 3))
            val channels = if (uac2) general.u(10) else format.u(4)
            val slot = format.u(if (uac2) 4 else 5)
            val bits = format.u(if (uac2) 5 else 6)
            if (channels != 2 || slot !in 2..4) continue
            val special = intf.u(3) == 2 && (native != null || vendor == 0x16d0 && product == 0x071a)
            val wire = if (special) {
                if (!uac2 || slot != 4 || native == null) continue
                native
            } else {
                if (if (uac2) general.le(6, 4) and 1 == 0 else general.le(5, 2) != 1) continue
                if (bits !in listOf(16, 24, 32) || bits > slot * 8) continue
                Wire.PCM
            }
            val terminal = general.u(3)
            val feature = units.singleOrNull {
                it.u(2) == 6 && it.size >= 10 && it.u(4) == terminal &&
                    (if (uac2) it.u(5) and 12 == 12 else it.u(6) and 2 != 0)
            }?.u(3) ?: 0
            var clock = 0
            val writable: Boolean
            val supported = if (uac2) {
                val input = units.find { it.u(2) == 2 && it.u(3) == terminal } ?: continue
                clock = input.u(7)
                val selector = units.find { it.u(2) == 11 && it.u(3) == clock }
                if (selector != null) {
                    val pin = io.read(1, 256, (clock shl 8) or control, 1)?.u(0) ?: continue
                    if (pin !in 1..selector.u(4)) continue
                    clock = selector.u(4 + pin)
                }
                val source = units.find { it.u(2) == 10 && it.u(3) == clock } ?: continue
                writable = source.u(5) and 3 == 3
                val index = (clock shl 8) or control
                clocks.getOrPut(index) { clockRates(io, index) }
            } else {
                writable = group.any { it.u(1) == 0x25 && it.u(3) and 1 != 0 }
                val count = format.u(7)
                if (count == 0) rates.filter { it in format.le(8, 3)..format.le(11, 3) }
                else List(count) { format.le(8 + it * 3, 3) }
            }
            val allowed = if (wire == Wire.PCM) rates else nativeRates
            for (rate in supported.distinct()) {
                if (rate !in allowed || ((rate + hz - 1) / hz) * slot * 2 > packet) continue
                if (clock == 0 && !writable && supported.size > 1) continue
                val profile = UsbProfile(control, clock, writable, intf.u(2), intf.u(3), ep.u(2),
                    feedback, packet, hz, rate, bits, slot, wire, feature)
                result += profile
                if (native != null && wire == Wire.PCM && bits >= 24 && rate in listOf(176400, 352800))
                    result += profile.copy(wire = Wire.DOP)
            }
        }
        return result.distinct()
    }
}

internal fun List<UsbProfile>.choosePcm(rate: Int?, depth: AudioBitDepth): UsbProfile? {
    if (depth == AudioBitDepth.FLOAT32) return null
    return filter { it.wire == Wire.PCM && (rate == null || it.rate == rate) &&
        (depth == AudioBitDepth.AUTO || depth.bytes * 8 == it.bits) }
        .minWithOrNull(compareBy({ kotlin.math.abs(it.rate - 48000) }, { kotlin.math.abs(it.bits - 24) }, { -it.bits }))
}
