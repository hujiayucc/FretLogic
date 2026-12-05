package com.hujiayucc.fretlogic.core.theory

import com.hujiayucc.fretlogic.core.theory.codec.BackupValidationError
import com.hujiayucc.fretlogic.core.theory.codec.BackupValidationException
import com.hujiayucc.fretlogic.core.theory.codec.FretLogicBackupCodec
import com.hujiayucc.fretlogic.core.theory.codec.JsonProgressionCodec
import com.hujiayucc.fretlogic.core.theory.codec.RomanOrChordTextProgressionCodec
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.engine.HarmonicRelationEngine
import com.hujiayucc.fretlogic.core.theory.engine.ModulationAnalyzer
import com.hujiayucc.fretlogic.core.theory.model.BuiltInChordQuality
import com.hujiayucc.fretlogic.core.theory.model.ChordQualitySpec
import com.hujiayucc.fretlogic.core.theory.model.CustomScaleSpec
import com.hujiayucc.fretlogic.core.theory.model.EnharmonicModulationType
import com.hujiayucc.fretlogic.core.theory.model.FretLogicBackupPayload
import com.hujiayucc.fretlogic.core.theory.model.HarmonicFunction
import com.hujiayucc.fretlogic.core.theory.model.HarmonicRelationCategory
import com.hujiayucc.fretlogic.core.theory.model.Interval
import com.hujiayucc.fretlogic.core.theory.model.NoteLetter
import com.hujiayucc.fretlogic.core.theory.model.NoteSpelling
import com.hujiayucc.fretlogic.core.theory.model.PitchClass
import com.hujiayucc.fretlogic.core.theory.model.Progression
import com.hujiayucc.fretlogic.core.theory.model.ProgressionPresetId
import com.hujiayucc.fretlogic.core.theory.model.RhythmPatternId
import com.hujiayucc.fretlogic.core.theory.model.ScaleMode
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import com.hujiayucc.fretlogic.core.theory.registry.ChordQualityRegistry
import com.hujiayucc.fretlogic.core.theory.registry.PresetCatalog
import com.hujiayucc.fretlogic.core.theory.registry.ScaleModeRegistry
import com.hujiayucc.fretlogic.core.theory.util.PitchSpelling
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class TheoryRegistryAndHarmonyTest {

    @Test
    fun diatonicSpellingPreventsEnharmonicErrors() {
        val fMajorNotes = ScaleModeRegistry.scaleNotes(NoteSpelling(NoteLetter.F, 0), ScaleMode.MAJOR)
        assertEquals(listOf("F", "G", "A", "Bb", "C", "D", "E"), fMajorNotes.map { it.displayName() })

        val dim7Chord = ChordParser.parse("Cdim7")!!
        val dim7Tones = dim7Chord.quality.requiredIntervals.map {
            PitchSpelling.transposeByInterval(dim7Chord.root, it).displayName()
        }
        assertEquals(listOf("C", "Eb", "Gb", "Bbb"), dim7Tones)
    }

    @Test
    fun builtInChordQualitiesAndAliasesParseCorrectly() {
        assertEquals(BuiltInChordQuality.entries.toList(), ChordQualityRegistry.builtInQualities.map { it.builtIn })

        val cases = listOf(
            "C" to BuiltInChordQuality.MAJOR,
            "CM" to BuiltInChordQuality.MAJOR,
            "Cmaj" to BuiltInChordQuality.MAJOR,
            "Am" to BuiltInChordQuality.MINOR,
            "Amin" to BuiltInChordQuality.MINOR,
            "A-" to BuiltInChordQuality.MINOR,
            "E5" to BuiltInChordQuality.POWER,
            "Dsus2" to BuiltInChordQuality.SUS2,
            "Gsus4" to BuiltInChordQuality.SUS4,
            "Gsus" to BuiltInChordQuality.SUS4,
            "Bdim" to BuiltInChordQuality.DIM,
            "B°" to BuiltInChordQuality.DIM,
            "Caug" to BuiltInChordQuality.AUG,
            "C+" to BuiltInChordQuality.AUG,
            "CaugMaj7" to BuiltInChordQuality.AUG_MAJ7,
            "C+maj7" to BuiltInChordQuality.AUG_MAJ7,
            "G6" to BuiltInChordQuality.SIX,
            "Am6" to BuiltInChordQuality.MINOR_SIX,
            "G7" to BuiltInChordQuality.DOM7,
            "Cmaj7" to BuiltInChordQuality.MAJ7,
            "CΔ7" to BuiltInChordQuality.MAJ7,
            "Dm7" to BuiltInChordQuality.MIN7,
            "D-7" to BuiltInChordQuality.MIN7,
            "AmMaj7" to BuiltInChordQuality.MIN_MAJ7,
            "Am(maj7)" to BuiltInChordQuality.MIN_MAJ7,
            "F#m7b5" to BuiltInChordQuality.HALF_DIM7,
            "F#ø7" to BuiltInChordQuality.HALF_DIM7,
            "Bdim7" to BuiltInChordQuality.DIM7,
            "B°7" to BuiltInChordQuality.DIM7,
            "Cadd9" to BuiltInChordQuality.ADD9,
            "Cadd2" to BuiltInChordQuality.ADD9,
            "G9" to BuiltInChordQuality.DOM9,
            "Fmaj9" to BuiltInChordQuality.MAJ9,
            "Em9" to BuiltInChordQuality.MIN9,
            "D7sus4" to BuiltInChordQuality.SEVEN_SUS4,
            "G13" to BuiltInChordQuality.DOM13
        )
        cases.forEach { (text, expectedQuality) ->
            val parsed = ChordParser.parse(text)
            assertNotNull(parsed, "Failed to parse '$text'")
            assertEquals(expectedQuality, parsed.quality.builtIn, "Mismatch for '$text'")
        }

        for (quality in ChordQualityRegistry.builtInQualities) {
            for (root in listOf("C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B")) {
                for (suffix in quality.aliases + quality.suffix) {
                    val name = root + suffix
                    assertEquals(quality, ChordParser.parse(name)?.quality, name)
                }
            }
        }
        val legacy = ChordQualitySpec("my_m11", suffix = "m11", requiredIntervals = listOf(Interval(0, 0, "1")), isCustom = true)
        assertEquals(legacy, ChordParser.parse("F#m11", listOf(legacy))?.quality)
        val slash = ChordParser.parse("D/F#")!!
        assertEquals("D/F#", slash.displayName())
        assertEquals(PitchClass(6), slash.bass!!.pitchClass)
    }

    @Test
    fun fiveModesDiatonicChordsMatchSpec() {
        val cRoot = NoteSpelling(NoteLetter.C, 0)
        val major = ScaleModeRegistry.buildDiatonicChords(cRoot, ScaleMode.MAJOR)
        assertEquals(listOf("I", "ii", "iii", "IV", "V", "vi", "vii°"), major.map { it.romanNumeral })
        assertEquals(HarmonicFunction.DOMINANT, major[4].function)
        assertEquals("G7", major[4].seventh.displayName())
        assertEquals("Bm7b5", major[6].seventh.displayName())

        val aRoot = NoteSpelling(NoteLetter.A, 0)
        val harmonicMinor = ScaleModeRegistry.buildDiatonicChords(aRoot, ScaleMode.HARMONIC_MINOR)
        assertEquals("AmMaj7", harmonicMinor[0].seventh.displayName())
        assertEquals("CaugMaj7", harmonicMinor[2].seventh.displayName())
        assertEquals("E7", harmonicMinor[4].seventh.displayName())
        assertEquals("G#dim7", harmonicMinor[6].seventh.displayName())

        val dRoot = NoteSpelling(NoteLetter.D, 0)
        val dorian = ScaleModeRegistry.buildDiatonicChords(dRoot, ScaleMode.DORIAN)
        assertEquals("G7", dorian[3].seventh.displayName())
        assertEquals("Bm7b5", dorian[5].seventh.displayName())

        val gRoot = NoteSpelling(NoteLetter.G, 0)
        val mixolydian = ScaleModeRegistry.buildDiatonicChords(gRoot, ScaleMode.MIXOLYDIAN)
        assertEquals("G7", mixolydian[0].seventh.displayName())
        assertEquals("Fmaj7", mixolydian[6].seventh.displayName())
    }

    @Test
    fun harmonicRelationsAndModulationAnalyzer() {
        val cRoot = NoteSpelling(NoteLetter.C, 0)
        val gRoot = NoteSpelling(NoteLetter.G, 0)
        val cMajor = ScaleModeRegistry.buildDiatonicChords(cRoot, ScaleMode.MAJOR)

        val rels = HarmonicRelationEngine.analyze(cMajor[4], cRoot, ScaleMode.MAJOR, useSeventhChords = true)
        assertTrue(rels.any { it.category == HarmonicRelationCategory.SECONDARY_DOMINANT && it.relationFormula == "V/vi" && it.targetChord.displayName() == "E7" })
        assertTrue(rels.any { it.category == HarmonicRelationCategory.MODAL_BORROW && it.targetChord.displayName() == "Fm7" })
        assertTrue(rels.any { it.category == HarmonicRelationCategory.TRITONE_SUB && it.targetChord.displayName() == "Db7" })

        val cToG = ModulationAnalyzer.analyze(cRoot, ScaleMode.MAJOR, gRoot, ScaleMode.MAJOR)
        val pivotNames = cToG.pivotChords.map { "${it.chord.displayName()}(${it.sourceRoman}=${it.targetRoman})" }.toSet()
        assertEquals(
            setOf("C(I=IV)", "Em(iii=vi)", "G(V=I)", "Am(vi=ii)",
                "Cmaj7(I=IV)", "Em7(iii=vi)", "Am7(vi=ii)"),
            pivotNames
        )
        assertEquals("D7", cToG.dominantBridgeChord.displayName())

        val fSharp = NoteSpelling(NoteLetter.F, 1)
        val gFlat = NoteSpelling(NoteLetter.G, -1)
        val enhParallel = ModulationAnalyzer.analyze(fSharp, ScaleMode.MAJOR, gFlat, ScaleMode.MAJOR)
        assertEquals(EnharmonicModulationType.PARALLEL_ENHARMONIC_KEY, enhParallel.enharmonicType)

        val cToFSharp = ModulationAnalyzer.analyze(cRoot, ScaleMode.MAJOR, fSharp, ScaleMode.MAJOR)
        assertEquals(EnharmonicModulationType.DIM7_SYMMETRIC, cToFSharp.enharmonicType)
    }

    @Test
    fun allTenPresetsAndFourRhythmsAndCodecsRoundTrip() {
        val cRoot = NoteSpelling(NoteLetter.C, 0)
        val aRoot = NoteSpelling(NoteLetter.A, 0)

        ProgressionPresetId.entries.forEach { presetId ->
            val root = if (presetId == ProgressionPresetId.MINOR_II_V_I || presetId == ProgressionPresetId.ANDALUSIAN) aRoot else cRoot
            val prog = ChordParser.buildPresetProgression(presetId, root)
            assertTrue(prog.bars.isNotEmpty(), "Preset $presetId produced empty bars")
        }

        val minor251 = ChordParser.buildPresetProgression(ProgressionPresetId.MINOR_II_V_I, aRoot, ScaleMode.NATURAL_MINOR)
        assertEquals(listOf("Bm7b5", "E7", "Am7"), minor251.bars.map { it.chord.displayName() })

        assertEquals(4, PresetCatalog.builtInRhythmPatterns.size)
        RhythmPatternId.entries.forEach { id ->
            val pattern = PresetCatalog.getRhythmPattern(id)
            assertEquals(8, pattern.steps.size)
        }

        // JSON progression round-trip
        val encodedProg = JsonProgressionCodec.encode(minor251)
        val decodedProg = JsonProgressionCodec.decode(encodedProg).getOrThrow()
        assertEquals(minor251.bars.map { it.chord.displayName() }, decodedProg.bars.map { it.chord.displayName() })

        // Roman text codec
        val textCodec = RomanOrChordTextProgressionCodec(cRoot, ScaleMode.MAJOR) { "id1" }
        val textProg = textCodec.decode("I - V - vi - IV").getOrThrow()
        assertEquals(listOf("C", "G", "Am", "F"), textProg.bars.map { it.chord.displayName() })
        assertEquals(listOf("Dm7", "G7", "C"), textCodec.decode("D-7 | G7-C")
            .getOrThrow().bars.map { it.chord.displayName() })

        // Backup payload round-trip + validation
        val payload = FretLogicBackupPayload(
            schemaVersion = 1,
            exportedAtEpochMs = 1700000000000L,
            favoriteChords = listOf("Cmaj7", "D/F#"),
            customTunings = listOf(Tuning("bass4", null, "Bass 4", listOf(28, 33, 38, 43))),
            customChordQualities = listOf(
                ChordQualitySpec("custom_lyd", null, "maj7#11", listOf(Interval(0, 0, "1"), Interval(4, 2, "3"), Interval(6, 3, "#11"), Interval(11, 6, "7")), isCustom = true)
            ),
            customScales = listOf(CustomScaleSpec("hirajoshi", "Hirajoshi", listOf(Interval(0, 0, "1"), Interval(2, 1, "2"), Interval(3, 2, "b3"), Interval(7, 4, "5"), Interval(8, 5, "b6")))),
            customProgressions = listOf(minor251)
        )
        val backupJson = FretLogicBackupCodec.encode(payload)
        val restored = FretLogicBackupCodec.decode(backupJson).getOrThrow()
        assertEquals(payload, restored)

        // Reject invalid empty progression & bad chord
        val badPayload = payload.copy(customProgressions = listOf(Progression(1, "bad", bars = emptyList())))
        val ex = assertFailsWith<BackupValidationException> { FretLogicBackupCodec.validatePayload(badPayload) }
        assertEquals(BackupValidationError.EMPTY_PROGRESSION, ex.errorCode)
    }
}
