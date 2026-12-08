package com.hujiayucc.fretlogic.core.transcribe.mapping

import com.hujiayucc.fretlogic.core.theory.codec.TablatureChordMark
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.transcribe.api.QuantizedSequence
import kotlin.math.sqrt

object ChromaChordDetector {

    private val NOTE_NAMES = arrayOf("C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B")

    private data class ChordTemplate(val suffix: String, val intervals: IntArray)

    private val TEMPLATES = listOf(
        ChordTemplate("", intArrayOf(0, 4, 7)),
        ChordTemplate("m", intArrayOf(0, 3, 7)),
        ChordTemplate("7", intArrayOf(0, 4, 7, 10)),
        ChordTemplate("maj7", intArrayOf(0, 4, 7, 11)),
        ChordTemplate("m7", intArrayOf(0, 3, 7, 10)),
        ChordTemplate("sus4", intArrayOf(0, 5, 7)),
        ChordTemplate("sus2", intArrayOf(0, 2, 7))
    )

    fun detectMeasureChords(
        sequence: QuantizedSequence,
        minSimilarity: Double = 0.72
    ): List<TablatureChordMark> {
        val byMeasure = sequence.notes.groupBy { it.measure }
        val marks = mutableListOf<TablatureChordMark>()
        var lastSymbol: String? = null

        for (measure in 1..sequence.measureCount) {
            val notes = byMeasure[measure].orEmpty()
            if (notes.size < 2) continue

            val chroma = DoubleArray(12)
            val lowestPitch = notes.minOf { it.midiPitch }
            for (n in notes) {
                val pc = ((n.midiPitch % 12) + 12) % 12
                val bassBoost = if (n.midiPitch == lowestPitch) 1.45 else 1.0
                chroma[pc] += n.durationTicks * n.velocity.toDouble() * bassBoost
            }

            val chromaNorm = sqrt(chroma.sumOf { it * it })
            if (chromaNorm <= 1e-6) continue

            var bestSymbol: String? = null
            var bestScore = minSimilarity

            for (root in 0 until 12) {
                for (tpl in TEMPLATES) {
                    var dot = 0.0
                    for (iv in tpl.intervals) {
                        dot += chroma[(root + iv) % 12]
                    }
                    val bassBonus = if (((lowestPitch % 12) + 12) % 12 == root) 0.04 else 0.0
                    val sim = dot / (chromaNorm * sqrt(tpl.intervals.size.toDouble())) + bassBonus
                    if (sim > bestScore) {
                        bestScore = sim
                        bestSymbol = "${NOTE_NAMES[root]}${tpl.suffix}"
                    }
                }
            }

            val validated = bestSymbol?.let { ChordParser.parse(it)?.displayName() }
            if (validated != null && validated != lastSymbol) {
                marks += TablatureChordMark(measure = measure, startTick = 0, chordSymbol = validated)
                lastSymbol = validated
            }
        }
        return marks
    }
}
