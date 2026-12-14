package com.hujiayucc.fretlogic.core.theory.model

/** Semitones above an open string (or above a stopped fret for an artificial harmonic). */
object HarmonicPitch {
    @JvmStatic
    fun semitones(node: Int): Double = when (node) {
        4, 9 -> 12.0 * Math.log(5.0) / Math.log(2.0)
        5, 24 -> 24.0
        7, 19 -> 12.0 * Math.log(3.0) / Math.log(2.0)
        else -> 12.0
    }
}
