package com.hujiayucc.fretlogic.core.audio.playback

import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureChordMark
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.engine.VoicingGenerator
import com.hujiayucc.fretlogic.core.theory.model.TuningPresetId
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ScoreWavExportTest {
    @Test
    fun tablaturePlaybackResumesAtTheRequestedTickWithinTheBar() {
        val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
        val score = TablatureScore(
            bpm = 120,
            timeSignatureNumerator = 4,
            beatUnit = 4,
            beatsPerBar = 4f,
            ticksPerBeat = 4,
            measureTicks = 16,
            measureCount = 2,
            events = listOf(
                TablatureScoreEvent(1, 0, 16, "PICK", listOf(TablatureNoteEvent(6, 3))),
                TablatureScoreEvent(2, 0, 16, "PICK", listOf(TablatureNoteEvent(6, 5)))
            )
        )
        val renderer = ScorePcmRenderer.tablature(
            score,
            tuning,
            capo = 0,
            bpm = 120,
            bank = SoundBankPreset.ACOUSTIC_STEEL,
            brightness = SoundBankPreset.ACOUSTIC_STEEL.brightness,
            loop = false,
            countIn = false,
            metronome = false,
            startBarIndex = 1,
            startTickInBar = 6
        )
        val positions = mutableListOf<com.hujiayucc.fretlogic.core.theory.model.PlaybackTick>()

        renderer.render(ShortArray(96_000)) { positions += it }

        assertTrue(positions.isNotEmpty())
        assertEquals(1, positions.first().barIndex)
        assertEquals(6, positions.first().stepIndex)
    }

    @Test
    fun chordReferenceInTabPlucksWrittenStringUsingEffectiveChordVoicing() {
        val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
        val cVoicing = VoicingGenerator.generate(ChordParser.parse("C")!!, tuning, capo = 0, limit = 1).first()
        val string2Fret = cVoicing.strings[tuning.stringCount - 2].absoluteFret!!
        val xNote = TablatureNoteEvent(2, 0, art = "PICK", velocity = 0.85f, durationTicks = 16, chordReference = true)
        val score = TablatureScore(
            bpm = 120,
            timeSignatureNumerator = 4,
            beatUnit = 4,
            beatsPerBar = 4f,
            ticksPerBeat = 4,
            measureTicks = 16,
            measureCount = 1,
            events = listOf(
                TablatureScoreEvent(
                    measure = 1,
                    startTick = 0,
                    durationTicks = 16,
                    art = "PICK",
                    notes = listOf(xNote)
                )
            ),
            chordMarks = listOf(TablatureChordMark(1, 0, "C"))
        )
        val expectedSingleNoteScore = score.copy(
            events = listOf(
                TablatureScoreEvent(
                    measure = 1,
                    startTick = 0,
                    durationTicks = 16,
                    art = "PICK",
                    notes = listOf(TablatureNoteEvent(2, string2Fret, art = "PICK", velocity = 0.85f, durationTicks = 16))
                )
            ),
            chordMarks = emptyList()
        )
        val fullChordStrumScore = score.copy(
            events = listOf(
                TablatureScoreEvent(
                    measure = 1,
                    startTick = 0,
                    durationTicks = 16,
                    art = "STRUM_DOWN",
                    notes = cVoicing.strings.mapNotNull { string ->
                        val fret = string.absoluteFret ?: return@mapNotNull null
                        TablatureNoteEvent(tuning.stringCount - string.stringIndex, fret, art = "STRUM_DOWN", velocity = 0.85f, durationTicks = 16)
                    }
                )
            ),
            chordMarks = emptyList()
        )

        val actual = ShortArray(4096)
        val expectedSingle = ShortArray(4096)
        val fullStrum = ShortArray(4096)
        ScorePcmRenderer.tablature(
            score, tuning, capo = 0, bpm = 120, bank = SoundBankPreset.ACOUSTIC_STEEL,
            brightness = SoundBankPreset.ACOUSTIC_STEEL.brightness, loop = false, countIn = false, metronome = false
        ).render(actual) {}
        ScorePcmRenderer.tablature(
            expectedSingleNoteScore, tuning, capo = 0, bpm = 120, bank = SoundBankPreset.ACOUSTIC_STEEL,
            brightness = SoundBankPreset.ACOUSTIC_STEEL.brightness, loop = false, countIn = false, metronome = false
        ).render(expectedSingle) {}
        ScorePcmRenderer.tablature(
            fullChordStrumScore, tuning, capo = 0, bpm = 120, bank = SoundBankPreset.ACOUSTIC_STEEL,
            brightness = SoundBankPreset.ACOUSTIC_STEEL.brightness, loop = false, countIn = false, metronome = false
        ).render(fullStrum) {}

        assertTrue(actual.any { it != 0.toShort() })
        assertEquals(expectedSingle.toList(), actual.toList())
        assertTrue(actual.toList() != fullStrum.toList())
    }

    @Test
    fun chordReferenceCarriesChordAcrossMeasuresAndMutesMissingChordAsDeadNote() {
        val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
        val cVoicing = VoicingGenerator.generate(ChordParser.parse("C")!!, tuning, capo = 0, limit = 1).first()
        val string5Fret = cVoicing.strings[tuning.stringCount - 5].absoluteFret!!
        val inheritedScore = TablatureScore(
            bpm = 480,
            timeSignatureNumerator = 1,
            beatUnit = 4,
            beatsPerBar = 1f,
            ticksPerBeat = 4,
            measureTicks = 4,
            measureCount = 2,
            events = listOf(
                TablatureScoreEvent(
                    measure = 2,
                    startTick = 0,
                    durationTicks = 4,
                    art = "PICK",
                    notes = listOf(TablatureNoteEvent(5, 0, art = "PICK", velocity = 0.8f, durationTicks = 4, chordReference = true))
                )
            ),
            chordMarks = listOf(TablatureChordMark(1, 0, "C"))
        )
        val expectedInherited = inheritedScore.copy(
            events = listOf(
                TablatureScoreEvent(
                    measure = 2,
                    startTick = 0,
                    durationTicks = 4,
                    art = "PICK",
                    notes = listOf(TablatureNoteEvent(5, string5Fret, art = "PICK", velocity = 0.8f, durationTicks = 4))
                )
            ),
            chordMarks = emptyList()
        )
        val actualInherited = ShortArray(32768)
        val resolvedInherited = ShortArray(32768)
        ScorePcmRenderer.tablature(
            inheritedScore, tuning, 0, 480, SoundBankPreset.ACOUSTIC_STEEL,
            SoundBankPreset.ACOUSTIC_STEEL.brightness, loop = false, countIn = false, metronome = false
        ).render(actualInherited) {}
        ScorePcmRenderer.tablature(
            expectedInherited, tuning, 0, 480, SoundBankPreset.ACOUSTIC_STEEL,
            SoundBankPreset.ACOUSTIC_STEEL.brightness, loop = false, countIn = false, metronome = false
        ).render(resolvedInherited) {}
        assertTrue(actualInherited.any { it != 0.toShort() })
        assertEquals(resolvedInherited.toList(), actualInherited.toList())

        val missingChordScore = inheritedScore.copy(chordMarks = emptyList())
        val expectedDeadNoteScore = inheritedScore.copy(
            events = listOf(
                TablatureScoreEvent(
                    measure = 2,
                    startTick = 0,
                    durationTicks = 4,
                    art = "PICK",
                    notes = listOf(TablatureNoteEvent(5, 0, art = "DEAD_NOTE", velocity = 0.8f, durationTicks = 4))
                )
            ),
            chordMarks = emptyList()
        )
        val actualDead = ShortArray(32768)
        val expectedDead = ShortArray(32768)
        ScorePcmRenderer.tablature(
            missingChordScore, tuning, 0, 480, SoundBankPreset.ACOUSTIC_STEEL,
            SoundBankPreset.ACOUSTIC_STEEL.brightness, loop = false, countIn = false, metronome = false
        ).render(actualDead) {}
        ScorePcmRenderer.tablature(
            expectedDeadNoteScore, tuning, 0, 480, SoundBankPreset.ACOUSTIC_STEEL,
            SoundBankPreset.ACOUSTIC_STEEL.brightness, loop = false, countIn = false, metronome = false
        ).render(expectedDead) {}
        assertEquals(expectedDead.toList(), actualDead.toList())
    }

    @Test
    fun chordReferenceMixedWithExplicitNotesKeepsOnlyWrittenStringsAndHonorsArt() {
        val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
        val emVoicing = VoicingGenerator.generate(ChordParser.parse("Em")!!, tuning, capo = 0, limit = 1).first()
        val emString5Fret = emVoicing.strings[tuning.stringCount - 5].absoluteFret!!
        val explicitNote = TablatureNoteEvent(6, 12, art = "PICK", velocity = 0.9f, durationTicks = 16)
        val mixedScore = TablatureScore(
            bpm = 120,
            timeSignatureNumerator = 4,
            beatUnit = 4,
            beatsPerBar = 4f,
            ticksPerBeat = 4,
            measureTicks = 16,
            measureCount = 1,
            events = listOf(
                TablatureScoreEvent(
                    measure = 1,
                    startTick = 0,
                    durationTicks = 16,
                    art = "CHORD",
                    notes = listOf(explicitNote, TablatureNoteEvent(5, 0, art = "STRUM_UP", velocity = 0.8f, chordReference = true))
                )
            ),
            chordMarks = listOf(TablatureChordMark(1, 0, "Em"))
        )
        val expectedScore = mixedScore.copy(
            events = listOf(
                TablatureScoreEvent(
                    measure = 1,
                    startTick = 0,
                    durationTicks = 16,
                    art = "CHORD",
                    notes = listOf(explicitNote, TablatureNoteEvent(5, emString5Fret, art = "STRUM_UP", velocity = 0.8f))
                )
            ),
            chordMarks = emptyList()
        )
        val actual = ShortArray(4096)
        val expected = ShortArray(4096)
        ScorePcmRenderer.tablature(
            mixedScore, tuning, 0, 120, SoundBankPreset.ACOUSTIC_STEEL,
            SoundBankPreset.ACOUSTIC_STEEL.brightness, loop = false, countIn = false, metronome = false
        ).render(actual) {}
        ScorePcmRenderer.tablature(
            expectedScore, tuning, 0, 120, SoundBankPreset.ACOUSTIC_STEEL,
            SoundBankPreset.ACOUSTIC_STEEL.brightness, loop = false, countIn = false, metronome = false
        ).render(expected) {}
        assertEquals(expected.toList(), actual.toList())
    }

    @Test
    fun multipleChordsInSingleMeasureSwitchChordReferenceVoicingsWithinBar() {
        val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
        val cVoicing = VoicingGenerator.generate(ChordParser.parse("C")!!, tuning, capo = 0, limit = 1).first()
        val gVoicing = VoicingGenerator.generate(ChordParser.parse("G")!!, tuning, capo = 0, limit = 1).first()
        val cString1Fret = cVoicing.strings[tuning.stringCount - 1].absoluteFret!!
        val gString1Fret = gVoicing.strings[tuning.stringCount - 1].absoluteFret!!
        assertTrue(cString1Fret != gString1Fret)

        val multiChordScore = TablatureScore(
            bpm = 240,
            timeSignatureNumerator = 2,
            beatUnit = 4,
            beatsPerBar = 2f,
            ticksPerBeat = 4,
            measureTicks = 8,
            measureCount = 1,
            events = listOf(
                TablatureScoreEvent(
                    measure = 1,
                    startTick = 0,
                    durationTicks = 4,
                    art = "PICK",
                    notes = listOf(TablatureNoteEvent(1, 0, art = "PICK", velocity = 0.85f, durationTicks = 4, chordReference = true))
                ),
                TablatureScoreEvent(
                    measure = 1,
                    startTick = 4,
                    durationTicks = 4,
                    art = "PICK",
                    notes = listOf(TablatureNoteEvent(1, 0, art = "PICK", velocity = 0.85f, durationTicks = 4, chordReference = true))
                )
            ),
            chordMarks = listOf(
                TablatureChordMark(1, 0, "C"),
                TablatureChordMark(1, 4, "G")
            )
        )
        val expectedResolvedScore = multiChordScore.copy(
            events = listOf(
                TablatureScoreEvent(
                    measure = 1,
                    startTick = 0,
                    durationTicks = 4,
                    art = "PICK",
                    notes = listOf(TablatureNoteEvent(1, cString1Fret, art = "PICK", velocity = 0.85f, durationTicks = 4))
                ),
                TablatureScoreEvent(
                    measure = 1,
                    startTick = 4,
                    durationTicks = 4,
                    art = "PICK",
                    notes = listOf(TablatureNoteEvent(1, gString1Fret, art = "PICK", velocity = 0.85f, durationTicks = 4))
                )
            ),
            chordMarks = emptyList()
        )
        val onlyCScore = multiChordScore.copy(chordMarks = listOf(TablatureChordMark(1, 0, "C")))

        val actual = ShortArray(48000)
        val expected = ShortArray(48000)
        val singleChordOnly = ShortArray(48000)
        ScorePcmRenderer.tablature(
            multiChordScore, tuning, 0, 240, SoundBankPreset.ACOUSTIC_STEEL,
            SoundBankPreset.ACOUSTIC_STEEL.brightness, loop = false, countIn = false, metronome = false
        ).render(actual) {}
        ScorePcmRenderer.tablature(
            expectedResolvedScore, tuning, 0, 240, SoundBankPreset.ACOUSTIC_STEEL,
            SoundBankPreset.ACOUSTIC_STEEL.brightness, loop = false, countIn = false, metronome = false
        ).render(expected) {}
        ScorePcmRenderer.tablature(
            onlyCScore, tuning, 0, 240, SoundBankPreset.ACOUSTIC_STEEL,
            SoundBankPreset.ACOUSTIC_STEEL.brightness, loop = false, countIn = false, metronome = false
        ).render(singleChordOnly) {}

        assertEquals(expected.toList(), actual.toList())
        assertTrue(actual.toList() != singleChordOnly.toList())
    }

    @Test
    fun capoTwoEmChordReferencePlaysSecondFretOnFifthAndFourthStrings() {
        val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
        val xScore = TablatureScore(
            bpm = 120,
            timeSignatureNumerator = 4,
            beatUnit = 4,
            beatsPerBar = 4f,
            ticksPerBeat = 4,
            measureTicks = 16,
            measureCount = 1,
            events = listOf(
                TablatureScoreEvent(
                    measure = 1,
                    startTick = 0,
                    durationTicks = 16,
                    art = "CHORD",
                    notes = listOf(
                        TablatureNoteEvent(5, 0, art = "PICK", velocity = 0.85f, durationTicks = 16, chordReference = true),
                        TablatureNoteEvent(4, 0, art = "PICK", velocity = 0.85f, durationTicks = 16, chordReference = true)
                    )
                )
            ),
            chordMarks = listOf(TablatureChordMark(1, 0, "Em"))
        )
        val explicitSecondFretScore = xScore.copy(
            events = listOf(
                TablatureScoreEvent(
                    measure = 1,
                    startTick = 0,
                    durationTicks = 16,
                    art = "CHORD",
                    notes = listOf(
                        TablatureNoteEvent(5, 2, art = "PICK", velocity = 0.85f, durationTicks = 16),
                        TablatureNoteEvent(4, 2, art = "PICK", velocity = 0.85f, durationTicks = 16)
                    )
                )
            ),
            chordMarks = emptyList()
        )
        val actual = ShortArray(4096)
        val expected = ShortArray(4096)
        ScorePcmRenderer.tablature(
            xScore, tuning, capo = 2, bpm = 120, bank = SoundBankPreset.ACOUSTIC_STEEL,
            brightness = SoundBankPreset.ACOUSTIC_STEEL.brightness, loop = false, countIn = false, metronome = false
        ).render(actual) {}
        ScorePcmRenderer.tablature(
            explicitSecondFretScore, tuning, capo = 2, bpm = 120, bank = SoundBankPreset.ACOUSTIC_STEEL,
            brightness = SoundBankPreset.ACOUSTIC_STEEL.brightness, loop = false, countIn = false, metronome = false
        ).render(expected) {}
        assertTrue(actual.any { it != 0.toShort() })
        assertEquals(expected.toList(), actual.toList())
    }

    @Test
    fun scoreExportWritesNonEmptyStereoPcmWav() {
        val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
        val score = TablatureScore(
            bpm = 120,
            timeSignatureNumerator = 4,
            beatUnit = 4,
            beatsPerBar = 4f,
            ticksPerBeat = 4,
            measureTicks = 16,
            measureCount = 1,
            events = listOf(
                TablatureScoreEvent(1, 0, 16, "PICK", listOf(TablatureNoteEvent(6, 3)))
            )
        )
        val renderer = ScorePcmRenderer.tablature(
            score,
            tuning,
            capo = 0,
            bpm = 120,
            bank = SoundBankPreset.ACOUSTIC_STEEL,
            brightness = SoundBankPreset.ACOUSTIC_STEEL.brightness,
            loop = false,
            countIn = false,
            metronome = false
        )
        val wav = File.createTempFile("score-export-test-", ".wav")
        try {
            WavExporter.writeScoreStereo16BitWav(wav, renderer)
            val bytes = wav.readBytes()
            assertEquals("RIFF", bytes.copyOfRange(0, 4).decodeToString())
            assertEquals("WAVE", bytes.copyOfRange(8, 12).decodeToString())
            val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(2, header.getShort(22).toInt())
            assertEquals(48_000, header.getInt(24))
            assertEquals(16, header.getShort(34).toInt())
            assertTrue(bytes.size > 44)
            assertEquals(bytes.size - 8, header.getInt(4))
        } finally {
            wav.delete()
        }
    }
}
