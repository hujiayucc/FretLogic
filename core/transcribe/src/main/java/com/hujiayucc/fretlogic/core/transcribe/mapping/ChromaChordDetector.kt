package com.hujiayucc.fretlogic.core.transcribe.mapping

import com.hujiayucc.fretlogic.core.theory.codec.TablatureChordMark
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.transcribe.api.QuantizedNote
import com.hujiayucc.fretlogic.core.transcribe.api.QuantizedSequence
import kotlin.math.sqrt

data class ChordRegion(
    val measure: Int,
    val startTick: Int,
    val endTick: Int,
    val symbol: String,
    val rootPc: Int,
    val pitchClasses: Set<Int>
)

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
        ChordTemplate("sus2", intArrayOf(0, 2, 7)),
        ChordTemplate("5", intArrayOf(0, 7)),
        ChordTemplate("add9", intArrayOf(0, 2, 4, 7)),
        ChordTemplate("dim", intArrayOf(0, 3, 6)),
        ChordTemplate("aug", intArrayOf(0, 4, 8)),
        ChordTemplate("6", intArrayOf(0, 4, 7, 9)),
        ChordTemplate("m6", intArrayOf(0, 3, 7, 9))
    )

    private data class ChordMatch(
        val symbol: String,
        val rootPc: Int,
        val pitchClasses: Set<Int>,
        val score: Double
    )

    fun detectChordRegions(
        sequence: QuantizedSequence,
        minSimilarity: Double = 0.72
    ): List<ChordRegion> {
        val byMeasure = sequence.notes.groupBy { it.measure }
        val regions = mutableListOf<ChordRegion>()
        val allowHalfSplit = sequence.timeSignatureNum in setOf(2, 4) &&
            sequence.beatUnit == 4 &&
            sequence.measureTicks % 2 == 0
        val halfTick = sequence.measureTicks / 2

        for (measure in 1..sequence.measureCount) {
            val notes = byMeasure[measure].orEmpty()
            if (notes.size < 2) continue

            if (allowHalfSplit) {
                val firstHalf = notes.filter { it.startTick < halfTick }
                val secondHalf = notes.filter { it.startTick >= halfTick }
                if (firstHalf.size >= 2 && secondHalf.size >= 2) {
                    val m1 = matchChord(firstHalf, minSimilarity = 0.76)
                    val m2 = matchChord(secondHalf, minSimilarity = 0.76)
                    if (m1 != null && m2 != null && m1.symbol != m2.symbol) {
                        regions += ChordRegion(
                            measure = measure,
                            startTick = 0,
                            endTick = halfTick,
                            symbol = m1.symbol,
                            rootPc = m1.rootPc,
                            pitchClasses = m1.pitchClasses
                        )
                        regions += ChordRegion(
                            measure = measure,
                            startTick = halfTick,
                            endTick = sequence.measureTicks,
                            symbol = m2.symbol,
                            rootPc = m2.rootPc,
                            pitchClasses = m2.pitchClasses
                        )
                        continue
                    }
                }
            }

            val fullMatch = matchChord(notes, minSimilarity = minSimilarity)
            if (fullMatch != null) {
                regions += ChordRegion(
                    measure = measure,
                    startTick = 0,
                    endTick = sequence.measureTicks,
                    symbol = fullMatch.symbol,
                    rootPc = fullMatch.rootPc,
                    pitchClasses = fullMatch.pitchClasses
                )
            }
        }
        return regions
    }

    fun detectMeasureChords(
        sequence: QuantizedSequence,
        minSimilarity: Double = 0.72
    ): List<TablatureChordMark> {
        val regions = detectChordRegions(sequence, minSimilarity)
        val marks = mutableListOf<TablatureChordMark>()
        var lastSymbol: String? = null
        for (r in regions) {
            if (r.symbol != lastSymbol) {
                marks += TablatureChordMark(
                    measure = r.measure,
                    startTick = r.startTick,
                    chordSymbol = r.symbol
                )
                lastSymbol = r.symbol
            }
        }
        return marks
    }

    private fun matchChord(
        notes: List<QuantizedNote>,
        minSimilarity: Double
    ): ChordMatch? {
        if (notes.size < 2) return null

        val chroma = DoubleArray(12)
        val lowestPitch = notes.minOf { it.midiPitch }
        var totalChroma = 0.0
        for (n in notes) {
            val pc = ((n.midiPitch % 12) + 12) % 12
            val bassBoost = if (n.midiPitch == lowestPitch) 1.45 else 1.0
            val energy = n.durationTicks * n.velocity.toDouble() * bassBoost
            chroma[pc] += energy
            totalChroma += energy
        }

        val chromaNorm = sqrt(chroma.sumOf { it * it })
        if (chromaNorm <= 1e-6) return null
        val lowestPc = ((lowestPitch % 12) + 12) % 12

        var bestMatch: ChordMatch? = null
        var bestScore = minSimilarity

        for (root in 0 until 12) {
            for (tpl in TEMPLATES) {
                var inDot = 0.0
                for (iv in tpl.intervals) {
                    inDot += chroma[(root + iv) % 12]
                }
                val outEnergy = (totalChroma - inDot).coerceAtLeast(0.0)
                val bassBonus = if (lowestPc == root) 0.04 else 0.0
                val sim = (inDot - 0.35 * outEnergy) / (chromaNorm * sqrt(tpl.intervals.size.toDouble())) + bassBonus
                if (sim > bestScore) {
                    val rawSymbol = "${NOTE_NAMES[root]}${tpl.suffix}"
                    val validated = ChordParser.parse(rawSymbol)?.displayName() ?: continue
                    val pcs = tpl.intervals.mapTo(hashSetOf()) { (root + it) % 12 }
                    bestScore = sim
                    bestMatch = ChordMatch(
                        symbol = validated,
                        rootPc = root,
                        pitchClasses = pcs,
                        score = sim
                    )
                }
            }
        }
        return bestMatch
    }
}
