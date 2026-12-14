package com.hujiayucc.fretlogic.core.audio.playback

import com.hujiayucc.fretlogic.core.audio.model.AudioBitDepth
import kotlin.math.roundToLong

/** Quantize at the final boundary only. USB subslots carry valid bits left-aligned. */
internal class PcmEncoder(
    private val depth: AudioBitDepth, capacity: Int,
    private val slot: Int = depth.bytes, private val duplicateMono: Boolean = false
) {
    private val bytes = ByteArray(capacity * slot * if (duplicateMono) 2 else 1)
    private val scale = 1L shl (8 * depth.bytes - 1)
    private var seed = 0x398714dc

    init { require(depth != AudioBitDepth.AUTO && slot in depth.bytes..4) }

    private fun uniform(): Double {
        seed = 1664525 * seed + 1013904223
        return (seed ushr 8) / 16777216.0
    }

    fun encode(samples: DoubleArray, offset: Int, count: Int): ByteArray {
        var pos = 0
        for (i in offset until offset + count) {
            val sample = samples[i].let { if (it.isFinite()) it.coerceIn(-1.0, 1.0) else 0.0 }
            val word = when {
                depth == AudioBitDepth.FLOAT32 -> sample.toFloat().toRawBits()
                sample == 0.0 -> 0
                else -> (sample * scale + uniform() - uniform()).roundToLong()
                    .coerceIn(-scale, scale - 1).toInt() shl ((slot - depth.bytes) * 8)
            }
            repeat(if (duplicateMono) 2 else 1) {
                for (b in 0 until slot) bytes[pos++] = (word ushr (8 * b)).toByte()
            }
        }
        return bytes
    }
}
