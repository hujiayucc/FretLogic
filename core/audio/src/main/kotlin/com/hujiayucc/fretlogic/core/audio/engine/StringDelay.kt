package com.hujiayucc.fretlogic.core.audio.engine

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Loop filter, gain and read head form one tuning. Never change one without the others. */
internal class StringDelay {
    companion object {
        const val CAPACITY = 65536 // Includes MIDI 12 (C0) at 768 kHz with room for interpolation.
        fun capacityAt(rate: Int) = if (rate > 384000) CAPACITY else CAPACITY / 2
    }

    var whole = 0
    var delay = 0.0
    var pole = 0f
    var feedback = 0f
    var allPass = 0f
    var frequency = 0.0
    var fundamentalSeconds = 0.0
    var fifthSeconds = 0.0

    fun tune(rate: Int, hz: Double, t60: Double, fifthT60: Double) {
        val capacity = capacityAt(rate)
        frequency = hz.coerceIn(rate / (capacity - 3.0), rate / 3.0)
        fundamentalSeconds = t60
        fifthSeconds = fifthT60
        val omega = 2 * PI * frequency / rate
        val harmonic = minOf(5, (0.4 * rate / frequency).toInt())
        val gain = 10.0.pow(-3 / (frequency * t60))
        // |H(w)|² = 1 / (1 + B sin²(w/2)) for the normalized one-pole loop.
        val s1 = sin(omega / 2).let { it * it }
        val sk = sin(harmonic * omega / 2).let { it * it }
        val ratio = 10.0.pow(6 / frequency * (1 / fifthT60 - 1 / t60) * (harmonic * harmonic - 1) / 24)
        val b = if (harmonic < 2) 0.0 else {
            val maximum = (1 / (gain * gain) - 1) * 0.98 / s1
            ((ratio - 1) / (sk - ratio * s1).coerceAtLeast(1e-12)).coerceIn(0.0, maximum)
        }
        val a = b / (sqrt(1 + b) + 1).let { it * it }
        pole = a.toFloat()
        feedback = (gain * sqrt(1 + b * s1)).coerceAtMost(0.999999).toFloat()
        val phaseDelay = atan2(a * sin(omega), 1 - a * cos(omega)) / omega
        delay = (rate / frequency - phaseDelay).coerceIn(3.0, capacity - 3.0)
        whole = floor(delay - 0.5).toInt()
        val frac = delay - whole
        allPass = (sin((1 - frac) * omega / 2) / sin((1 + frac) * omega / 2)).toFloat()
    }
}

/** Four samples around the moving read head. The ring length is a power of two. */
internal fun FloatArray.interpolateDelay(write: Int, delay: Double): Float {
    val whole = delay.toInt()
    val t = (delay - whole).toFloat()
    val i = write - whole
    val mask = size - 1
    val a = this[(i + 1) and mask]
    val b = this[i and mask]
    val c = this[(i - 1) and mask]
    val d = this[(i - 2) and mask]
    return b + t * ((-2 * a - 3 * b + 6 * c - d) + t * (3 * (a - 2 * b + c) +
        t * (d - a + 3 * (b - c)))) / 6
}
