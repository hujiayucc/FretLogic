package com.hujiayucc.fretlogic.core.theory.model

import com.hujiayucc.fretlogic.core.theory.util.PitchSpelling
import kotlinx.serialization.Serializable

// --- 1. 音高、拼写与音程 ---

@Serializable
@JvmInline
value class PitchClass(val value: Int) {
    init {
        require(value in 0..11) { "PitchClass must be in 0..11, got $value" }
    }

    operator fun plus(semitones: Int): PitchClass = PitchClass((value + semitones).mod(12))

    operator fun minus(other: PitchClass): Int = (value - other.value).mod(12)

    companion object {
        fun of(semitones: Int): PitchClass = PitchClass(semitones.mod(12))
    }
}

@Serializable
enum class NoteLetter(val step: Int, val basePitch: Int) {
    C(0, 0), D(1, 2), E(2, 4), F(3, 5), G(4, 7), A(5, 9), B(6, 11)
}

/**
 * Note spelling preserving diatonic letter + accidental (-2=bb, -1=b, 0=natural, +1=#, +2=x).
 */
@Serializable
data class NoteSpelling(val letter: NoteLetter, val accidental: Int = 0) {
    val pitchClass: PitchClass get() = PitchClass((letter.basePitch + accidental).mod(12))

    fun displayName(): String {
        val acc = when (accidental) {
            -2 -> "bb"
            -1 -> "b"
            0 -> ""
            1 -> "#"
            2 -> "x"
            else -> if (accidental > 0) "#".repeat(accidental) else "b".repeat(-accidental)
        }
        return "${letter.name}$acc"
    }

    override fun toString(): String = displayName()
}

@Serializable
data class Interval(val semitones: Int, val diatonicSteps: Int, val label: String)

@Serializable
enum class ChordToneRole { ROOT, THIRD, FIFTH, SEVENTH, TENSION, BASS_OVERRIDE }

@Serializable
enum class BuiltInChordQuality {
    MAJOR, MINOR, POWER, SUS2, SUS4, DIM, AUG, AUG_MAJ7,
    SIX, MINOR_SIX, DOM7, MAJ7, MIN7, MIN_MAJ7, HALF_DIM7, DIM7,
    ADD9, DOM9, MAJ9, MIN9, SEVEN_SUS4, DOM13,
    DOM11, MAJ11, MIN11, MAJ13, MIN13, SIX_NINE, MIN_SIX_NINE,
    MIN_ADD9, ADD11, MIN_ADD11, SEVEN_SUS2, NINE_SUS4, THIRTEEN_SUS4, AUG7
}

@Serializable
data class ChordQualitySpec(
    val id: String,
    val builtIn: BuiltInChordQuality? = null,
    val suffix: String,
    val requiredIntervals: List<Interval>,
    val optionalIntervals: List<Interval> = emptyList(),
    val aliases: List<String> = emptyList(),
    val isCustom: Boolean = false
) {
    fun allIntervals(): List<Interval> = requiredIntervals + optionalIntervals
}

@Serializable
data class ChordSpec(
    val root: NoteSpelling,
    val quality: ChordQualitySpec,
    val bass: NoteSpelling? = null
) {
    fun transposedBySemitones(semitones: Int): ChordSpec {
        val distance = semitones.mod(12)
        if (distance == 0) return this
        return copy(
            root = PitchSpelling.canonicalMajorKeySpelling(root.pitchClass + distance),
            bass = bass?.let { PitchSpelling.canonicalMajorKeySpelling(it.pitchClass + distance) }
        )
    }

    fun displayName(): String = buildString {
        append(root.displayName())
        append(quality.suffix)
        if (bass != null && bass.pitchClass != root.pitchClass) {
            append("/").append(bass.displayName())
        }
    }

    fun requiredPitchClasses(): Set<PitchClass> =
        quality.requiredIntervals.mapTo(linkedSetOf()) { root.pitchClass + it.semitones }

    fun optionalPitchClasses(): Set<PitchClass> =
        quality.optionalIntervals.mapTo(linkedSetOf()) { root.pitchClass + it.semitones }

    fun allowedPitchClasses(): Set<PitchClass> = buildSet {
        addAll(requiredPitchClasses())
        addAll(optionalPitchClasses())
        bass?.let { add(it.pitchClass) }
    }
}

// --- 2. 调弦、指法与和弦图（支持自定义调弦与动态弦数扩展） ---

@Serializable
enum class TuningPresetId { STANDARD, DROP_D, OPEN_G, DADGAD, HALF_STEP_DOWN }

@Serializable
data class Tuning(
    val id: String,
    val presetId: TuningPresetId? = null,
    val customName: String? = null,
    val openMidiNotes: List<Int>
) {
    init {
        require(openMidiNotes.isNotEmpty()) { "Tuning must have at least 1 string" }
        require(openMidiNotes.all { it in 12..108 }) { "MIDI notes must be in 12..108" }
    }

    val stringCount: Int get() = openMidiNotes.size
}

@Serializable
enum class Finger(val code: String) {
    THUMB("T"), INDEX("1"), MIDDLE("2"), RING("3"), PINKY("4")
}

@Serializable
enum class VoicingTag {
    OPEN, BARRE, C_SHAPE, A_SHAPE, G_SHAPE, E_SHAPE, D_SHAPE, THUMB_BASS
}

@Serializable
enum class DegradationReason { OMITTED_FIFTH, EXTENDED_FRET_SPAN }

@Serializable
data class StringState(
    val stringIndex: Int,
    val absoluteFret: Int?,
    val finger: Finger? = null,
    val midiNote: Int? = null,
    val role: ChordToneRole? = null
) {
    fun displayFret(capo: Int): Int? = absoluteFret?.let { (it - capo).coerceAtLeast(0) }
}

@Serializable
data class Barre(
    val absoluteFret: Int,
    val fromString: Int,
    val toString: Int,
    val finger: Finger
) {
    init {
        require(fromString in 0 until toString) {
            "Barre requires 0 <= fromString < toString, got $fromString..$toString"
        }
    }
}

@Serializable
data class ChordVoicing(
    val chord: ChordSpec,
    val tuning: Tuning,
    val capo: Int,
    val baseDisplayFret: Int,
    val fretRowCount: Int,
    val strings: List<StringState>,
    val barres: List<Barre>,
    val playabilityScore: Float,
    val degradationReasons: Set<DegradationReason> = emptySet(),
    val tags: Set<VoicingTag> = emptySet()
)

// --- 3. 调式、和声关系与反查（全纯枚举，零自然语言硬编码） ---

@Serializable
enum class ScaleMode { MAJOR, NATURAL_MINOR, HARMONIC_MINOR, DORIAN, MIXOLYDIAN }

@Serializable
enum class OverlayScale { NONE, KEY_MODE, MAJOR_PENTATONIC, MINOR_PENTATONIC, BLUES, CUSTOM }

@Serializable
data class CustomScaleSpec(
    val id: String,
    val name: String,
    val intervals: List<Interval>
)

@Serializable
enum class HarmonicFunction(val code: String) {
    TONIC("T"), SUBDOMINANT("SD"), DOMINANT("D")
}

data class ScaleDegreeChord(
    val degreeIndex: Int,
    val romanNumeral: String,
    val triad: ChordSpec,
    val seventh: ChordSpec,
    val function: HarmonicFunction
)

enum class HarmonicRelationCategory { NEXT_COMMON, SECONDARY_DOMINANT, MODAL_BORROW, TRITONE_SUB }

data class HarmonicRelationItem(
    val category: HarmonicRelationCategory,
    val relationFormula: String,
    val targetChord: ChordSpec,
    val commonTonePitchClasses: Set<PitchClass>,
    val sourceMode: ScaleMode? = null
)

enum class EnharmonicModulationType { NONE, PARALLEL_ENHARMONIC_KEY, DIM7_SYMMETRIC, GER_AUG6_DOM7 }

data class PivotChordMatch(
    val chord: ChordSpec,
    val sourceRoman: String,
    val targetRoman: String
)

data class ModulationAnalysis(
    val fromKeyRoot: NoteSpelling,
    val fromMode: ScaleMode,
    val toKeyRoot: NoteSpelling,
    val toMode: ScaleMode,
    val pivotChords: List<PivotChordMatch>,
    val dominantBridgeChord: ChordSpec,
    val enharmonicType: EnharmonicModulationType,
    val sharedPitchClassesCount: Int
)

@Serializable
enum class VoiceLeadingProfile { GUITAR_ERGONOMICS, STRICT_HARMONY }

data class VoiceLeadingStepReport(
    val barIndex: Int,
    val fretDelta: Float,
    val parallelFifthsOrOctaves: Int,
    val leadingToneResolved: Boolean,
    val commonToneCount: Int
)

data class VoiceLeadingResult(
    val voicings: List<ChordVoicing>,
    val stepReports: List<VoiceLeadingStepReport>,
    val totalCost: Float
)

data class ReverseChordMatch(
    val chord: ChordSpec,
    val matchScore: Float,
    val isSlashInversion: Boolean,
    val missingOptionalRoles: Set<ChordToneRole>
)

data class ReverseChordSearchResult(
    val matches: List<ReverseChordMatch>,
    val soundingSpellings: List<NoteSpelling>,
    val intervalsFromBass: List<String>
)

// --- 4. 跨调、Capo 与六线谱进行 ---

data class CapoSuggestion(
    val capoFret: Int,
    val shapeKeyRoot: NoteSpelling,
    val mode: ScaleMode,
    val barreCount: Int,
    val openChordCount: Int,
    val averageScore: Float,
    val mappedChords: List<ChordSpec>,
    val capoScore: Float
)

@Serializable
enum class BeatActionType {
    STRUM_DOWN, STRUM_UP, CHUCK_MUTE, ARPEGGIO_SINGLE, PINCH_BASS_TREBLE, REST
}

@Serializable
enum class ArpeggioTarget {
    BASS,
    ALT_BASS,
    TREBLE_LOW,
    TREBLE_MID,
    TREBLE_HIGH
}

@Serializable
enum class RhythmPatternId { FOLK_STRUM, BALLAD_STRUM, ARPEGGIO_53231323, BOSSA_NOVA }

@Serializable
enum class ProgressionPresetId {
    POP_AXIS, CANON, FIFTIES_DOOWOP, JAZZ_II_V_I, MINOR_II_V_I,
    CITY_POP, BLUES_12_BAR, ANDALUSIAN, VI_IV_I_V, ROYAL_ROAD
}

@Serializable
data class RhythmStep(
    val stepIndex: Int,
    val action: BeatActionType,
    val arpeggioTarget: ArpeggioTarget? = null,
    val velocity: Float = 0.85f
)

@Serializable
data class RhythmPattern(
    val id: String,
    val presetId: RhythmPatternId? = null,
    val customName: String? = null,
    val beatsPerBar: Int = 4,
    val beatUnit: Int = 4,
    val stepsPerBar: Int,
    val steps: List<RhythmStep>
)

@Serializable
data class ProgressionBar(
    val id: String,
    val chord: ChordSpec,
    val durationBeats: Int = 4,
    val romanHint: String? = null,
    val customVoicing: ChordVoicing? = null,
    @Serializable(with = InstrumentListSerializer::class)
    val instruments: List<InstrumentId> = emptyList()
)

@Serializable
data class Progression(
    val schemaVersion: Int = 1,
    val id: String,
    val presetId: ProgressionPresetId? = null,
    val customName: String? = null,
    val bars: List<ProgressionBar>
)

data class PlaybackTick(
    val barIndex: Int,
    val stepIndex: Int,
    val activeStrings: Set<Int>,
    val isCountIn: Boolean = false,
    val practiceRound: Int = 0,
    val practiceBpm: Int = 0
)

// --- 5. 性能模式与跨设备备份导入导出契约 ---

@Serializable
enum class PerformanceMode { AUTO, HIGH_QUALITY, POWER_SAVER }

@Serializable
data class FretLogicBackupPayload(
    val schemaVersion: Int = 1,
    val exportedAtEpochMs: Long,
    val favoriteChords: List<String> = emptyList(),
    val customTunings: List<Tuning> = emptyList(),
    val customChordQualities: List<ChordQualitySpec> = emptyList(),
    val customScales: List<CustomScaleSpec> = emptyList(),
    val customProgressions: List<Progression> = emptyList()
)
