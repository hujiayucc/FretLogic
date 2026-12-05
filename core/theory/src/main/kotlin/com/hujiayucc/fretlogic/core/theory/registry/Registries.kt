package com.hujiayucc.fretlogic.core.theory.registry

import com.hujiayucc.fretlogic.core.theory.model.ArpeggioTarget
import com.hujiayucc.fretlogic.core.theory.model.BeatActionType
import com.hujiayucc.fretlogic.core.theory.model.BuiltInChordQuality
import com.hujiayucc.fretlogic.core.theory.model.ChordQualitySpec
import com.hujiayucc.fretlogic.core.theory.model.ChordSpec
import com.hujiayucc.fretlogic.core.theory.model.CustomScaleSpec
import com.hujiayucc.fretlogic.core.theory.model.HarmonicFunction
import com.hujiayucc.fretlogic.core.theory.model.Interval
import com.hujiayucc.fretlogic.core.theory.model.NoteSpelling
import com.hujiayucc.fretlogic.core.theory.model.OverlayScale
import com.hujiayucc.fretlogic.core.theory.model.PitchClass
import com.hujiayucc.fretlogic.core.theory.model.ProgressionPresetId
import com.hujiayucc.fretlogic.core.theory.model.RhythmPattern
import com.hujiayucc.fretlogic.core.theory.model.RhythmPatternId
import com.hujiayucc.fretlogic.core.theory.model.RhythmStep
import com.hujiayucc.fretlogic.core.theory.model.ScaleDegreeChord
import com.hujiayucc.fretlogic.core.theory.model.ScaleMode
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import com.hujiayucc.fretlogic.core.theory.model.TuningPresetId
import com.hujiayucc.fretlogic.core.theory.util.PitchSpelling
import java.util.concurrent.CopyOnWriteArrayList

object ChordQualityRegistry {

    private val I_1 = Interval(0, 0, "1")
    private val I_2 = Interval(2, 1, "2")
    private val I_B3 = Interval(3, 2, "b3")
    private val I_3 = Interval(4, 2, "3")
    private val I_4 = Interval(5, 3, "4")
    private val I_B5 = Interval(6, 4, "b5")
    private val I_5 = Interval(7, 4, "5")
    private val I_SHARP5 = Interval(8, 4, "#5")
    private val I_6 = Interval(9, 5, "6")
    private val I_BB7 = Interval(9, 6, "bb7")
    private val I_B7 = Interval(10, 6, "b7")
    private val I_7 = Interval(11, 6, "7")
    private val I_9 = Interval(2, 1, "9")
    private val I_11 = Interval(5, 3, "11")
    private val I_13 = Interval(9, 5, "13")

    val builtInQualities: List<ChordQualitySpec> = listOf(
        ChordQualitySpec("MAJOR", BuiltInChordQuality.MAJOR, "", listOf(I_1, I_3), listOf(I_5), listOf("M", "maj")),
        ChordQualitySpec("MINOR", BuiltInChordQuality.MINOR, "m", listOf(I_1, I_B3), listOf(I_5), listOf("min", "-")),
        ChordQualitySpec("POWER", BuiltInChordQuality.POWER, "5", listOf(I_1, I_5), emptyList(), listOf("no3")),
        ChordQualitySpec("SUS2", BuiltInChordQuality.SUS2, "sus2", listOf(I_1, I_2, I_5)),
        ChordQualitySpec("SUS4", BuiltInChordQuality.SUS4, "sus4", listOf(I_1, I_4, I_5), emptyList(), listOf("sus")),
        ChordQualitySpec("DIM", BuiltInChordQuality.DIM, "dim", listOf(I_1, I_B3, I_B5), emptyList(), listOf("°")),
        ChordQualitySpec("AUG", BuiltInChordQuality.AUG, "aug", listOf(I_1, I_3, I_SHARP5), emptyList(), listOf("+")),
        ChordQualitySpec("AUG_MAJ7", BuiltInChordQuality.AUG_MAJ7, "augMaj7", listOf(I_1, I_3, I_SHARP5, I_7), emptyList(), listOf("+maj7", "maj7#5")),
        ChordQualitySpec("SIX", BuiltInChordQuality.SIX, "6", listOf(I_1, I_3, I_6), listOf(I_5), listOf("maj6", "M6")),
        ChordQualitySpec("MINOR_SIX", BuiltInChordQuality.MINOR_SIX, "m6", listOf(I_1, I_B3, I_6), listOf(I_5), listOf("min6", "-6")),
        ChordQualitySpec("DOM7", BuiltInChordQuality.DOM7, "7", listOf(I_1, I_3, I_B7), listOf(I_5)),
        ChordQualitySpec("MAJ7", BuiltInChordQuality.MAJ7, "maj7", listOf(I_1, I_3, I_7), listOf(I_5), listOf("M7", "Δ7")),
        ChordQualitySpec("MIN7", BuiltInChordQuality.MIN7, "m7", listOf(I_1, I_B3, I_B7), listOf(I_5), listOf("min7", "-7")),
        ChordQualitySpec("MIN_MAJ7", BuiltInChordQuality.MIN_MAJ7, "mMaj7", listOf(I_1, I_B3, I_7), listOf(I_5), listOf("m(maj7)", "mM7", "mΔ7")),
        ChordQualitySpec("HALF_DIM7", BuiltInChordQuality.HALF_DIM7, "m7b5", listOf(I_1, I_B3, I_B5, I_B7), emptyList(), listOf("ø", "ø7", "-7b5", "m7(b5)", "m7-5", "min7b5")),
        ChordQualitySpec("DIM7", BuiltInChordQuality.DIM7, "dim7", listOf(I_1, I_B3, I_B5, I_BB7), emptyList(), listOf("°7")),
        ChordQualitySpec("ADD9", BuiltInChordQuality.ADD9, "add9", listOf(I_1, I_3, I_9), listOf(I_5), listOf("add2", "(add9)", "(add2)")),
        ChordQualitySpec("DOM9", BuiltInChordQuality.DOM9, "9", listOf(I_1, I_3, I_B7, I_9), listOf(I_5)),
        ChordQualitySpec("MAJ9", BuiltInChordQuality.MAJ9, "maj9", listOf(I_1, I_3, I_7, I_9), listOf(I_5), listOf("M9", "Δ9")),
        ChordQualitySpec("MIN9", BuiltInChordQuality.MIN9, "m9", listOf(I_1, I_B3, I_B7, I_9), listOf(I_5), listOf("min9", "-9")),
        ChordQualitySpec("SEVEN_SUS4", BuiltInChordQuality.SEVEN_SUS4, "7sus4", listOf(I_1, I_4, I_B7), listOf(I_5), listOf("7sus", "sus7")),
        ChordQualitySpec("DOM13", BuiltInChordQuality.DOM13, "13", listOf(I_1, I_3, I_B7, I_13), listOf(I_5, I_9)),
        // The third, seventh and named extension identify an extended voicing on guitar.
        // Inner extensions and the perfect fifth may be left out when the fingering is tight.
        ChordQualitySpec("DOM11", BuiltInChordQuality.DOM11, "11", listOf(I_1, I_3, I_B7, I_11), listOf(I_5, I_9), listOf("dom11")),
        ChordQualitySpec("MAJ11", BuiltInChordQuality.MAJ11, "maj11", listOf(I_1, I_3, I_7, I_11), listOf(I_5, I_9), listOf("M11", "Δ11")),
        ChordQualitySpec("MIN11", BuiltInChordQuality.MIN11, "m11", listOf(I_1, I_B3, I_B7, I_11), listOf(I_5, I_9), listOf("min11", "-11")),
        ChordQualitySpec("MAJ13", BuiltInChordQuality.MAJ13, "maj13", listOf(I_1, I_3, I_7, I_13), listOf(I_5, I_9), listOf("M13", "Δ13")),
        ChordQualitySpec("MIN13", BuiltInChordQuality.MIN13, "m13", listOf(I_1, I_B3, I_B7, I_13), listOf(I_5, I_9, I_11), listOf("min13", "-13")),
        ChordQualitySpec("SIX_NINE", BuiltInChordQuality.SIX_NINE, "6/9", listOf(I_1, I_3, I_6, I_9), listOf(I_5), listOf("69", "6add9", "M6/9", "maj6/9")),
        ChordQualitySpec("MIN_SIX_NINE", BuiltInChordQuality.MIN_SIX_NINE, "m6/9", listOf(I_1, I_B3, I_6, I_9), listOf(I_5), listOf("m69", "min6/9", "m6add9", "-6/9")),
        ChordQualitySpec("MIN_ADD9", BuiltInChordQuality.MIN_ADD9, "madd9", listOf(I_1, I_B3, I_9), listOf(I_5), listOf("madd2", "m(add9)", "m(add2)", "minadd9")),
        ChordQualitySpec("ADD11", BuiltInChordQuality.ADD11, "add11", listOf(I_1, I_3, I_11), listOf(I_5), listOf("add4", "(add11)", "(add4)")),
        ChordQualitySpec("MIN_ADD11", BuiltInChordQuality.MIN_ADD11, "madd11", listOf(I_1, I_B3, I_11), listOf(I_5), listOf("madd4", "m(add11)", "m(add4)", "minadd11")),
        ChordQualitySpec("SEVEN_SUS2", BuiltInChordQuality.SEVEN_SUS2, "7sus2", listOf(I_1, I_2, I_B7), listOf(I_5)),
        ChordQualitySpec("NINE_SUS4", BuiltInChordQuality.NINE_SUS4, "9sus4", listOf(I_1, I_4, I_B7, I_9), listOf(I_5), listOf("9sus")),
        ChordQualitySpec("THIRTEEN_SUS4", BuiltInChordQuality.THIRTEEN_SUS4, "13sus4", listOf(I_1, I_4, I_B7, I_13), listOf(I_5, I_9), listOf("13sus")),
        ChordQualitySpec("AUG7", BuiltInChordQuality.AUG7, "7#5", listOf(I_1, I_3, I_SHARP5, I_B7), aliases = listOf("aug7", "+7", "7+5", "7(#5)"))
    )

    private val customQualities = CopyOnWriteArrayList<ChordQualitySpec>()

    fun all(): List<ChordQualitySpec> = builtInQualities + customQualities

    fun get(builtIn: BuiltInChordQuality): ChordQualitySpec =
        builtInQualities.first { it.builtIn == builtIn }

    fun findById(id: String): ChordQualitySpec? =
        all().firstOrNull { it.id == id }

    fun registerCustom(spec: ChordQualitySpec) {
        val normalized = spec.copy(
            isCustom = true,
            requiredIntervals = if (spec.requiredIntervals.any { it.semitones.mod(12) == 0 }) {
                spec.requiredIntervals
            } else {
                listOf(I_1) + spec.requiredIntervals
            }
        )
        customQualities.removeAll { it.id == normalized.id }
        customQualities.add(normalized)
    }

    fun unregisterCustom(id: String) {
        customQualities.removeAll { it.id == id }
    }

    fun clearCustom() {
        customQualities.clear()
    }

    fun findBySuffixOrAlias(rawSuffix: String, custom: List<ChordQualitySpec>? = null): ChordQualitySpec? {
        if (rawSuffix.isEmpty()) return get(BuiltInChordQuality.MAJOR)
        val userQualities = custom ?: customQualities
        val qualities = builtInQualities + userQualities
        fun registered(suffix: String): ChordQualitySpec? {
            // Older libraries can define a suffix which has since become a built-in extension.
            userQualities.firstOrNull { it.suffix == suffix || suffix in it.aliases }?.let { return it }
            // M11 and m11, like M7 and m7, must be distinguished before folding case.
            return qualities.firstOrNull { it.suffix == suffix || suffix in it.aliases }
                ?: if (suffix.length > 1) qualities.firstOrNull { q ->
                    q.suffix.equals(suffix, ignoreCase = true) || q.aliases.any { it.equals(suffix, ignoreCase = true) }
                } else null
        }
        return registered(rawSuffix) ?: ChordModifiers.resolve(rawSuffix, ::registered)
    }
}

object ScaleModeRegistry {

    private data class DegreeFormula(
        val semitones: Int,
        val diatonicSteps: Int,
        val roman: String,
        val triad: BuiltInChordQuality,
        val seventh: BuiltInChordQuality,
        val function: HarmonicFunction
    )

    private val MODE_FORMULAS: Map<ScaleMode, List<DegreeFormula>> = mapOf(
        ScaleMode.MAJOR to listOf(
            DegreeFormula(0, 0, "I", BuiltInChordQuality.MAJOR, BuiltInChordQuality.MAJ7, HarmonicFunction.TONIC),
            DegreeFormula(2, 1, "ii", BuiltInChordQuality.MINOR, BuiltInChordQuality.MIN7, HarmonicFunction.SUBDOMINANT),
            DegreeFormula(4, 2, "iii", BuiltInChordQuality.MINOR, BuiltInChordQuality.MIN7, HarmonicFunction.TONIC),
            DegreeFormula(5, 3, "IV", BuiltInChordQuality.MAJOR, BuiltInChordQuality.MAJ7, HarmonicFunction.SUBDOMINANT),
            DegreeFormula(7, 4, "V", BuiltInChordQuality.MAJOR, BuiltInChordQuality.DOM7, HarmonicFunction.DOMINANT),
            DegreeFormula(9, 5, "vi", BuiltInChordQuality.MINOR, BuiltInChordQuality.MIN7, HarmonicFunction.TONIC),
            DegreeFormula(11, 6, "vii°", BuiltInChordQuality.DIM, BuiltInChordQuality.HALF_DIM7, HarmonicFunction.DOMINANT)
        ),
        ScaleMode.NATURAL_MINOR to listOf(
            DegreeFormula(0, 0, "i", BuiltInChordQuality.MINOR, BuiltInChordQuality.MIN7, HarmonicFunction.TONIC),
            DegreeFormula(2, 1, "ii°", BuiltInChordQuality.DIM, BuiltInChordQuality.HALF_DIM7, HarmonicFunction.SUBDOMINANT),
            DegreeFormula(3, 2, "bIII", BuiltInChordQuality.MAJOR, BuiltInChordQuality.MAJ7, HarmonicFunction.TONIC),
            DegreeFormula(5, 3, "iv", BuiltInChordQuality.MINOR, BuiltInChordQuality.MIN7, HarmonicFunction.SUBDOMINANT),
            DegreeFormula(7, 4, "v", BuiltInChordQuality.MINOR, BuiltInChordQuality.MIN7, HarmonicFunction.DOMINANT),
            DegreeFormula(8, 5, "bVI", BuiltInChordQuality.MAJOR, BuiltInChordQuality.MAJ7, HarmonicFunction.SUBDOMINANT),
            DegreeFormula(10, 6, "bVII", BuiltInChordQuality.MAJOR, BuiltInChordQuality.DOM7, HarmonicFunction.DOMINANT)
        ),
        ScaleMode.HARMONIC_MINOR to listOf(
            DegreeFormula(0, 0, "i", BuiltInChordQuality.MINOR, BuiltInChordQuality.MIN_MAJ7, HarmonicFunction.TONIC),
            DegreeFormula(2, 1, "ii°", BuiltInChordQuality.DIM, BuiltInChordQuality.HALF_DIM7, HarmonicFunction.SUBDOMINANT),
            DegreeFormula(3, 2, "bIII+", BuiltInChordQuality.AUG, BuiltInChordQuality.AUG_MAJ7, HarmonicFunction.TONIC),
            DegreeFormula(5, 3, "iv", BuiltInChordQuality.MINOR, BuiltInChordQuality.MIN7, HarmonicFunction.SUBDOMINANT),
            DegreeFormula(7, 4, "V", BuiltInChordQuality.MAJOR, BuiltInChordQuality.DOM7, HarmonicFunction.DOMINANT),
            DegreeFormula(8, 5, "bVI", BuiltInChordQuality.MAJOR, BuiltInChordQuality.MAJ7, HarmonicFunction.SUBDOMINANT),
            DegreeFormula(11, 6, "vii°7", BuiltInChordQuality.DIM, BuiltInChordQuality.DIM7, HarmonicFunction.DOMINANT)
        ),
        ScaleMode.DORIAN to listOf(
            DegreeFormula(0, 0, "i", BuiltInChordQuality.MINOR, BuiltInChordQuality.MIN7, HarmonicFunction.TONIC),
            DegreeFormula(2, 1, "ii", BuiltInChordQuality.MINOR, BuiltInChordQuality.MIN7, HarmonicFunction.SUBDOMINANT),
            DegreeFormula(3, 2, "bIII", BuiltInChordQuality.MAJOR, BuiltInChordQuality.MAJ7, HarmonicFunction.TONIC),
            DegreeFormula(5, 3, "IV", BuiltInChordQuality.MAJOR, BuiltInChordQuality.DOM7, HarmonicFunction.SUBDOMINANT),
            DegreeFormula(7, 4, "v", BuiltInChordQuality.MINOR, BuiltInChordQuality.MIN7, HarmonicFunction.DOMINANT),
            DegreeFormula(9, 5, "vi°", BuiltInChordQuality.DIM, BuiltInChordQuality.HALF_DIM7, HarmonicFunction.SUBDOMINANT),
            DegreeFormula(10, 6, "bVII", BuiltInChordQuality.MAJOR, BuiltInChordQuality.MAJ7, HarmonicFunction.DOMINANT)
        ),
        ScaleMode.MIXOLYDIAN to listOf(
            DegreeFormula(0, 0, "I", BuiltInChordQuality.MAJOR, BuiltInChordQuality.DOM7, HarmonicFunction.TONIC),
            DegreeFormula(2, 1, "ii", BuiltInChordQuality.MINOR, BuiltInChordQuality.MIN7, HarmonicFunction.SUBDOMINANT),
            DegreeFormula(4, 2, "iii°", BuiltInChordQuality.DIM, BuiltInChordQuality.HALF_DIM7, HarmonicFunction.TONIC),
            DegreeFormula(5, 3, "IV", BuiltInChordQuality.MAJOR, BuiltInChordQuality.MAJ7, HarmonicFunction.SUBDOMINANT),
            DegreeFormula(7, 4, "v", BuiltInChordQuality.MINOR, BuiltInChordQuality.MIN7, HarmonicFunction.DOMINANT),
            DegreeFormula(9, 5, "vi", BuiltInChordQuality.MINOR, BuiltInChordQuality.MIN7, HarmonicFunction.TONIC),
            DegreeFormula(10, 6, "bVII", BuiltInChordQuality.MAJOR, BuiltInChordQuality.MAJ7, HarmonicFunction.SUBDOMINANT)
        )
    )

    private val MAJOR_PENTATONIC_INTERVALS = listOf(0, 2, 4, 7, 9)
    private val MINOR_PENTATONIC_INTERVALS = listOf(0, 3, 5, 7, 10)
    private val BLUES_INTERVALS = listOf(0, 3, 5, 6, 7, 10)

    private val customScales = CopyOnWriteArrayList<CustomScaleSpec>()

    fun allCustomScales(): List<CustomScaleSpec> = customScales.toList()

    fun registerCustomScale(spec: CustomScaleSpec) {
        customScales.removeAll { it.id == spec.id }
        customScales.add(spec)
    }

    fun unregisterCustomScale(id: String) {
        customScales.removeAll { it.id == id }
    }

    fun clearCustomScales() {
        customScales.clear()
    }

    fun buildDiatonicChords(keyRoot: NoteSpelling, mode: ScaleMode): List<ScaleDegreeChord> {
        val degrees = MODE_FORMULAS.getValue(mode)
        return degrees.mapIndexed { index, df ->
            val degreeRoot = PitchSpelling.transpose(keyRoot, df.semitones, df.diatonicSteps)
            ScaleDegreeChord(
                degreeIndex = index,
                romanNumeral = df.roman,
                triad = ChordSpec(degreeRoot, ChordQualityRegistry.get(df.triad)),
                seventh = ChordSpec(degreeRoot, ChordQualityRegistry.get(df.seventh)),
                function = df.function
            )
        }
    }

    fun scaleNotes(keyRoot: NoteSpelling, mode: ScaleMode): List<NoteSpelling> {
        return MODE_FORMULAS.getValue(mode).map { df ->
            PitchSpelling.transpose(keyRoot, df.semitones, df.diatonicSteps)
        }
    }

    fun scalePitchClasses(
        keyRoot: NoteSpelling,
        mode: ScaleMode,
        overlay: OverlayScale = OverlayScale.KEY_MODE,
        customScale: CustomScaleSpec? = null
    ): Set<PitchClass> {
        val rootPc = keyRoot.pitchClass
        return when (overlay) {
            OverlayScale.NONE -> emptySet()
            OverlayScale.KEY_MODE -> MODE_FORMULAS.getValue(mode).mapTo(linkedSetOf()) { rootPc + it.semitones }
            OverlayScale.MAJOR_PENTATONIC -> MAJOR_PENTATONIC_INTERVALS.mapTo(linkedSetOf()) { rootPc + it }
            OverlayScale.MINOR_PENTATONIC -> MINOR_PENTATONIC_INTERVALS.mapTo(linkedSetOf()) { rootPc + it }
            OverlayScale.BLUES -> BLUES_INTERVALS.mapTo(linkedSetOf()) { rootPc + it }
            OverlayScale.CUSTOM -> (customScale?.intervals ?: emptyList()).mapTo(linkedSetOf()) { rootPc + it.semitones }
        }
    }
}

object TuningCatalog {
    val builtInTunings: List<Tuning> = listOf(
        Tuning("standard", TuningPresetId.STANDARD, null, listOf(40, 45, 50, 55, 59, 64)),
        Tuning("drop_d", TuningPresetId.DROP_D, null, listOf(38, 45, 50, 55, 59, 64)),
        Tuning("open_g", TuningPresetId.OPEN_G, null, listOf(38, 43, 50, 55, 59, 62)),
        Tuning("dadgad", TuningPresetId.DADGAD, null, listOf(38, 45, 50, 55, 57, 62)),
        Tuning("half_step_down", TuningPresetId.HALF_STEP_DOWN, null, listOf(39, 44, 49, 54, 58, 63))
    )

    private val customTunings = CopyOnWriteArrayList<Tuning>()

    fun all(): List<Tuning> = builtInTunings + customTunings

    fun get(presetId: TuningPresetId): Tuning = builtInTunings.first { it.presetId == presetId }

    fun findById(id: String): Tuning? = all().firstOrNull { it.id == id }

    fun registerCustom(tuning: Tuning) {
        customTunings.removeAll { it.id == tuning.id }
        customTunings.add(tuning.copy(presetId = null))
    }

    fun unregisterCustom(id: String) {
        customTunings.removeAll { it.id == id }
    }

    fun clearCustom() {
        customTunings.clear()
    }
}

object PresetCatalog {

    val progressionRomanFormulas: Map<ProgressionPresetId, List<String>> = mapOf(
        ProgressionPresetId.POP_AXIS to listOf("I", "V", "vi", "IV"),
        ProgressionPresetId.CANON to listOf("I", "V", "vi", "iii", "IV", "I", "IV", "V"),
        ProgressionPresetId.FIFTIES_DOOWOP to listOf("I", "vi", "IV", "V"),
        ProgressionPresetId.JAZZ_II_V_I to listOf("ii7", "V7", "Imaj7"),
        ProgressionPresetId.MINOR_II_V_I to listOf("ii°7", "V7", "i7"),
        ProgressionPresetId.CITY_POP to listOf("IVmaj7", "V7", "iii7", "vi7"),
        ProgressionPresetId.BLUES_12_BAR to listOf(
            "I7", "I7", "I7", "I7",
            "IV7", "IV7", "I7", "I7",
            "V7", "IV7", "I7", "V7"
        ),
        ProgressionPresetId.ANDALUSIAN to listOf("i", "bVII", "bVI", "V"),
        ProgressionPresetId.VI_IV_I_V to listOf("vi", "IV", "I", "V"),
        ProgressionPresetId.ROYAL_ROAD to listOf("IVmaj7", "V7", "iii7", "vi", "ii7", "V7", "Imaj7")
    )

    val builtInRhythmPatterns: List<RhythmPattern> = listOf(
        RhythmPattern(
            id = "folk_strum",
            presetId = RhythmPatternId.FOLK_STRUM,
            stepsPerBar = 8,
            steps = listOf(
                RhythmStep(0, BeatActionType.STRUM_DOWN, velocity = 0.95f),
                RhythmStep(1, BeatActionType.REST),
                RhythmStep(2, BeatActionType.STRUM_DOWN, velocity = 0.85f),
                RhythmStep(3, BeatActionType.STRUM_UP, velocity = 0.72f),
                RhythmStep(4, BeatActionType.REST),
                RhythmStep(5, BeatActionType.STRUM_UP, velocity = 0.75f),
                RhythmStep(6, BeatActionType.STRUM_DOWN, velocity = 0.88f),
                RhythmStep(7, BeatActionType.STRUM_UP, velocity = 0.72f)
            )
        ),
        RhythmPattern(
            id = "ballad_strum",
            presetId = RhythmPatternId.BALLAD_STRUM,
            stepsPerBar = 8,
            steps = listOf(
                RhythmStep(0, BeatActionType.STRUM_DOWN, velocity = 0.92f),
                RhythmStep(1, BeatActionType.REST),
                RhythmStep(2, BeatActionType.REST),
                RhythmStep(3, BeatActionType.REST),
                RhythmStep(4, BeatActionType.STRUM_DOWN, velocity = 0.84f),
                RhythmStep(5, BeatActionType.STRUM_UP, velocity = 0.72f),
                RhythmStep(6, BeatActionType.STRUM_DOWN, velocity = 0.86f),
                RhythmStep(7, BeatActionType.STRUM_UP, velocity = 0.74f)
            )
        ),
        RhythmPattern(
            id = "arpeggio_53231323",
            presetId = RhythmPatternId.ARPEGGIO_53231323,
            stepsPerBar = 8,
            steps = listOf(
                RhythmStep(0, BeatActionType.ARPEGGIO_SINGLE, ArpeggioTarget.BASS, 0.92f),
                RhythmStep(1, BeatActionType.ARPEGGIO_SINGLE, ArpeggioTarget.TREBLE_LOW, 0.78f),
                RhythmStep(2, BeatActionType.ARPEGGIO_SINGLE, ArpeggioTarget.TREBLE_MID, 0.82f),
                RhythmStep(3, BeatActionType.ARPEGGIO_SINGLE, ArpeggioTarget.TREBLE_LOW, 0.76f),
                RhythmStep(4, BeatActionType.ARPEGGIO_SINGLE, ArpeggioTarget.TREBLE_HIGH, 0.88f),
                RhythmStep(5, BeatActionType.ARPEGGIO_SINGLE, ArpeggioTarget.TREBLE_LOW, 0.76f),
                RhythmStep(6, BeatActionType.ARPEGGIO_SINGLE, ArpeggioTarget.TREBLE_MID, 0.80f),
                RhythmStep(7, BeatActionType.ARPEGGIO_SINGLE, ArpeggioTarget.TREBLE_LOW, 0.75f)
            )
        ),
        RhythmPattern(
            id = "bossa_nova",
            presetId = RhythmPatternId.BOSSA_NOVA,
            stepsPerBar = 8,
            steps = listOf(
                RhythmStep(0, BeatActionType.PINCH_BASS_TREBLE, ArpeggioTarget.BASS, 0.92f),
                RhythmStep(1, BeatActionType.REST),
                RhythmStep(2, BeatActionType.PINCH_BASS_TREBLE, ArpeggioTarget.BASS, 0.82f),
                RhythmStep(3, BeatActionType.ARPEGGIO_SINGLE, ArpeggioTarget.ALT_BASS, 0.78f),
                RhythmStep(4, BeatActionType.REST),
                RhythmStep(5, BeatActionType.PINCH_BASS_TREBLE, ArpeggioTarget.BASS, 0.86f),
                RhythmStep(6, BeatActionType.REST),
                RhythmStep(7, BeatActionType.ARPEGGIO_SINGLE, ArpeggioTarget.ALT_BASS, 0.80f)
            )
        )
    )

    fun getRhythmPattern(id: RhythmPatternId): RhythmPattern =
        builtInRhythmPatterns.first { it.presetId == id }
}
