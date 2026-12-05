package com.hujiayucc.fretlogic.core.theory.engine

import com.hujiayucc.fretlogic.core.theory.model.BuiltInChordQuality
import com.hujiayucc.fretlogic.core.theory.model.ChordQualitySpec
import com.hujiayucc.fretlogic.core.theory.model.ChordSpec
import com.hujiayucc.fretlogic.core.theory.model.ChordToneRole
import com.hujiayucc.fretlogic.core.theory.model.PitchClass
import com.hujiayucc.fretlogic.core.theory.model.ReverseChordMatch
import com.hujiayucc.fretlogic.core.theory.model.ReverseChordSearchResult
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import com.hujiayucc.fretlogic.core.theory.registry.ChordQualityRegistry
import com.hujiayucc.fretlogic.core.theory.util.PitchSpelling

object ReverseChordFinder {

    fun identify(
        selectedFrets: Map<Int, Int>,
        tuning: Tuning,
        preferFlat: Boolean? = null,
        limit: Int = 10
    ): ReverseChordSearchResult {
        val soundingMidi = selectedFrets.entries
            .filter { (strIdx, fret) -> strIdx in 0 until tuning.stringCount && fret >= 0 }
            .map { (strIdx, fret) -> tuning.openMidiNotes[strIdx] + fret }
            .sorted()

        if (soundingMidi.size < 2) {
            val singleNotes = soundingMidi.map {
                PitchSpelling.canonicalMajorKeySpelling(PitchClass(it.mod(12)), preferFlat)
            }
            return ReverseChordSearchResult(
                matches = emptyList(),
                soundingSpellings = singleNotes,
                intervalsFromBass = if (singleNotes.isEmpty()) emptyList() else listOf("1")
            )
        }

        val lowestMidi = soundingMidi.first()
        val bassPc = PitchClass(lowestMidi.mod(12))
        val uniquePcs = soundingMidi.map { PitchClass(it.mod(12)) }.toCollection(linkedSetOf())

        val soundingSpellings = uniquePcs.map { PitchSpelling.canonicalMajorKeySpelling(it, preferFlat) }
        val intervalsFromBass = uniquePcs.map { pc ->
            PitchSpelling.intervalLabelFromSemitones((pc.value - bassPc.value).mod(12))
        }

        val matches = mutableListOf<ReverseChordMatch>()
        val qualities = ChordQualityRegistry.all()

        for (rootPc in uniquePcs) {
            val rootSpelling = PitchSpelling.canonicalMajorKeySpelling(rootPc, preferFlat)
            for (quality in qualities) {
                val reqPcs = quality.requiredIntervals.mapTo(linkedSetOf()) { rootPc + it.semitones }
                val optPcs = quality.optionalIntervals.mapTo(linkedSetOf()) { rootPc + it.semitones }
                val allPcs = reqPcs + optPcs

                // Reject if any sounding note is outside the chord
                if (!uniquePcs.all { it in allPcs }) continue
                // Require all mandatory intervals to be present
                if (!reqPcs.all { it in uniquePcs }) continue

                val missingOptional = quality.optionalIntervals
                    .filter { (rootPc + it.semitones) !in uniquePcs }
                    .mapTo(linkedSetOf()) { PitchSpelling.roleForInterval(it) }

                val isSlashInversion = rootPc != bassPc
                val bassSpelling = if (isSlashInversion) {
                    val tempChord = ChordSpec(rootSpelling, quality, null)
                    PitchSpelling.spellForChord(tempChord, bassPc)
                } else {
                    null
                }

                var score = if (!isSlashInversion) 100f else 72f
                score += qualityPriority(quality)
                if (missingOptional.isEmpty()) {
                    score += 8f
                } else {
                    score -= missingOptional.size * 6f
                }
                if (uniquePcs.size == allPcs.size) {
                    score += 4f
                }

                matches += ReverseChordMatch(
                    chord = ChordSpec(root = rootSpelling, quality = quality, bass = bassSpelling),
                    matchScore = score,
                    isSlashInversion = isSlashInversion,
                    missingOptionalRoles = missingOptional
                )
            }
        }

        val sorted = matches
            .sortedWith(compareByDescending<ReverseChordMatch> { it.matchScore }.thenBy { it.chord.displayName() })
            .take(limit)

        return ReverseChordSearchResult(
            matches = sorted,
            soundingSpellings = soundingSpellings,
            intervalsFromBass = intervalsFromBass
        )
    }

    private fun qualityPriority(quality: ChordQualitySpec): Float {
        return when (quality.builtIn) {
            BuiltInChordQuality.MAJOR, BuiltInChordQuality.MINOR -> 14f
            BuiltInChordQuality.DOM7, BuiltInChordQuality.MAJ7, BuiltInChordQuality.MIN7 -> 11f
            BuiltInChordQuality.SUS4, BuiltInChordQuality.SUS2, BuiltInChordQuality.POWER -> 9f
            BuiltInChordQuality.DIM, BuiltInChordQuality.AUG,
            BuiltInChordQuality.HALF_DIM7, BuiltInChordQuality.DIM7 -> 8f
            BuiltInChordQuality.SIX, BuiltInChordQuality.MINOR_SIX,
            BuiltInChordQuality.ADD9, BuiltInChordQuality.MIN_MAJ7, BuiltInChordQuality.AUG_MAJ7 -> 5f
            BuiltInChordQuality.DOM9, BuiltInChordQuality.MAJ9, BuiltInChordQuality.MIN9,
            BuiltInChordQuality.SEVEN_SUS4, BuiltInChordQuality.DOM13 -> 3f
            null -> 4f
            else -> 3f // extended and altered built-in qualities
        }
    }
}
