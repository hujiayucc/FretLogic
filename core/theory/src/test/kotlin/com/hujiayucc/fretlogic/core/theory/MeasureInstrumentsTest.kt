package com.hujiayucc.fretlogic.core.theory

import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.model.InstrumentId.*
import com.hujiayucc.fretlogic.core.theory.model.Progression
import com.hujiayucc.fretlogic.core.theory.model.ProgressionBar
import kotlin.test.*

class MeasureInstrumentsTest {
    private val open = listOf(40, 45, 50, 55, 59, 64)
    private val empty = TablatureScore(120, 4, 4, 4f, 4, 16, 4, emptyList(), listOf(4))
        .withEditedEvents(emptyList()).getOrThrow()
    private val pair = listOf(ELECTRIC_CLEAN, FINGERSTYLE_BASS)
    private val tab = empty.withMeasureInstruments(setOf(2), listOf(NYLON_CLASSICAL))
        .withMeasureInstruments(setOf(4), pair.reversed() + ELECTRIC_CLEAN)

    private fun encode(score: TablatureScore) = ScoreDocumentCodec.encodeTablature(score, "standard", open, 0, 120)
    private fun decode(json: String) = (ScoreDocumentCodec.decode(json).getOrThrow() as ImportedScoreDocument.Tablature).score

    @Test fun legacyEmptyAndExplicitMeasuresRoundTrip() {
        val legacy = encode(empty)
        assertFalse("measureInstruments" in legacy)
        assertEquals(empty, decode(legacy))
        assertEquals(empty, decode(legacy.dropLast(1) + ""","measureInstruments":[{"measure":1,"instruments":[]}]}"""))
        assertEquals(tab, decode(encode(tab)))
        assertEquals(pair, tab.instrumentsAt(4))
        assertTrue(tab.instrumentsAt(3).isEmpty())
        assertEquals(empty, tab.withMeasureInstruments(setOf(2, 4), emptyList()))
        val json = encode(tab)
        assertTrue(ScoreDocumentCodec.decode(json.replace("NYLON_CLASSICAL", "UNKNOWN")).isFailure)
        for (number in listOf(0, 2, 5)) {
            assertTrue(ScoreDocumentCodec.decode(json.replace("\"measure\":4", "\"measure\":$number")).isFailure)
        }
    }

    @Test fun chordBarSelectionsPreserveExplicitAndGlobalDefaults() {
        val bar = ProgressionBar("one", ChordParser.parse("C")!!)
        val progression = Progression(id = "song", bars = listOf(bar, bar.copy(id = "two", instruments = pair)))
        val encoded = ScoreDocumentCodec.encodeProgression(progression, "standard", open, 0, 120)
        val legacy = encoded.replace(",\"instruments\":[]", "")
        for (json in listOf(legacy, encoded)) {
            assertEquals(progression, assertIs<ImportedScoreDocument.ChordSheet>(
                ScoreDocumentCodec.decode(json).getOrThrow()).progression)
        }
        assertTrue(ScoreDocumentCodec.decode(encoded.replace("ELECTRIC_CLEAN", "UNKNOWN")).isFailure)
    }

    @Test fun clipboardMovesAndReplacesEmptyAssignmentsEvenAcrossMeters() {
        val clip = tab.copyMeasures(setOf(1, 4)).getOrThrow()
        val inserted = tab.withInsertedMeasuresAfter(1, clip).getOrThrow()
        assertEquals(listOf(3, 4, 6), inserted.measureInstruments.map { it.measure })
        assertEquals(tab, inserted.withoutMeasures(setOf(2, 3)).getOrThrow())
        val pasted = tab.withTimeSignature(3, 4).getOrThrow().withReplacedMeasuresFrom(2, clip).getOrThrow()
        assertEquals(emptyList(), pasted.instrumentsAt(2))
        assertEquals(pair, pasted.instrumentsAt(3))
        assertEquals(pair, pasted.withClearedMeasures(setOf(3)).getOrThrow().instrumentsAt(3))
        assertTrue(tab.withoutMeasures((1..4).toSet()).getOrThrow().measureInstruments.isEmpty())
        val page = TablatureImportPreview(tab, 0)
        val merged = TablatureImageImporter.mergePages(listOf(page, page)).getOrThrow().score
        assertEquals(listOf(2, 4, 6, 8), merged.measureInstruments.map { it.measure })
    }
}
