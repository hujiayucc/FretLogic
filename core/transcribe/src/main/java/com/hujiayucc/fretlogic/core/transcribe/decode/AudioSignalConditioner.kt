package com.hujiayucc.fretlogic.core.transcribe.decode

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

object AudioSignalConditioner {

    private const val NOISE_FLOOR_RMS = 0.0017782794 // 10^(-55/20)
    private const val MAX_GAIN = 15.848932f // 10^(24/20)
    private const val TARGET_PEAK = 0.90f

    fun condition(
        pcm: FloatArray,
        sampleRate: Int = 22050,
        minPlayableMidi: Int = 40
    ): FloatArray {
        if (pcm.isEmpty()) return FloatArray(0)

        var sum = 0.0
        for (x in pcm) sum += x
        val mean = (sum / pcm.size).toFloat()

        val out = FloatArray(pcm.size) { i -> pcm[i] - mean }

        val minFreqHz = 440.0 * 2.0.pow((minPlayableMidi - 69) / 12.0)
        val cutoffHz = (0.78 * minFreqHz).coerceIn(35.0, 75.0)
        applyButterworthHighPass(out, sampleRate.toDouble(), cutoffHz)

        var sumSq = 0.0
        var peak = 0f
        for (x in out) {
            sumSq += x.toDouble() * x.toDouble()
            val a = abs(x)
            if (a > peak) peak = a
        }
        val rms = sqrt(sumSq / out.size)
        if (peak <= 1e-6f) return out

        val gain = when {
            peak > 0.99f -> TARGET_PEAK / peak
            rms > NOISE_FLOOR_RMS && peak < TARGET_PEAK -> (TARGET_PEAK / peak).coerceAtMost(MAX_GAIN)
            else -> 1f
        }
        if (gain != 1f) {
            for (i in out.indices) {
                out[i] = (out[i] * gain).coerceIn(-1f, 1f)
            }
        }
        return out
    }

    private fun applyButterworthHighPass(samples: FloatArray, sampleRate: Double, cutoffHz: Double) {
        if (sampleRate <= 0.0 || cutoffHz <= 0.0 || cutoffHz >= sampleRate * 0.45) return
        val w0 = 2.0 * PI * cutoffHz / sampleRate
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val alpha = sinW0 / (2.0 * 0.7071067811865476)

        val a0 = 1.0 + alpha
        val b0 = ((1.0 + cosW0) * 0.5) / a0
        val b1 = -(1.0 + cosW0) / a0
        val b2 = ((1.0 + cosW0) * 0.5) / a0
        val a1 = (-2.0 * cosW0) / a0
        val a2 = (1.0 - alpha) / a0

        var x1 = 0.0
        var x2 = 0.0
        var y1 = 0.0
        var y2 = 0.0
        for (i in samples.indices) {
            val x0 = samples[i].toDouble()
            val y0 = b0 * x0 + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1
            x1 = x0
            y2 = y1
            y1 = y0
            samples[i] = y0.toFloat()
        }
    }
}
