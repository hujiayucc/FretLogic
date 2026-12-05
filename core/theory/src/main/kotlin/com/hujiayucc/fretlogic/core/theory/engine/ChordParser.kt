package com.hujiayucc.fretlogic.core.theory.engine

import com.hujiayucc.fretlogic.core.theory.model.BuiltInChordQuality
import com.hujiayucc.fretlogic.core.theory.model.ChordQualitySpec
import com.hujiayucc.fretlogic.core.theory.model.ChordSpec
import com.hujiayucc.fretlogic.core.theory.model.NoteLetter
import com.hujiayucc.fretlogic.core.theory.model.NoteSpelling
import com.hujiayucc.fretlogic.core.theory.model.Progression
import com.hujiayucc.fretlogic.core.theory.model.ProgressionBar
import com.hujiayucc.fretlogic.core.theory.model.ProgressionPresetId
import com.hujiayucc.fretlogic.core.theory.model.ScaleMode
import com.hujiayucc.fretlogic.core.theory.registry.ChordQualityRegistry
import com.hujiayucc.fretlogic.core.theory.registry.PresetCatalog
import com.hujiayucc.fretlogic.core.theory.util.PitchSpelling

object ChordParser {

    private val NOTE_REGEX = Regex("^([A-Ga-g])(bb|##|x|b|#)?(.*)$")

    fun parseNote(raw: String): Pair<NoteSpelling, String>? {
        val normalized = raw.trim()
            .replace('♭', 'b')
            .replace('♯', '#')
        val match = NOTE_REGEX.matchEntire(normalized) ?: return null
        val letter = NoteLetter.valueOf(match.groupValues[1].uppercase())
        val acc = when (match.groupValues[2]) {
            "bb" -> -2
            "b" -> -1
            "#" -> 1
            "##", "x" -> 2
            else -> 0
        }
        return NoteSpelling(letter, acc) to match.groupValues[3]
    }

    fun parse(input: String, customQualities: List<ChordQualitySpec>? = null): ChordSpec? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null

        val slashIdx = trimmed.lastIndexOf('/')
        val mainPart: String
        val bass: NoteSpelling?
        if (slashIdx > 0) {
            val potentialBass = trimmed.substring(slashIdx + 1)
            val parsedBass = parseNote(potentialBass)
            if (parsedBass != null && parsedBass.second.isEmpty()) {
                mainPart = trimmed.substring(0, slashIdx)
                bass = parsedBass.first
            } else {
                mainPart = trimmed
                bass = null
            }
        } else {
            mainPart = trimmed
            bass = null
        }

        val (root, rawSuffix) = parseNote(mainPart) ?: return null
        val suffix = rawSuffix.trim().replace('−', '-').replace('–', '-').replace('△', 'Δ')
        val quality = ChordQualityRegistry.findBySuffixOrAlias(rawSuffix, customQualities)
            ?: if (suffix != rawSuffix) ChordQualityRegistry.findBySuffixOrAlias(suffix, customQualities) else null
        if (quality == null) return null
        return ChordSpec(root = root, quality = quality, bass = bass)
    }

    private val ROMAN_TOKENS = listOf(
        "VII" to 6, "vii" to 6,
        "III" to 2, "iii" to 2,
        "VI" to 5, "vi" to 5,
        "IV" to 3, "iv" to 3,
        "II" to 1, "ii" to 1,
        "V" to 4, "v" to 4,
        "I" to 0, "i" to 0
    )

    private val MAJOR_SCALE_SEMITONES = intArrayOf(0, 2, 4, 5, 7, 9, 11)

    /**
     * Parses Roman numeral chord formulas such as "I", "ii7", "V7", "ii°7", "bVII", "IVmaj7".
     */
    fun parseRomanNumeral(
        roman: String,
        keyRoot: NoteSpelling,
        mode: ScaleMode = ScaleMode.MAJOR
    ): ChordSpec? {
        var rest = roman.trim()
            .replace('♭', 'b')
            .replace('♯', '#')
        if (rest.isEmpty()) return null

        var accidentalShift = 0
        while (rest.startsWith("b") || rest.startsWith("#")) {
            accidentalShift += if (rest[0] == 'b') -1 else 1
            rest = rest.substring(1)
        }

        val tokenPair = ROMAN_TOKENS.firstOrNull { (tok, _) ->
            rest.startsWith(tok, ignoreCase = false)
        } ?: return null

        val (romanStr, diatonicStep) = tokenPair
        val isLowercase = romanStr[0].isLowerCase()
        val modifier = rest.substring(romanStr.length)

        val baseSemitones = when (mode) {
            ScaleMode.MAJOR -> MAJOR_SCALE_SEMITONES[diatonicStep]
            ScaleMode.NATURAL_MINOR -> intArrayOf(0, 2, 3, 5, 7, 8, 10)[diatonicStep]
            ScaleMode.HARMONIC_MINOR -> intArrayOf(0, 2, 3, 5, 7, 8, 11)[diatonicStep]
            ScaleMode.DORIAN -> intArrayOf(0, 2, 3, 5, 7, 9, 10)[diatonicStep]
            ScaleMode.MIXOLYDIAN -> intArrayOf(0, 2, 4, 5, 7, 9, 10)[diatonicStep]
        }
        // When an explicit flat/sharp prefix like bVII or bVI is used relative to major scale degrees,
        // avoid double-flatting in minor modes if the mode's native degree is already lowered.
        val semitones = if (accidentalShift != 0) {
            MAJOR_SCALE_SEMITONES[diatonicStep] + accidentalShift
        } else {
            baseSemitones
        }

        val chordRoot = PitchSpelling.transpose(keyRoot, semitones, diatonicStep)

        val builtIn = when (modifier) {
            "" -> if (isLowercase) BuiltInChordQuality.MINOR else BuiltInChordQuality.MAJOR
            "+" -> BuiltInChordQuality.AUG
            "°" -> BuiltInChordQuality.DIM
            "°7" -> if (diatonicStep == 6 && mode == ScaleMode.HARMONIC_MINOR) {
                BuiltInChordQuality.DIM7
            } else {
                BuiltInChordQuality.HALF_DIM7
            }
            "ø", "ø7", "m7b5" -> BuiltInChordQuality.HALF_DIM7
            "dim7" -> BuiltInChordQuality.DIM7
            "7" -> if (isLowercase) BuiltInChordQuality.MIN7 else BuiltInChordQuality.DOM7
            "maj7", "M7", "Δ7" -> if (isLowercase) BuiltInChordQuality.MIN_MAJ7 else BuiltInChordQuality.MAJ7
            "mMaj7" -> BuiltInChordQuality.MIN_MAJ7
            "sus4" -> BuiltInChordQuality.SUS4
            "sus2" -> BuiltInChordQuality.SUS2
            "7sus4" -> BuiltInChordQuality.SEVEN_SUS4
            "6" -> if (isLowercase) BuiltInChordQuality.MINOR_SIX else BuiltInChordQuality.SIX
            "9" -> if (isLowercase) BuiltInChordQuality.MIN9 else BuiltInChordQuality.DOM9
            "maj9" -> BuiltInChordQuality.MAJ9
            "add9" -> BuiltInChordQuality.ADD9
            else -> null
        }
        val quality = builtIn?.let(ChordQualityRegistry::get) ?: run {
            val suffix = if (isLowercase) "m$modifier" else modifier
            ChordQualityRegistry.findBySuffixOrAlias(suffix, emptyList()) ?: return null
        }

        return ChordSpec(root = chordRoot, quality = quality)
    }

    fun buildPresetProgression(
        presetId: ProgressionPresetId,
        keyRoot: NoteSpelling,
        mode: ScaleMode = defaultModeForPreset(presetId)
    ): Progression {
        val formulas = PresetCatalog.progressionRomanFormulas.getValue(presetId)
        val bars = formulas.mapIndexed { idx, roman ->
            val chord = parseRomanNumeral(roman, keyRoot, mode)
                ?: error("Invalid built-in roman formula '$roman' in $presetId")
            ProgressionBar(
                id = "${presetId.name.lowercase()}_bar_$idx",
                chord = chord,
                durationBeats = 4,
                romanHint = roman
            )
        }
        return Progression(
            schemaVersion = 1,
            id = "preset_${presetId.name.lowercase()}",
            presetId = presetId,
            bars = bars
        )
    }

    fun defaultModeForPreset(presetId: ProgressionPresetId): ScaleMode = when (presetId) {
        ProgressionPresetId.MINOR_II_V_I, ProgressionPresetId.ANDALUSIAN -> ScaleMode.NATURAL_MINOR
        else -> ScaleMode.MAJOR
    }
}
