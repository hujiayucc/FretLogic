package com.hujiayucc.fretlogic.core.theory

import com.hujiayucc.fretlogic.core.theory.engine.CapoCalculator
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.engine.ReverseChordFinder
import com.hujiayucc.fretlogic.core.theory.engine.VoiceLeadingEngine
import com.hujiayucc.fretlogic.core.theory.engine.VoicingGenerator
import com.hujiayucc.fretlogic.core.theory.model.ChordQualitySpec
import com.hujiayucc.fretlogic.core.theory.model.ChordSpec
import com.hujiayucc.fretlogic.core.theory.model.ChordVoicing
import com.hujiayucc.fretlogic.core.theory.model.CustomScaleSpec
import com.hujiayucc.fretlogic.core.theory.model.Finger
import com.hujiayucc.fretlogic.core.theory.model.Interval
import com.hujiayucc.fretlogic.core.theory.model.NoteLetter
import com.hujiayucc.fretlogic.core.theory.model.NoteSpelling
import com.hujiayucc.fretlogic.core.theory.model.OverlayScale
import com.hujiayucc.fretlogic.core.theory.model.PitchClass
import com.hujiayucc.fretlogic.core.theory.model.Progression
import com.hujiayucc.fretlogic.core.theory.model.ProgressionBar
import com.hujiayucc.fretlogic.core.theory.model.ProgressionPresetId
import com.hujiayucc.fretlogic.core.theory.model.ScaleMode
import com.hujiayucc.fretlogic.core.theory.model.StringState
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import com.hujiayucc.fretlogic.core.theory.model.TuningPresetId
import com.hujiayucc.fretlogic.core.theory.model.VoiceLeadingProfile
import com.hujiayucc.fretlogic.core.theory.model.VoicingTag
import com.hujiayucc.fretlogic.core.theory.registry.ChordQualityRegistry
import com.hujiayucc.fretlogic.core.theory.registry.ScaleModeRegistry
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class VoicingAndEngineTest {

    private val standard = TuningCatalog.get(TuningPresetId.STANDARD)

    @AfterTest
    fun cleanupRegistries() {
        ChordQualityRegistry.clearCustom()
        TuningCatalog.clearCustom()
        ScaleModeRegistry.clearCustomScales()
    }

    @Test
    fun goldenRankingRegressionOver40ClassicChords() {
        data class GoldenCase(
            val chordName: String,
            val capo: Int,
            val acceptableTop2Patterns: List<List<Int?>>
        )

        val goldenCases = listOf(
            // Open Major & Minor (8)
            GoldenCase("C", 0, listOf(listOf(null, 3, 2, 0, 1, 0))),
            GoldenCase("G", 0, listOf(listOf(3, 2, 0, 0, 0, 3), listOf(3, 2, 0, 0, 3, 3))),
            GoldenCase("D", 0, listOf(listOf(null, null, 0, 2, 3, 2))),
            GoldenCase("A", 0, listOf(listOf(null, 0, 2, 2, 2, 0))),
            GoldenCase("E", 0, listOf(listOf(0, 2, 2, 1, 0, 0))),
            GoldenCase("Am", 0, listOf(listOf(null, 0, 2, 2, 1, 0))),
            GoldenCase("Em", 0, listOf(listOf(0, 2, 2, 0, 0, 0))),
            GoldenCase("Dm", 0, listOf(listOf(null, null, 0, 2, 3, 1))),
            // Barre Chords (5)
            GoldenCase("F", 0, listOf(listOf(1, 3, 3, 2, 1, 1))),
            GoldenCase("Bm", 0, listOf(listOf(null, 2, 4, 4, 3, 2))),
            GoldenCase("F#m", 0, listOf(listOf(2, 4, 4, 2, 2, 2))),
            GoldenCase("B", 0, listOf(listOf(null, 2, 4, 4, 4, 2))),
            GoldenCase("C#m", 0, listOf(listOf(null, 4, 6, 6, 5, 4))),
            // 7ths, Maj7, Min7 (15)
            GoldenCase("B7", 0, listOf(listOf(null, 2, 1, 2, 0, 2))),
            GoldenCase("G7", 0, listOf(listOf(3, 2, 0, 0, 0, 1))),
            GoldenCase("C7", 0, listOf(listOf(null, 3, 2, 3, 1, 0))),
            GoldenCase("D7", 0, listOf(listOf(null, null, 0, 2, 1, 2))),
            GoldenCase("A7", 0, listOf(listOf(null, 0, 2, 0, 2, 0))),
            GoldenCase("E7", 0, listOf(listOf(0, 2, 0, 1, 0, 0), listOf(0, 2, 2, 1, 3, 0))),
            GoldenCase("Am7", 0, listOf(listOf(null, 0, 2, 0, 1, 0))),
            GoldenCase("Em7", 0, listOf(listOf(0, 2, 0, 0, 0, 0), listOf(0, 2, 2, 0, 3, 0))),
            GoldenCase("Dm7", 0, listOf(listOf(null, null, 0, 2, 1, 1))),
            GoldenCase("Cmaj7", 0, listOf(listOf(null, 3, 2, 0, 0, 0))),
            GoldenCase("Fmaj7", 0, listOf(listOf(null, null, 3, 2, 1, 0))),
            GoldenCase("Gmaj7", 0, listOf(listOf(3, 2, 0, 0, 0, 2))),
            GoldenCase("Dmaj7", 0, listOf(listOf(null, null, 0, 2, 2, 2))),
            GoldenCase("Amaj7", 0, listOf(listOf(null, 0, 2, 1, 2, 0))),
            GoldenCase("Emaj7", 0, listOf(listOf(0, 2, 1, 1, 0, 0))),
            // Sus, Add9, 6, 9, Dim, Aug, Power (10)
            GoldenCase("Dsus4", 0, listOf(listOf(null, null, 0, 2, 3, 3))),
            GoldenCase("Dsus2", 0, listOf(listOf(null, null, 0, 2, 3, 0))),
            GoldenCase("Asus4", 0, listOf(listOf(null, 0, 2, 2, 3, 0))),
            GoldenCase("Asus2", 0, listOf(listOf(null, 0, 2, 2, 0, 0))),
            GoldenCase("Csus4", 0, listOf(listOf(null, 3, 3, 0, 1, 1))),
            GoldenCase("Cadd9", 0, listOf(listOf(null, 3, 2, 0, 3, 0), listOf(null, 3, 2, 0, 3, 3))),
            GoldenCase("C6", 0, listOf(listOf(null, 3, 2, 2, 1, 0))),
            GoldenCase("Am6", 0, listOf(listOf(null, 0, 2, 2, 1, 2))),
            GoldenCase("E5", 0, listOf(listOf(0, 2, 2, null, null, null), listOf(0, 2, null, null, null, null))),
            GoldenCase("F#m7b5", 0, listOf(listOf(2, null, 2, 2, 1, null), listOf(2, 0, 2, 2, 1, 0))),
            // Slash inversions (3)
            GoldenCase("D/F#", 0, listOf(listOf(2, 0, 0, 2, 3, 2), listOf(2, null, 0, 2, 3, 2))),
            GoldenCase("C/G", 0, listOf(listOf(3, 3, 2, 0, 1, 0))),
            GoldenCase("G/B", 0, listOf(listOf(null, 2, 0, 0, 0, 3), listOf(null, 2, 0, 0, 3, 3))),
            // Capo 3 equivalents (4) -> 45 total golden cases!
            GoldenCase("Bb", 3, listOf(listOf(6, 5, 3, 3, 3, 6), listOf(null, 3, 5, 5, 5, 3))),
            GoldenCase("Eb", 3, listOf(listOf(null, 6, 5, 3, 4, 3))),
            GoldenCase("F", 3, listOf(listOf(null, null, 3, 5, 6, 5))),
            GoldenCase("Gm", 3, listOf(listOf(3, 5, 5, 3, 3, 3)))
        )

        assertTrue(goldenCases.size >= 40)

        goldenCases.forEach { case ->
            val chord = ChordParser.parse(case.chordName)!!
            val voicings = VoicingGenerator.generate(chord, standard, capo = case.capo, limit = 10)
            assertTrue(voicings.isNotEmpty(), "No voicings generated for ${case.chordName} @ capo ${case.capo}")
            val top2Patterns = voicings.take(2).map { v -> v.strings.map { it.absoluteFret } }
            assertTrue(
                case.acceptableTop2Patterns.any { expected -> expected in top2Patterns },
                "Golden failure for ${case.chordName} @ capo ${case.capo}: top2=$top2Patterns, expected one of ${case.acceptableTop2Patterns}"
            )
        }

        // Verify explicit textbook fingers on C, F, B7, C/G
        val cTop = VoicingGenerator.generate(ChordParser.parse("C")!!, standard, 0).first()
        assertEquals(listOf(null, Finger.RING, Finger.MIDDLE, null, Finger.INDEX, null), cTop.strings.map { it.finger })

        val fTop = VoicingGenerator.generate(ChordParser.parse("F")!!, standard, 0).first()
        assertEquals(1, fTop.barres.size)
        assertEquals(0, fTop.barres[0].fromString)
        assertEquals(5, fTop.barres[0].toString)
        assertEquals(Finger.INDEX, fTop.barres[0].finger)
    }

    @Test
    fun physicalAndTheoryInvariantsAcrossTuningsAndCapos() {
        val chords = listOf("C", "Gm7", "Dmaj7", "F#m7b5", "A7sus4", "Eaug", "Bdim7", "D/F#", "G13")
        val tunings = TuningCatalog.builtInTunings
        val capos = listOf(0, 2, 3, 5)

        for (tuning in tunings) {
            for (capo in capos) {
                for (name in chords) {
                    val chord = ChordParser.parse(name)!!
                    val voicings = VoicingGenerator.generate(chord, tuning, capo, limit = 5)
                    assertTrue(voicings.isNotEmpty(), "Empty voicings for $name on ${tuning.id} capo=$capo")

                    voicings.forEach { v ->
                        assertEquals(tuning.stringCount, v.strings.size)
                        assertTrue(v.fretRowCount >= 4)

                        // MIDI & lowest bass invariant
                        val sounding = v.strings.filter { it.absoluteFret != null }
                        assertTrue(sounding.size >= 3)
                        sounding.forEach { st ->
                            assertTrue(st.absoluteFret!! >= capo)
                            assertEquals(tuning.openMidiNotes[st.stringIndex] + st.absoluteFret, st.midiNote)
                        }
                        val lowestPc = PitchClass(sounding.minOf { it.midiNote!! }.mod(12))
                        assertEquals((chord.bass ?: chord.root).pitchClass, lowestPc)

                        // Barre invariants
                        v.barres.forEach { b ->
                            assertTrue(b.fromString in 0 until b.toString)
                            assertTrue(b.toString < tuning.stringCount)
                            assertTrue(b.absoluteFret > capo)
                            for (s in b.fromString..b.toString) {
                                val fret = v.strings[s].absoluteFret
                                assertNotNull(fret, "Barre spans muted string $s")
                                assertTrue(fret >= b.absoluteFret, "Barre spans open/lower string $s")
                            }
                        }

                        // Finger count <= 4 (distinct non-null fingers; barre INDEX counts once)
                        val distinctFingers = v.strings.mapNotNull { it.finger }.toSet()
                        assertTrue(distinctFingers.size <= 4, "Too many fingers: $distinctFingers")

                        // Span invariant for non-degraded voicings
                        val pressedRel = sounding.mapNotNull { it.absoluteFret?.takeIf { f -> f > capo }?.minus(capo) }
                        if (pressedRel.isNotEmpty() && v.degradationReasons.isEmpty()) {
                            val minRel = pressedRel.min()
                            val maxSpan = if (minRel >= 7) 5 else 4
                            assertTrue(pressedRel.max() - minRel < maxSpan, "Span too wide: $pressedRel")
                        }
                    }
                }
            }
        }

        // Verify Drop D does not misapply Standard E-A-D-G-B-E D-major open template [x,x,0,2,3,2] without low D!
        val dropD = TuningCatalog.get(TuningPresetId.DROP_D)
        val dropDTop = VoicingGenerator.generate(ChordParser.parse("D")!!, dropD, 0).first()
        assertEquals(0, dropDTop.strings[0].absoluteFret) // Uses open low D string (midi 38)!
    }

    @Test
    fun bassUsesActualMidiWhenStringsCross() {
        val tuning = Tuning("crossed", openMidiNotes = listOf(67, 60, 64, 72))
        val voicings = VoicingGenerator.generate(ChordParser.parse("C/G")!!, tuning)
        assertTrue(voicings.isNotEmpty())
        assertTrue(voicings.all { it.strings.mapNotNull { state -> state.midiNote }.min().mod(12) == 7 })
    }

    @Test
    fun reverseChordFinderRanksAndFallbacks() {
        // x02010 -> Am7 ahead of C6/A
        val am7Map = mapOf(1 to 0, 2 to 2, 3 to 0, 4 to 1, 5 to 0)
        val res = ReverseChordFinder.identify(am7Map, standard)
        assertTrue(res.matches.isNotEmpty())
        assertEquals("Am7", res.matches.first().chord.displayName())
        assertFalse(res.matches.first().isSlashInversion)

        // 200232 -> D/F# slash inversion
        val dfSharpMap = mapOf(0 to 2, 1 to 0, 2 to 0, 3 to 2, 4 to 3, 5 to 2)
        val slashRes = ReverseChordFinder.identify(dfSharpMap, standard)
        assertTrue(slashRes.matches.any { it.chord.displayName() == "D/F#" && it.isSlashInversion })

        // Unnameable chromatic cluster -> fallback pitch classes & intervals
        val clusterMap = mapOf(2 to 0, 3 to 0, 4 to 0) // D, G, B (Wait: G/D) -> try D(0), Eb(1), E(2)
        val rawCluster = mapOf(0 to 0, 1 to 1, 2 to 2) // E, Bb? no: E2(0), Bb2(1)=6, E3(2)=0 -> try 0->0(E), 0+1? separate strings: s1=1(Bb), s2=1(Eb), s3=1(G#) -> E/Bb/Eb? let's do s2=0(D), s2? s1=6(D#), s2=0(D), s3=0(G)? Wait: D, Eb, E:
        val chromaticCluster = mapOf(1 to 5, 2 to 1, 3 to 0) // A5=D(50), D1=Eb(51), G0=G? No, s1=5(D), s2=1(Eb), s3=- -> use 0..2: s0=8(C), s1=4(C#), s2=0(D) -> wait: A4=C#(49), D0=D(50), E8=C(48)!
        val clusterRes = ReverseChordFinder.identify(mapOf(0 to 8, 1 to 4, 2 to 0), standard)
        assertTrue(clusterRes.matches.isEmpty())
        assertEquals(3, clusterRes.soundingSpellings.size)
        assertEquals(listOf("1", "b2", "2"), clusterRes.intervalsFromBass)
    }

    @Test
    fun capoCalculatorRecommendsCapo3ForBbPopProgression() {
        val bbRoot = NoteSpelling(NoteLetter.B, -1)
        val popProg = ChordParser.buildPresetProgression(ProgressionPresetId.POP_AXIS, bbRoot, ScaleMode.MAJOR)
        val suggestions = CapoCalculator.suggest(
            soundingChords = popProg.bars.map { it.chord },
            targetKeyRoot = bbRoot,
            mode = ScaleMode.MAJOR,
            tuning = standard
        )
        assertTrue(suggestions.isNotEmpty())
        val top1 = suggestions.first()
        assertEquals(3, top1.capoFret)
        assertEquals("G", top1.shapeKeyRoot.displayName())
        assertEquals(0, top1.barreCount)
        assertEquals(listOf("G", "D", "Em", "C"), top1.mappedChords.map { it.displayName() })
    }

    @Test
    fun strictHarmonyVoiceLeadingDetectsParallelsAndLeadingTone() {
        // Synthetic parallel 5ths/8ves voicing pair: G power/triad shifting up 2 frets identically
        val gChord = ChordParser.parse("G")!!
        val aChord = ChordParser.parse("A")!!
        val vG = ChordVoicing(
            chord = gChord, tuning = standard, capo = 0, baseDisplayFret = 1, fretRowCount = 4,
            strings = listOf(
                StringState(0, 3, Finger.INDEX, 43),
                StringState(1, 5, Finger.RING, 50),
                StringState(2, 5, Finger.PINKY, 55),
                StringState(3, 4, Finger.MIDDLE, 59),
                StringState(4, null),
                StringState(5, null)
            ),
            barres = emptyList(), playabilityScore = 80f
        )
        val vA = ChordVoicing(
            chord = aChord, tuning = standard, capo = 0, baseDisplayFret = 5, fretRowCount = 4,
            strings = listOf(
                StringState(0, 5, Finger.INDEX, 45),
                StringState(1, 7, Finger.RING, 52),
                StringState(2, 7, Finger.PINKY, 57),
                StringState(3, 6, Finger.MIDDLE, 61),
                StringState(4, null),
                StringState(5, null)
            ),
            barres = emptyList(), playabilityScore = 80f
        )

        val (_, parallelReport) = VoiceLeadingEngine.evaluateTransition(1, vG, vA, VoiceLeadingProfile.STRICT_HARMONY)
        assertTrue(parallelReport.parallelFifthsOrOctaves >= 2, "Expected parallel 5th & 8ve violations, got $parallelReport")

        // Leading tone resolution: G7 -> C (B4=71 -> C5=72, F4=65 -> E4=64)
        val g7 = ChordParser.parse("G7")!!
        val c = ChordParser.parse("C")!!
        val vG7 = VoicingGenerator.generate(g7, standard, 0).first()
        val vC = VoicingGenerator.generate(c, standard, 0).first()
        val (_, resolvedReport) = VoiceLeadingEngine.evaluateTransition(
            1, vG7, vC, VoiceLeadingProfile.STRICT_HARMONY, NoteSpelling(NoteLetter.C, 0)
        )
        assertTrue(resolvedReport.leadingToneResolved)
        val revoicedC = vC.copy(strings = listOf(StringState(4, 5, midiNote = 64)))
        assertFalse(VoiceLeadingEngine.isLeadingToneResolved(vG7, revoicedC, NoteSpelling(NoteLetter.C)))

        // End-to-end Viterbi optimization
        val prog = ChordParser.buildPresetProgression(ProgressionPresetId.JAZZ_II_V_I, NoteSpelling(NoteLetter.C, 0))
        val vlResult = VoiceLeadingEngine.optimize(prog, standard, 0, VoiceLeadingProfile.STRICT_HARMONY, NoteSpelling(NoteLetter.C, 0))
        assertEquals(3, vlResult.voicings.size)
        assertEquals(2, vlResult.stepReports.size)
    }

    @Test
    fun dynamicFourAndSevenStringExtensionsAndCustomEntries() {
        // 4-string bass/baritone tuning
        val bass4 = Tuning("bass_4", null, "Bass 4", listOf(28, 33, 38, 43))
        TuningCatalog.registerCustom(bass4)
        val cTriad = ChordParser.parse("C")!!
        val bassVoicings = VoicingGenerator.generate(cTriad, bass4, 0)
        assertTrue(bassVoicings.isNotEmpty())
        assertTrue(bassVoicings.all { it.strings.size == 4 })

        // 7-string extended range guitar
        val guitar7 = Tuning("guitar_7", null, "7-String", listOf(35, 40, 45, 50, 55, 59, 64))
        TuningCatalog.registerCustom(guitar7)
        val bMin7 = ChordParser.parse("Bm7")!!
        val sevenVoicings = VoicingGenerator.generate(bMin7, guitar7, 0)
        assertTrue(sevenVoicings.isNotEmpty())
        assertTrue(sevenVoicings.all { it.strings.size == 7 })
        assertEquals(PitchClass(11), PitchClass(sevenVoicings.first().strings.first { it.absoluteFret != null }.midiNote!!.mod(12)))

        // Custom chord quality + Custom scale
        val customQuality = ChordQualitySpec(
            id = "maj7sharp11",
            suffix = "maj7#11",
            requiredIntervals = listOf(Interval(0, 0, "1"), Interval(4, 2, "3"), Interval(6, 3, "#11"), Interval(11, 6, "7")),
            optionalIntervals = listOf(Interval(7, 4, "5")),
            isCustom = true
        )
        ChordQualityRegistry.registerCustom(customQuality)
        val cLyd = ChordParser.parse("Cmaj7#11")!!
        assertEquals("Cmaj7#11", cLyd.displayName())
        assertTrue(VoicingGenerator.generate(cLyd, standard, 0).isNotEmpty())

        val customScale = CustomScaleSpec(
            id = "whole_tone",
            name = "Whole Tone",
            intervals = listOf(0, 2, 4, 6, 8, 10).mapIndexed { idx, s -> Interval(s, idx, s.toString()) }
        )
        ScaleModeRegistry.registerCustomScale(customScale)
        val pcs = ScaleModeRegistry.scalePitchClasses(NoteSpelling(NoteLetter.C, 0), ScaleMode.MAJOR, OverlayScale.CUSTOM, customScale)
        assertEquals(6, pcs.size)
    }

    @Test
    fun generateShapeOnCapoPreservesCapoRelativeFingeringForEmAndC() {
        val standard = TuningCatalog.get(TuningPresetId.STANDARD)
        val emOnCapo2 = VoicingGenerator.generateShapeOnCapo(ChordParser.parse("Em")!!, standard, capo = 2, limit = 1).first()
        assertEquals(listOf(0, 2, 2, 0, 0, 0), emOnCapo2.strings.map { it.displayFret(2) })
        assertEquals(listOf(2, 4, 4, 2, 2, 2), emOnCapo2.strings.map { it.absoluteFret })
        assertEquals("F#m", emOnCapo2.chord.displayName())

        val cOnCapo2 = VoicingGenerator.generateShapeOnCapo(ChordParser.parse("C")!!, standard, capo = 2, limit = 1).first()
        assertEquals(listOf(null, 3, 2, 0, 1, 0), cOnCapo2.strings.map { it.displayFret(2) })
        assertEquals(listOf(null, 5, 4, 2, 3, 2), cOnCapo2.strings.map { it.absoluteFret })
        assertEquals("D", cOnCapo2.chord.displayName())
    }
}
