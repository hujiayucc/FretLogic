package com.hujiayucc.fretlogic.core.theory.engine

import com.hujiayucc.fretlogic.core.theory.model.CapoSuggestion
import com.hujiayucc.fretlogic.core.theory.model.ChordSpec
import com.hujiayucc.fretlogic.core.theory.model.NoteSpelling
import com.hujiayucc.fretlogic.core.theory.model.PitchClass
import com.hujiayucc.fretlogic.core.theory.model.ScaleMode
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import com.hujiayucc.fretlogic.core.theory.model.VoicingTag
import com.hujiayucc.fretlogic.core.theory.util.PitchSpelling

object CapoCalculator {

    fun suggest(
        soundingChords: List<ChordSpec>,
        targetKeyRoot: NoteSpelling,
        mode: ScaleMode,
        tuning: Tuning,
        maxResults: Int = 3
    ): List<CapoSuggestion> {
        if (soundingChords.isEmpty()) return emptyList()

        val suggestions = (0..7).mapNotNull { capoFret ->
            val shapeKeyPc = PitchClass((targetKeyRoot.pitchClass.value - capoFret).mod(12))
            val shapeKeyRoot = PitchSpelling.canonicalMajorKeySpelling(shapeKeyPc)
            val preferFlat = PitchSpelling.prefersFlats(shapeKeyRoot, mode)

            val mappedChords = soundingChords.map { chord ->
                val shapeChordRoot = PitchSpelling.canonicalMajorKeySpelling(
                    PitchClass((chord.root.pitchClass.value - capoFret).mod(12)),
                    preferFlat = if (capoFret == 0) chord.root.accidental < 0 else null
                )
                val shapeBass = chord.bass?.let { bass ->
                    PitchSpelling.canonicalMajorKeySpelling(
                        PitchClass((bass.pitchClass.value - capoFret).mod(12)),
                        preferFlat = if (capoFret == 0) bass.accidental < 0 else null
                    )
                }
                ChordSpec(shapeChordRoot, chord.quality, shapeBass)
            }

            // Evaluate playability at capoFret using sounding chords (absolute fret coordinates)
            val topVoicings = soundingChords.map { chord ->
                VoicingGenerator.generate(chord, tuning, capo = capoFret, limit = 1).firstOrNull()
                    ?: return@mapNotNull null
            }

            val barreCount = topVoicings.count { it.barres.isNotEmpty() }
            val openChordCount = topVoicings.count { VoicingTag.OPEN in it.tags && it.barres.isEmpty() }
            val avgScore = topVoicings.map { it.playabilityScore }.average().toFloat()
            val capoScore = openChordCount * 2.5f - barreCount * 3.5f + avgScore - capoFret * 0.15f

            CapoSuggestion(
                capoFret = capoFret,
                shapeKeyRoot = shapeKeyRoot,
                mode = mode,
                barreCount = barreCount,
                openChordCount = openChordCount,
                averageScore = avgScore,
                mappedChords = mappedChords,
                capoScore = capoScore
            )
        }

        return suggestions
            .sortedByDescending { it.capoScore }
            .take(maxResults)
    }
}
