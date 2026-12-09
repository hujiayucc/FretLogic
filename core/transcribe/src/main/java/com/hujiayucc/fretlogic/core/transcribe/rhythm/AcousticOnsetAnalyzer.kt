package com.hujiayucc.fretlogic.core.transcribe.rhythm

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

object AcousticOnsetAnalyzer {

    fun extractOnsetFlux(
        pcm: FloatArray,
        sampleRate: Int = 22050,
        hopSec: Double = 0.010
    ): FloatArray {
        if (pcm.isEmpty() || sampleRate <= 0 || hopSec <= 0.0) return FloatArray(0)
        val hop = max(1, (sampleRate * hopSec).roundToInt())
        val win = hop * 2
        if (pcm.size < win) return FloatArray(1)

        val nFrames = max(1, (pcm.size - win) / hop + 1)
        val lowE = DoubleArray(nFrames)
        val highE = DoubleArray(nFrames)

        for (f in 0 until nFrames) {
            val base = f * hop
            val end = min(pcm.size, base + win)
            var le = 0.0
            var he = 0.0
            var prev = pcm[base].toDouble()
            for (i in base until end) {
                val x = pcm[i].toDouble()
                val d = x - prev
                prev = x
                le += x * x
                he += d * d
            }
            val count = (end - base).coerceAtLeast(1).toDouble()
            lowE[f] = sqrt(le / count)
            highE[f] = sqrt(he / count)
        }

        val flux = FloatArray(nFrames)
        var maxFlux = 0f
        for (f in 1 until nFrames) {
            val dl = max(0.0, lowE[f] - lowE[f - 1])
            val dh = max(0.0, highE[f] - highE[f - 1])
            val v = (0.4 * dl + 1.6 * dh).toFloat()
            flux[f] = v
            if (v > maxFlux) maxFlux = v
        }
        if (maxFlux > 1e-9f) {
            for (f in flux.indices) {
                flux[f] = (flux[f] / maxFlux).coerceIn(0f, 1f)
            }
        }
        return flux
    }
}
