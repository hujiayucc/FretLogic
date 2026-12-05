package com.hujiayucc.fretlogic.core.theory.engine

import com.hujiayucc.fretlogic.core.theory.model.BuiltInChordQuality
import com.hujiayucc.fretlogic.core.theory.model.ChordSpec
import com.hujiayucc.fretlogic.core.theory.model.EnharmonicModulationType
import com.hujiayucc.fretlogic.core.theory.model.ModulationAnalysis
import com.hujiayucc.fretlogic.core.theory.model.NoteSpelling
import com.hujiayucc.fretlogic.core.theory.model.OverlayScale
import com.hujiayucc.fretlogic.core.theory.model.PivotChordMatch
import com.hujiayucc.fretlogic.core.theory.model.ScaleMode
import com.hujiayucc.fretlogic.core.theory.registry.ChordQualityRegistry
import com.hujiayucc.fretlogic.core.theory.registry.ScaleModeRegistry
import com.hujiayucc.fretlogic.core.theory.util.PitchSpelling

object ModulationAnalyzer {

    fun analyze(
        fromKeyRoot: NoteSpelling,
        fromMode: ScaleMode,
        toKeyRoot: NoteSpelling,
        toMode: ScaleMode
    ): ModulationAnalysis {
        val sourceChords = ScaleModeRegistry.buildDiatonicChords(fromKeyRoot, fromMode)
        val targetChords = ScaleModeRegistry.buildDiatonicChords(toKeyRoot, toMode)

        val pivots = mutableListOf<PivotChordMatch>()
        fun match(source: ChordSpec, target: ChordSpec, sourceRoman: String, targetRoman: String) {
            if (source.quality.builtIn == target.quality.builtIn &&
                source.allowedPitchClasses() == target.allowedPitchClasses()
            ) {
                pivots += PivotChordMatch(source, sourceRoman, targetRoman)
            }
        }
        for (src in sourceChords) {
            for (dst in targetChords) {
                match(src.triad, dst.triad, src.romanNumeral, dst.romanNumeral)
            }
        }
        for (src in sourceChords) {
            for (dst in targetChords) {
                match(src.seventh, dst.seventh, src.romanNumeral, dst.romanNumeral)
            }
        }

        val dom7 = ChordQualityRegistry.get(BuiltInChordQuality.DOM7)
        val targetDominantRoot = PitchSpelling.transpose(toKeyRoot, 7, 4)
        val dominantBridge = ChordSpec(targetDominantRoot, dom7)

        val semitoneDistance = (toKeyRoot.pitchClass.value - fromKeyRoot.pitchClass.value).mod(12)
        val enharmonicType = when {
            fromKeyRoot.pitchClass == toKeyRoot.pitchClass && fromKeyRoot != toKeyRoot ->
                EnharmonicModulationType.PARALLEL_ENHARMONIC_KEY
            semitoneDistance in setOf(3, 6, 9) ->
                EnharmonicModulationType.DIM7_SYMMETRIC
            semitoneDistance in setOf(1, 11) ->
                EnharmonicModulationType.GER_AUG6_DOM7
            else -> EnharmonicModulationType.NONE
        }

        val srcScale = ScaleModeRegistry.scalePitchClasses(fromKeyRoot, fromMode, OverlayScale.KEY_MODE)
        val dstScale = ScaleModeRegistry.scalePitchClasses(toKeyRoot, toMode, OverlayScale.KEY_MODE)

        return ModulationAnalysis(
            fromKeyRoot = fromKeyRoot,
            fromMode = fromMode,
            toKeyRoot = toKeyRoot,
            toMode = toMode,
            pivotChords = pivots,
            dominantBridgeChord = dominantBridge,
            enharmonicType = enharmonicType,
            sharedPitchClassesCount = (srcScale intersect dstScale).size
        )
    }
}
