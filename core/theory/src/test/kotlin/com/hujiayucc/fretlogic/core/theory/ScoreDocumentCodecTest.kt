package com.hujiayucc.fretlogic.core.theory

import com.hujiayucc.fretlogic.core.theory.codec.ImportedScoreDocument
import com.hujiayucc.fretlogic.core.theory.codec.MeasureInstruments
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationMarkKind
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationScoreMark
import com.hujiayucc.fretlogic.core.theory.codec.ScoreDocumentCodec
import com.hujiayucc.fretlogic.core.theory.codec.ScoreInstrument
import com.hujiayucc.fretlogic.core.theory.codec.TablatureChordMark
import com.hujiayucc.fretlogic.core.theory.codec.TablatureDraftMetadata
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablaturePosition
import com.hujiayucc.fretlogic.core.theory.codec.TablatureTechniqueSpan
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.model.Progression
import com.hujiayucc.fretlogic.core.theory.model.ProgressionBar
import com.hujiayucc.fretlogic.core.theory.model.InstrumentId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

class ScoreDocumentCodecTest {
    @Test
    fun numberedNotationMarksRoundTripAndRemainOptionalForLegacyScoreDocuments() {
        val original = TablatureScore(
            bpm = 96,
            timeSignatureNumerator = 4,
            beatUnit = 4,
            beatsPerBar = 4f,
            ticksPerBeat = 4,
            measureTicks = 16,
            measureCount = 1,
            events = listOf(TablatureScoreEvent(1, 0, 4, "PICK", listOf(TablatureNoteEvent(1, 0)))),
            systemEndMeasures = listOf(1),
            numberedNotationMarks = listOf(
                NumberedNotationScoreMark(1, 0, NumberedNotationMarkKind.REPEAT_START),
                NumberedNotationScoreMark(1, 8, NumberedNotationMarkKind.DYNAMIC_MF),
                NumberedNotationScoreMark(1, 12, NumberedNotationMarkKind.TEMPO, "132")
            )
        ).let { it.withEditedEvents(it.events).getOrThrow() }
        val encoded = ScoreDocumentCodec.encodeTablature(
            original,
            "standard",
            listOf(40, 45, 50, 55, 59, 64),
            0,
            96
        )

        val decoded = ScoreDocumentCodec.decode(encoded).getOrThrow() as ImportedScoreDocument.Tablature
        assertEquals(original, decoded.score)

        val legacy = JsonObject(Json.parseToJsonElement(encoded).jsonObject - "numberedNotationMarks").toString()
        val legacyDecoded = ScoreDocumentCodec.decode(legacy).getOrThrow() as ImportedScoreDocument.Tablature
        assertEquals(emptyList(), legacyDecoded.score.numberedNotationMarks)
        assertTrue(ScoreDocumentCodec.decode(encoded.replace("\"132\"", "\"999\"")).isFailure)
    }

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
        assertEquals(ScoreInstrument("standard", listOf(40, 45, 50, 55, 59, 64), 2), decoded.instrument)

        val alternate = encoded.replace("[40,45,50,55,59,64]", "[38,45,50,55,59,64]")
            .replace("\"capo\":2", "\"capo\":5")
        val alternateDoc = ScoreDocumentCodec.decode(alternate).getOrThrow()
        assertEquals(ScoreInstrument("standard", listOf(38, 45, 50, 55, 59, 64), 5), alternateDoc.instrument)
        assertTrue(ScoreDocumentCodec.decode(alternate.replace("\"capo\":5", "\"capo\":12")).isFailure)
        assertTrue(ScoreDocumentCodec.decode(alternate.replace("[38,45,50,55,59,64]", "[]")).isFailure)

        val legacy = encoded.replace("\"capo\":2,\"tuningId\":\"standard\",\"openMidiNotes\":[40,45,50,55,59,64],", "")
        assertEquals(ScoreInstrument(), ScoreDocumentCodec.decode(legacy).getOrThrow().instrument)

        val duplicateMarkJson = encoded.replace("\"startTick\":6", "\"startTick\":0")
        assertTrue(ScoreDocumentCodec.decode(duplicateMarkJson).isFailure)
    }

    @Test
    fun techniqueSpansAndHarmonicNodeRoundTripWhileLegacyDocumentsDefaultSafely() {
        val score = TablatureScore(
            bpm = 96,
            timeSignatureNumerator = 4,
            beatUnit = 4,
            beatsPerBar = 4f,
            ticksPerBeat = 4,
            measureTicks = 16,
            measureCount = 2,
            events = listOf(
                TablatureScoreEvent(1, 0, 4, "PICK", listOf(TablatureNoteEvent(1, 3))),
                TablatureScoreEvent(
                    1, 8, 4, "ARTIFICIAL_HARM",
                    listOf(TablatureNoteEvent(2, 3, "ARTIFICIAL_HARM", harmonicNodeFret = 15))
                ),
                TablatureScoreEvent(2, 4, 4, "HAMMER", listOf(TablatureNoteEvent(1, 5, "HAMMER")))
            ),
            systemEndMeasures = listOf(2),
            techniqueSpans = listOf(
                TablatureTechniqueSpan(
                    "HAMMER",
                    TablaturePosition(1, 0, 1),
                    TablaturePosition(2, 4, 1)
                )
            ),
            measureInstruments = listOf(MeasureInstruments(2, listOf(InstrumentId.ELECTRIC_CLEAN)))
        ).let { it.withEditedEvents(it.events).getOrThrow() }
        val json = ScoreDocumentCodec.encodeTablature(
            score, "standard", listOf(40, 45, 50, 55, 59, 64), 0, 96
        )
        val decoded = ScoreDocumentCodec.decode(json).getOrThrow() as ImportedScoreDocument.Tablature
        assertEquals(score, decoded.score)
        assertEquals(score.techniqueSpans, decoded.score.techniqueSpans)
        assertEquals(score.measureInstruments, decoded.score.measureInstruments)
        assertEquals(15, decoded.score.events.first { it.measure == 1 && it.startTick == 8 }
            .notes.single().harmonicNodeFret)

        val legacyJson = JsonObject(
            Json.parseToJsonElement(json).jsonObject - "techniqueSpans" - "measureInstruments"
        ).toString().replace(",\"harmonicNodeFret\":15", "")
        val legacy = ScoreDocumentCodec.decode(legacyJson).getOrThrow() as ImportedScoreDocument.Tablature
        assertEquals(emptyList(), legacy.score.techniqueSpans)
        assertEquals(emptyList(), legacy.score.measureInstruments)
        assertEquals(null, legacy.score.events.first { it.measure == 1 && it.startTick == 8 }
            .notes.single().harmonicNodeFret)
    }

    @Test
    fun malformedTechniqueSpanAndHarmonicNodeAreRejected() {
        val original = TablatureScore(
            bpm = 96,
            timeSignatureNumerator = 4,
            beatUnit = 4,
            beatsPerBar = 4f,
            ticksPerBeat = 4,
            measureTicks = 16,
            measureCount = 1,
            events = listOf(
                TablatureScoreEvent(1, 0, 4, "PICK", listOf(TablatureNoteEvent(1, 3))),
                TablatureScoreEvent(1, 4, 4, "TIE", listOf(TablatureNoteEvent(1, 4, "TIE")))
            )
        )
        val json = ScoreDocumentCodec.encodeTablature(
            original, "standard", listOf(40, 45, 50, 55, 59, 64), 0, 96
        )
        val invalidTie = json.replace(
            "\"events\":",
            "\"techniqueSpans\":[{\"art\":\"TIE\",\"start\":{\"measure\":1,\"tick\":0,\"stringNumber\":1},\"end\":{\"measure\":1,\"tick\":4,\"stringNumber\":1}}],\"events\":"
        )
        assertTrue(ScoreDocumentCodec.decode(invalidTie).isFailure)
        assertTrue(ScoreDocumentCodec.decode(json.replace("\"fret\":3", "\"fret\":3,\"harmonicNodeFret\":2")).isFailure)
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
        assertEquals(ScoreInstrument("standard", listOf(40, 45, 50, 55, 59, 64), 0), decoded.instrument)

        assertFalse(ScoreDocumentCodec.looksLikeScoreJson("C | G | Am | F"))
        assertFalse(ScoreDocumentCodec.looksLikeScoreJson("""{"kind":"tab"}"""))
        val badArtJson = encoded.replace("\"chordProgression\"", "\"tablature\"")
        assertTrue(ScoreDocumentCodec.decode(badArtJson).isFailure)
    }

    @Test
    fun tablatureDraftMetadataRoundTripsAndRemainsOptionalForLegacyDocuments() {
        val base = TablatureScore(
            bpm = 120,
            timeSignatureNumerator = 4,
            beatUnit = 4,
            beatsPerBar = 4f,
            ticksPerBeat = 4,
            measureTicks = 16,
            measureCount = 1,
            events = listOf(
                TablatureScoreEvent(1, 0, 4, "PICK", listOf(TablatureNoteEvent(1, 0)))
            )
        ).let { it.withEditedEvents(it.events).getOrThrow() }

        val meta = TablatureDraftMetadata(
            isAiDraft = true,
            sourceAudioUri = "content://audio/solo.wav",
            transcribeCacheId = "cache-123",
            transcribeEditHistoryId = "edit-234"
        )
        val encodedWithMeta = ScoreDocumentCodec.encodeTablature(
            tab = base,
            tuningId = "standard",
            openMidiNotes = listOf(40, 45, 50, 55, 59, 64),
            capo = 0,
            bpm = 120,
            draftMetadata = meta
        )
        val decodedWithMeta = ScoreDocumentCodec.decode(encodedWithMeta).getOrThrow() as ImportedScoreDocument.Tablature
        assertEquals(meta, decodedWithMeta.draftMetadata)
        val oldDraft = encodedWithMeta.replace(",\"transcribeEditHistoryId\":\"edit-234\"", "")
        val decodedOld = ScoreDocumentCodec.decode(oldDraft).getOrThrow() as ImportedScoreDocument.Tablature
        assertEquals(meta.copy(transcribeEditHistoryId = null), decodedOld.draftMetadata)

        val encodedLegacy = ScoreDocumentCodec.encodeTablature(
            tab = base,
            tuningId = "standard",
            openMidiNotes = listOf(40, 45, 50, 55, 59, 64),
            capo = 0,
            bpm = 120
        )
        val decodedLegacy = ScoreDocumentCodec.decode(encodedLegacy).getOrThrow() as ImportedScoreDocument.Tablature
        assertEquals(null, decodedLegacy.draftMetadata)
    }
}
