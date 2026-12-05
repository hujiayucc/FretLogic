package com.hujiayucc.fretlogic.core.theory.util

import com.hujiayucc.fretlogic.core.theory.model.ChordSpec
import com.hujiayucc.fretlogic.core.theory.model.ChordToneRole
import com.hujiayucc.fretlogic.core.theory.model.Interval
import com.hujiayucc.fretlogic.core.theory.model.NoteLetter
import com.hujiayucc.fretlogic.core.theory.model.NoteSpelling
import com.hujiayucc.fretlogic.core.theory.model.PitchClass
import com.hujiayucc.fretlogic.core.theory.model.ScaleMode

/**
 * Diatonic spelling arithmetic, Circle of Fifths canonical spellings,
 * and key-signature-aware note naming utilities.
 */
object PitchSpelling {

    data class CircleOfFifthsEntry(
        val index: Int,
        val majorPrimary: NoteSpelling,
        val majorEnharmonic: NoteSpelling? = null,
        val minorPrimary: NoteSpelling,
        val minorEnharmonic: NoteSpelling? = null,
        val sharpFlatCount: Int // positive = sharps, negative = flats
    )

    val CIRCLE_OF_FIFTHS: List<CircleOfFifthsEntry> = listOf(
        CircleOfFifthsEntry(0, NoteSpelling(NoteLetter.C, 0), null, NoteSpelling(NoteLetter.A, 0), null, 0),
        CircleOfFifthsEntry(1, NoteSpelling(NoteLetter.G, 0), null, NoteSpelling(NoteLetter.E, 0), null, 1),
        CircleOfFifthsEntry(2, NoteSpelling(NoteLetter.D, 0), null, NoteSpelling(NoteLetter.B, 0), null, 2),
        CircleOfFifthsEntry(3, NoteSpelling(NoteLetter.A, 0), null, NoteSpelling(NoteLetter.F, 1), null, 3),
        CircleOfFifthsEntry(4, NoteSpelling(NoteLetter.E, 0), null, NoteSpelling(NoteLetter.C, 1), null, 4),
        CircleOfFifthsEntry(5, NoteSpelling(NoteLetter.B, 0), NoteSpelling(NoteLetter.C, -1), NoteSpelling(NoteLetter.G, 1), NoteSpelling(NoteLetter.A, -1), 5),
        CircleOfFifthsEntry(6, NoteSpelling(NoteLetter.F, 1), NoteSpelling(NoteLetter.G, -1), NoteSpelling(NoteLetter.D, 1), NoteSpelling(NoteLetter.E, -1), 6),
        CircleOfFifthsEntry(7, NoteSpelling(NoteLetter.D, -1), NoteSpelling(NoteLetter.C, 1), NoteSpelling(NoteLetter.B, -1), NoteSpelling(NoteLetter.A, 1), -5),
        CircleOfFifthsEntry(8, NoteSpelling(NoteLetter.A, -1), null, NoteSpelling(NoteLetter.F, 0), null, -4),
        CircleOfFifthsEntry(9, NoteSpelling(NoteLetter.E, -1), null, NoteSpelling(NoteLetter.C, 0), null, -3),
        CircleOfFifthsEntry(10, NoteSpelling(NoteLetter.B, -1), null, NoteSpelling(NoteLetter.G, 0), null, -2),
        CircleOfFifthsEntry(11, NoteSpelling(NoteLetter.F, 0), null, NoteSpelling(NoteLetter.D, 0), null, -1)
    )

    private val SHARP_SPELLINGS: List<NoteSpelling> = listOf(
        NoteSpelling(NoteLetter.C, 0),
        NoteSpelling(NoteLetter.C, 1),
        NoteSpelling(NoteLetter.D, 0),
        NoteSpelling(NoteLetter.D, 1),
        NoteSpelling(NoteLetter.E, 0),
        NoteSpelling(NoteLetter.F, 0),
        NoteSpelling(NoteLetter.F, 1),
        NoteSpelling(NoteLetter.G, 0),
        NoteSpelling(NoteLetter.G, 1),
        NoteSpelling(NoteLetter.A, 0),
        NoteSpelling(NoteLetter.A, 1),
        NoteSpelling(NoteLetter.B, 0)
    )

    private val FLAT_SPELLINGS: List<NoteSpelling> = listOf(
        NoteSpelling(NoteLetter.C, 0),
        NoteSpelling(NoteLetter.D, -1),
        NoteSpelling(NoteLetter.D, 0),
        NoteSpelling(NoteLetter.E, -1),
        NoteSpelling(NoteLetter.E, 0),
        NoteSpelling(NoteLetter.F, 0),
        NoteSpelling(NoteLetter.G, -1),
        NoteSpelling(NoteLetter.G, 0),
        NoteSpelling(NoteLetter.A, -1),
        NoteSpelling(NoteLetter.A, 0),
        NoteSpelling(NoteLetter.B, -1),
        NoteSpelling(NoteLetter.B, 0)
    )

    private val GUITAR_SHAPE_SPELLINGS: List<NoteSpelling> = listOf(
        NoteSpelling(NoteLetter.C, 0),
        NoteSpelling(NoteLetter.C, 1),
        NoteSpelling(NoteLetter.D, 0),
        NoteSpelling(NoteLetter.E, -1),
        NoteSpelling(NoteLetter.E, 0),
        NoteSpelling(NoteLetter.F, 0),
        NoteSpelling(NoteLetter.F, 1),
        NoteSpelling(NoteLetter.G, 0),
        NoteSpelling(NoteLetter.A, -1),
        NoteSpelling(NoteLetter.A, 0),
        NoteSpelling(NoteLetter.B, -1),
        NoteSpelling(NoteLetter.B, 0)
    )

    /**
     * Transpose [root] strictly by [semitones] and [diatonicSteps] so diatonic spelling
     * stays theoretically valid (e.g., F + (5, 3) -> Bb, C + (9, 6) -> Bbb).
     */
    fun transpose(root: NoteSpelling, semitones: Int, diatonicSteps: Int): NoteSpelling {
        val targetLetter = NoteLetter.entries[(root.letter.step + diatonicSteps).mod(7)]
        val targetPc = (root.pitchClass.value + semitones).mod(12)
        val rawAcc = (targetPc - targetLetter.basePitch).mod(12)
        val signedAcc = if (rawAcc > 6) rawAcc - 12 else rawAcc
        return NoteSpelling(targetLetter, signedAcc)
    }

    fun transposeByInterval(root: NoteSpelling, interval: Interval): NoteSpelling =
        transpose(root, interval.semitones, interval.diatonicSteps)

    /**
     * Canonical major key spelling for a pitch class (using circle-of-fifths defaults).
     */
    fun canonicalMajorKeySpelling(pc: PitchClass, preferFlat: Boolean? = null): NoteSpelling {
        return when (preferFlat) {
            true -> FLAT_SPELLINGS[pc.value]
            false -> SHARP_SPELLINGS[pc.value]
            null -> GUITAR_SHAPE_SPELLINGS[pc.value]
        }
    }

    /**
     * Canonical spelling for an arbitrary pitch class using flat or sharp bias.
     */
    fun spellChromatic(pc: PitchClass, preferFlat: Boolean): NoteSpelling =
        if (preferFlat) FLAT_SPELLINGS[pc.value] else SHARP_SPELLINGS[pc.value]

    /**
     * Determines whether a key signature leans flat (true) or sharp (false).
     */
    fun prefersFlats(keyRoot: NoteSpelling, mode: ScaleMode): Boolean {
        if (keyRoot.accidental < 0) return true
        if (keyRoot.accidental > 0) return false
        val signatureOffset = when (mode) {
            ScaleMode.MAJOR -> 0
            ScaleMode.NATURAL_MINOR -> -3
            ScaleMode.HARMONIC_MINOR -> -3
            ScaleMode.DORIAN -> -2
            ScaleMode.MIXOLYDIAN -> -1
        }
        val effectivePc = (keyRoot.pitchClass.value - signatureOffset).mod(12)
        val entry = CIRCLE_OF_FIFTHS.firstOrNull { it.majorPrimary.pitchClass.value == effectivePc }
        return if (entry != null) entry.sharpFlatCount < 0 else effectivePc in setOf(5, 10, 3, 8, 1)
    }

    fun circleIndexForMajor(root: NoteSpelling): Int? {
        return CIRCLE_OF_FIFTHS.firstOrNull {
            it.majorPrimary.pitchClass == root.pitchClass ||
                it.majorEnharmonic?.pitchClass == root.pitchClass
        }?.index
    }

    fun circleIndexForKey(root: NoteSpelling, mode: ScaleMode): Int {
        val majorOffset = when (mode) {
            ScaleMode.MAJOR -> 0
            ScaleMode.NATURAL_MINOR, ScaleMode.HARMONIC_MINOR -> 3
            ScaleMode.DORIAN -> 10
            ScaleMode.MIXOLYDIAN -> 5
        }
        val relMajorPc = root.pitchClass + majorOffset
        return CIRCLE_OF_FIFTHS.first { it.majorPrimary.pitchClass == relMajorPc }.index
    }

    fun spellForChord(chord: ChordSpec, pc: PitchClass): NoteSpelling {
        chord.quality.allIntervals().forEach { interval ->
            val spelled = transposeByInterval(chord.root, interval)
            if (spelled.pitchClass == pc) return spelled
        }
        chord.bass?.let { if (it.pitchClass == pc) return it }
        return spellChromatic(pc, chord.root.accidental < 0 || chord.root.letter == NoteLetter.F)
    }

    fun roleForInterval(interval: Interval): ChordToneRole {
        return when (interval.diatonicSteps.mod(7)) {
            0 -> ChordToneRole.ROOT
            2 -> ChordToneRole.THIRD
            4 -> ChordToneRole.FIFTH
            6 -> ChordToneRole.SEVENTH
            else -> ChordToneRole.TENSION
        }
    }

    fun intervalLabelFromSemitones(semitones: Int): String = when (semitones.mod(12)) {
        0 -> "1"
        1 -> "b2"
        2 -> "2"
        3 -> "b3"
        4 -> "3"
        5 -> "4"
        6 -> "b5"
        7 -> "5"
        8 -> "#5"
        9 -> "6"
        10 -> "b7"
        11 -> "7"
        else -> "1"
    }
}
