package com.hujiayucc.fretlogic.core.theory.engine

import com.hujiayucc.fretlogic.core.theory.model.BuiltInChordQuality
import com.hujiayucc.fretlogic.core.theory.model.ChordSpec
import com.hujiayucc.fretlogic.core.theory.model.HarmonicFunction
import com.hujiayucc.fretlogic.core.theory.model.HarmonicRelationCategory
import com.hujiayucc.fretlogic.core.theory.model.HarmonicRelationItem
import com.hujiayucc.fretlogic.core.theory.model.NoteSpelling
import com.hujiayucc.fretlogic.core.theory.model.PitchClass
import com.hujiayucc.fretlogic.core.theory.model.ScaleDegreeChord
import com.hujiayucc.fretlogic.core.theory.model.ScaleMode
import com.hujiayucc.fretlogic.core.theory.registry.ChordQualityRegistry
import com.hujiayucc.fretlogic.core.theory.registry.ScaleModeRegistry
import com.hujiayucc.fretlogic.core.theory.util.PitchSpelling

object HarmonicRelationEngine {

    fun analyze(
        selectedDegree: ScaleDegreeChord,
        keyRoot: NoteSpelling,
        mode: ScaleMode,
        useSeventhChords: Boolean = false
    ): List<HarmonicRelationItem> {
        val diatonic = ScaleModeRegistry.buildDiatonicChords(keyRoot, mode)
        val sourceChord = if (useSeventhChords) selectedDegree.seventh else selectedDegree.triad
        val sourcePcs = sourceChord.allowedPitchClasses()
        val items = mutableListOf<HarmonicRelationItem>()

        // 1. Common next chords based on harmonic function (top 3)
        val candidateTargets = when (selectedDegree.function) {
            HarmonicFunction.TONIC -> diatonic.filter {
                it.degreeIndex != selectedDegree.degreeIndex &&
                    it.function in setOf(HarmonicFunction.SUBDOMINANT, HarmonicFunction.DOMINANT, HarmonicFunction.TONIC)
            }.sortedBy {
                when (it.function) {
                    HarmonicFunction.SUBDOMINANT -> 0
                    HarmonicFunction.DOMINANT -> 1
                    HarmonicFunction.TONIC -> 2
                }
            }
            HarmonicFunction.SUBDOMINANT -> diatonic.filter {
                it.degreeIndex != selectedDegree.degreeIndex &&
                    it.function in setOf(HarmonicFunction.DOMINANT, HarmonicFunction.TONIC)
            }.sortedBy {
                if (it.function == HarmonicFunction.DOMINANT) 0 else 1
            }
            HarmonicFunction.DOMINANT -> diatonic.filter {
                it.degreeIndex == 0 || it.degreeIndex == 5
            }.sortedBy { it.degreeIndex }
        }

        candidateTargets
            .sortedByDescending { target ->
                val targetChord = if (useSeventhChords) target.seventh else target.triad
                val common = (sourcePcs intersect targetChord.allowedPitchClasses()).size
                val funcPriority = when (selectedDegree.function to target.function) {
                    HarmonicFunction.DOMINANT to HarmonicFunction.TONIC -> if (target.degreeIndex == 0) 20 else 10
                    HarmonicFunction.SUBDOMINANT to HarmonicFunction.DOMINANT -> 15
                    HarmonicFunction.TONIC to HarmonicFunction.SUBDOMINANT -> 12
                    else -> 5
                }
                funcPriority + common
            }
            .take(3)
            .forEach { target ->
                val targetChord = if (useSeventhChords) target.seventh else target.triad
                items += HarmonicRelationItem(
                    category = HarmonicRelationCategory.NEXT_COMMON,
                    relationFormula = target.romanNumeral,
                    targetChord = targetChord,
                    commonTonePitchClasses = sourcePcs intersect targetChord.allowedPitchClasses()
                )
            }

        // 2. Secondary Dominants (V/x for diatonic major/minor degrees ii, iii, IV, V, vi)
        val dom7Quality = ChordQualityRegistry.get(BuiltInChordQuality.DOM7)
        val secondaryDegrees = diatonic.filter { deg ->
            deg.degreeIndex in 1..5 &&
                deg.triad.quality.builtIn in setOf(BuiltInChordQuality.MAJOR, BuiltInChordQuality.MINOR)
        }.sortedBy { if (it.degreeIndex == selectedDegree.degreeIndex) 0 else it.degreeIndex }

        secondaryDegrees.forEach { deg ->
            val secDomRoot = PitchSpelling.transpose(deg.triad.root, 7, 4)
            val secDomChord = ChordSpec(secDomRoot, dom7Quality)
            items += HarmonicRelationItem(
                category = HarmonicRelationCategory.SECONDARY_DOMINANT,
                relationFormula = "V/${deg.romanNumeral}",
                targetChord = secDomChord,
                commonTonePitchClasses = sourcePcs intersect secDomChord.allowedPitchClasses()
            )
        }

        // 3. Modal Borrowing from parallel mode
        val borrowList: List<Pair<ScaleMode, List<Int>>> = when (mode) {
            ScaleMode.MAJOR -> listOf(ScaleMode.NATURAL_MINOR to listOf(3, 5, 6, 1))
            ScaleMode.NATURAL_MINOR, ScaleMode.HARMONIC_MINOR, ScaleMode.DORIAN ->
                listOf(ScaleMode.MAJOR to listOf(3, 0))
            ScaleMode.MIXOLYDIAN -> listOf(
                ScaleMode.NATURAL_MINOR to listOf(3, 5),
                ScaleMode.MAJOR to listOf(4)
            )
        }
        borrowList.forEach { (srcMode, degreeIndices) ->
            val parallelChords = ScaleModeRegistry.buildDiatonicChords(keyRoot, srcMode)
            degreeIndices.forEach { idx ->
                val deg = parallelChords[idx]
                val borrowedChord = if (useSeventhChords && deg.degreeIndex != 0) deg.seventh else deg.triad
                items += HarmonicRelationItem(
                    category = HarmonicRelationCategory.MODAL_BORROW,
                    relationFormula = deg.romanNumeral,
                    targetChord = borrowedChord,
                    commonTonePitchClasses = sourcePcs intersect borrowedChord.allowedPitchClasses(),
                    sourceMode = srcMode
                )
            }
        }

        // 4. Tritone Substitution (for V7 and selected dominant / secondary dominant)
        val dominantDegree = diatonic[4]
        val v7Chord = ChordSpec(dominantDegree.triad.root, dom7Quality)
        val subBaseChord = if (selectedDegree.function == HarmonicFunction.DOMINANT ||
            selectedDegree.seventh.quality.builtIn == BuiltInChordQuality.DOM7
        ) {
            ChordSpec(selectedDegree.triad.root, dom7Quality)
        } else {
            v7Chord
        }
        val subRoot = PitchSpelling.transpose(subBaseChord.root, 6, 4)
        val subChord = ChordSpec(subRoot, dom7Quality)
        items += HarmonicRelationItem(
            category = HarmonicRelationCategory.TRITONE_SUB,
            relationFormula = "SubV7",
            targetChord = subChord,
            commonTonePitchClasses = sourcePcs intersect subChord.allowedPitchClasses()
        )

        return items
    }

    /**
     * Common tones between [chord] and key pillar degrees (I, IV, V, vi), spelled in key.
     */
    fun commonTonesWithPillars(
        chord: ChordSpec,
        keyRoot: NoteSpelling,
        mode: ScaleMode
    ): Map<ScaleDegreeChord, List<NoteSpelling>> {
        val diatonic = ScaleModeRegistry.buildDiatonicChords(keyRoot, mode)
        val chordPcs = chord.allowedPitchClasses()
        val pillarIndices = listOf(0, 3, 4, 5)
        return pillarIndices.associate { idx ->
            val deg = diatonic[idx]
            val commonPcs = chordPcs intersect deg.triad.allowedPitchClasses()
            val spelled = commonPcs.map { pc -> PitchSpelling.spellForChord(deg.triad, pc) }
            deg to spelled
        }
    }
}
