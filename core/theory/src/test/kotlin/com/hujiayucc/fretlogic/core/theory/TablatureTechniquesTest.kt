package com.hujiayucc.fretlogic.core.theory

import com.hujiayucc.fretlogic.core.theory.codec.*
import kotlin.test.*

class TablatureTechniquesTest {
    private val from = TablaturePosition(1, 8, 1)
    private val to = TablaturePosition(2, 0, 1)
    private val hammer = TablatureTechniqueSpan("HAMMER", from, to)
    private val range = TablatureTechniqueSpan("PALM_MUTE", from.copy(stringNumber = null), TablaturePosition(2, 8))
    private val blank = TablatureScore(120, 4, 4, 4f, 4, 16, 2, emptyList(), listOf(2))
    private val base = blank.withNoteAt(1, 8, 1, TablatureNoteEvent(1, 10)).getOrThrow()
        .withNoteAt(2, 0, 1, TablatureNoteEvent(1, 12, "HAMMER")).getOrThrow()
    private val score = base.withTechniqueSpan(hammer).getOrThrow().withTechniqueSpan(range).getOrThrow()

    @Test fun everyTechniqueRoundTripsAndMissingFieldsRemainOptional() {
        for (technique in TablatureTechnique.entries) {
            val note = TablatureNoteEvent(2, 12, technique.wireId)
            val doc = blank.withNoteAt(1, 4, 2, note).getOrThrow()
            val json = ScoreDocumentCodec.encodeTablature(doc, "standard", listOf(40,45,50,55,59,64), 2, 120)
            assertFalse("harmonicNodeFret" in json || "techniqueSpans" in json)
            assertEquals(doc, assertIs<ImportedScoreDocument.Tablature>(ScoreDocumentCodec.decode(json).getOrThrow()).score)
        }
    }

    @Test fun clipboardMovesOnlyCompleteSpansAndDeletionDoesNotRelinkTheTarget() {
        val clipboard = score.copyMeasures(setOf(1, 2)).getOrThrow()
        val inserted = score.withInsertedMeasuresAfter(0, clipboard).getOrThrow()
        assertEquals(4, inserted.techniqueSpans.size)
        assertEquals(setOf(1, 3), inserted.techniqueSpans.map { it.start.measure }.toSet())
        assertEquals(score.techniqueSpans, inserted.withoutMeasures(setOf(1, 2)).getOrThrow().techniqueSpans)
        assertEquals(score.techniqueSpans, blank.withReplacedMeasuresFrom(1, clipboard).getOrThrow().techniqueSpans)
        val partial = score.copyMeasures(setOf(2)).getOrThrow()
        assertTrue(partial.techniqueSpans.isEmpty())
        assertEquals("PICK", partial.slices.single().events.single().notes.single().art)
        val deleted = score.withNoteAt(1, 8, 1, null).getOrThrow()
        assertTrue(deleted.noteConnections().isEmpty())
        assertEquals(listOf(range), deleted.techniqueSpans)
        assertTrue(score.withClearedMeasures(setOf(1)).getOrThrow().techniqueSpans.isEmpty())
    }

    @Test fun editsAndMeterChangesTrackTheActualNoteAfterRoundingCollisions() {
        val moved = score.withMovedNote(1, 8, 1, 1, 9, TablatureNoteEvent(1, 10)).getOrThrow()
        assertEquals(9, moved.noteConnections().single().start.tick)
        assertEquals(10, moved.withInsertedBeat(1, 4).getOrThrow().noteConnections().single().start.tick)
        assertEquals(8, moved.withoutBeat(1, 4).getOrThrow().noteConnections().single().start.tick)
        val dense = moved.withNoteAt(1, 8, 1, TablatureNoteEvent(1, 9)).getOrThrow()
        val scaled = dense.withTimeSignature(1, 4).getOrThrow()
        assertEquals(3, scaled.noteConnections().single().start.tick)
        val pasted = blank.withTimeSignature(1, 4).getOrThrow()
            .withReplacedMeasuresFrom(1, dense.copyMeasures(setOf(1, 2)).getOrThrow()).getOrThrow()
        assertEquals(scaled.techniqueSpans, pasted.techniqueSpans)
    }

    @Test fun invalidConnectionsAreRejectedAndLegacyTargetsAreInferredOnlyOnce() {
        assertEquals(listOf(hammer), base.noteConnections())
        assertEquals(listOf(hammer), score.noteConnections())
        assertTrue(base.withTechniqueSpan(hammer.copy(art = "TIE")).isFailure)
        assertTrue(base.withTechniqueSpan(hammer.copy(start = to)).isFailure)
        assertTrue(base.withTechniqueSpan(hammer.copy(start = from.copy(stringNumber = 2))).isFailure)
        assertTrue(base.withTechniqueSpan(hammer.copy(end = to.copy(tick = 3))).isFailure)
        assertEquals("PALM_MUTE", score.performanceEvents().first { it.notes.isNotEmpty() }.notes.single().art)
        assertEquals("HAMMER", score.performanceEvents().last().notes.single().art)
    }
}
