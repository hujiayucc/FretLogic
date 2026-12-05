package com.hujiayucc.fretlogic.core.theory

import com.hujiayucc.fretlogic.core.theory.codec.ChordSheetTextImporter
import com.hujiayucc.fretlogic.core.theory.model.NoteLetter
import com.hujiayucc.fretlogic.core.theory.model.NoteSpelling
import com.hujiayucc.fretlogic.core.theory.codec.JsonProgressionCodec
import com.hujiayucc.fretlogic.core.theory.codec.RomanOrChordTextProgressionCodec
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.engine.VoicingGenerator
import com.hujiayucc.fretlogic.core.theory.model.ScaleMode
import com.hujiayucc.fretlogic.core.theory.model.TuningPresetId
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ChordSheetTextImporterTest {
    @Test
    fun importsBracketedLyricsChordRowsAndRomanNumeralsInOrder() {
        val result = ChordSheetTextImporter.parse(
            """Verse: [C]Hello [G7]world
               C | G | Am | F
               I - V - vi - IV
               A new day begins"""
        ).getOrThrow()

        assertEquals(
            listOf("C", "G7", "C", "G", "Am", "F", "C", "G", "Am", "F"),
            result.progression.bars.map { it.chord.displayName() }
        )
        assertEquals(3, result.recognizedLines)
        assertEquals(1, result.ignoredLines)
        assertFalse(result.requiresStructureReview)
    }

    @Test
    fun marksRepeatStructureForManualReviewAndUsesSelectedKeyForRomanChords() {
        val result = ChordSheetTextImporter.parse(
            "||: I - V - vi - IV :||",
            keyRoot = NoteSpelling(NoteLetter.G)
        ).getOrThrow()

        assertEquals(listOf("G", "D", "Em", "C"), result.progression.bars.map { it.chord.displayName() })
        assertTrue(result.requiresStructureReview)
    }

    @Test
    fun extendedChordsKeepDefiningTonesWhenParsedVoicedAndRestored() {
        val symbols = mapOf(
            "F♯min11" to setOf(0, 3, 5, 10), "Cmaj11" to setOf(0, 4, 5, 11), "G11" to setOf(0, 4, 5, 10),
            "Am13" to setOf(0, 3, 9, 10), "Cmaj13" to setOf(0, 4, 9, 11),
            "Em(add11)" to setOf(0, 3, 5), "Dmadd9" to setOf(0, 2, 3), "C6/9/E" to setOf(0, 2, 4, 9),
            "D9sus4" to setOf(0, 2, 5, 10), "Cmaj7(#11)" to setOf(0, 4, 6, 11),
            "G7(b9, #11)/B" to setOf(0, 1, 4, 6, 10), "Am7(♭5)" to setOf(0, 3, 6, 10)
        )
        val progression = ChordSheetTextImporter.parse(symbols.keys.joinToString(" | ")).getOrThrow().progression
        val theory = RomanOrChordTextProgressionCodec()
        assertEquals(progression.bars.map { it.chord }, theory.decode(theory.encode(progression)).getOrThrow().bars.map { it.chord })
        assertEquals(progression, JsonProgressionCodec.decode(JsonProgressionCodec.encode(progression)).getOrThrow())
        assertEquals(symbols.size, progression.bars.size)
        val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
        for ((i, symbol) in symbols.keys.withIndex()) {
            val chord = progression.bars[i].chord
            assertEquals(ChordParser.parse(symbol), chord)
            assertEquals(symbols.getValue(symbol), chord.quality.requiredIntervals.map { it.semitones }.toSet(), symbol)
            val shape = VoicingGenerator.generate(chord, tuning, 0, 1).single()
            val notes = shape.strings.mapNotNull { it.midiNote }
            val intervals = notes.map { (it - chord.root.pitchClass.value).mod(12) }.toSet()
            assertTrue(intervals.containsAll(symbols.getValue(symbol)), symbol)
            assertEquals((chord.bass ?: chord.root).pitchClass.value, notes.min().mod(12), symbol)
        }
        val omitted = requireNotNull(ChordParser.parse("F#m11(no5)"))
        assertFalse(omitted.quality.allIntervals().any { it.semitones == 7 })
        val roman = ChordParser.parseRomanNumeral("vi11", NoteSpelling(NoteLetter.A), ScaleMode.MAJOR)
        assertEquals(ChordParser.parse("F#m11"), roman)
        for (name in listOf("G7(b9", "C7(b9,)", "Am(no9)", "C7b99", "F#mx11", "D/Dgarbage")) {
            assertEquals(null, ChordParser.parse(name), name)
        }
    }

    @Test
    fun rejectsTextWithoutRecognizedChordRows() {
        assertTrue(ChordSheetTextImporter.parse("This page only has lyrics").isFailure)
    }

    @Test
    fun distinguishesSoloTabFromOrdinaryChordSheetText() {
        val tab = """
            T
            A
            B 0 2 4 6 8 10 12 14
            P sl. H full bend
            9 11 12 10 8 7
        """.trimIndent()
        assertTrue(ChordSheetTextImporter.looksLikeSingleNoteTab(tab))
        assertEquals(false, ChordSheetTextImporter.looksLikeSingleNoteTab("Verse: [C]hello [G]world\nC | G | Am | F"))
    }
}
