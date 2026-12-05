package com.hujiayucc.fretlogic.core.theory

import com.hujiayucc.fretlogic.core.theory.codec.ImportedScoreDocument
import com.hujiayucc.fretlogic.core.theory.codec.ScoreDocumentCodec
import com.hujiayucc.fretlogic.core.theory.codec.TablatureChordMark
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.model.Progression
import com.hujiayucc.fretlogic.core.theory.model.ProgressionBar
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScoreDocumentCodecTest {
    @Test
    fun exportedTablatureRoundTripsWithChordMarksDurationsAndReferences() {
        val original = TablatureScore(
            bpm = 112,
            timeSignatureNumerator = 3,
            beatUnit = 4,
            beatsPerBar = 3f,
            ticksPerBeat = 4,
            measureTicks = 12,
            measureCount = 2,
            events = listOf(
                TablatureScoreEvent(
                    measure = 1,
                    startTick = 0,
                    durationTicks = 4,
                    art = "PICK",
                    notes = listOf(TablatureNoteEvent(1, 0, "LET_RING", 0.9f, chordReference = true, durationTicks = 4))
                ),
                TablatureScoreEvent(
                    measure = 2,
                    startTick = 4,
                    durationTicks = 8,
                    art = "SLIDE",
                    notes = listOf(TablatureNoteEvent(2, 5, "SLIDE", 0.75f, chordReference = false, durationTicks = 8))
                )
            ),
            systemEndMeasures = listOf(2),
            chordMarks = listOf(TablatureChordMark(1, 0, "Am"), TablatureChordMark(1, 6, "F"), TablatureChordMark(2, 4, "G7"))
        ).let { base -> base.withEditedEvents(base.events).getOrThrow() }

        val encoded = ScoreDocumentCodec.encodeTablature(
            tab = original,
            tuningId = "standard",
            openMidiNotes = listOf(40, 45, 50, 55, 59, 64),
            capo = 2,
            bpm = 112
        )
        assertTrue(ScoreDocumentCodec.looksLikeScoreJson(encoded))

        val decoded = ScoreDocumentCodec.decode(encoded).getOrThrow() as ImportedScoreDocument.Tablature
        assertEquals(original, decoded.score)
        assertEquals(112, decoded.bpm)

        val duplicateMarkJson = encoded.replace("\"startTick\":6", "\"startTick\":0")
        assertTrue(ScoreDocumentCodec.decode(duplicateMarkJson).isFailure)
    }

    @Test
    fun exportedChordProgressionRoundTripsAndInvalidJsonFailsValidation() {
        val progression = Progression(
            id = "test_prog",
            bars = listOf(
                ProgressionBar("b1", ChordParser.parse("C")!!),
                ProgressionBar("b2", ChordParser.parse("G7")!!)
            )
        )
        val encoded = ScoreDocumentCodec.encodeProgression(
            progression = progression,
            tuningId = "standard",
            openMidiNotes = listOf(40, 45, 50, 55, 59, 64),
            capo = 0,
            bpm = 104
        )
        assertTrue(ScoreDocumentCodec.looksLikeScoreJson(encoded))
        val decoded = ScoreDocumentCodec.decode(encoded).getOrThrow() as ImportedScoreDocument.ChordSheet
        assertEquals(progression.bars.map { it.chord }, decoded.progression.bars.map { it.chord })
        assertEquals(104, decoded.bpm)

        assertFalse(ScoreDocumentCodec.looksLikeScoreJson("C | G | Am | F"))
        assertFalse(ScoreDocumentCodec.looksLikeScoreJson("""{"kind":"tab"}"""))
        val badArtJson = encoded.replace("\"chordProgression\"", "\"tablature\"")
        assertTrue(ScoreDocumentCodec.decode(badArtJson).isFailure)
    }
}
