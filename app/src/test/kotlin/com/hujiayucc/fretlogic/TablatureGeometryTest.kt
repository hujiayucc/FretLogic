package com.hujiayucc.fretlogic

import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.codec.TablatureTechnique.*
import com.hujiayucc.fretlogic.ui.components.*
import com.hujiayucc.fretlogic.ui.pages.*
import com.hujiayucc.fretlogic.ui.score.withTechnique
import kotlin.test.*

class TablatureGeometryTest {
    private fun metrics(dp: Float = 1f, font: Float = 1f) = TabMetrics(dp, 15 * dp * font, 20 * dp * font,
        listOf("H", "P", "T", "Full", "P.M.", "let ring").associateWith {
            TabGlyphSize(it.length * 7 * dp * font, 12 * dp * font)
        }, 15 * dp * font)
    private val arc = TabAnnotation(TabSymbol.ARC, HAMMER, 12, 16, 1, "H")
    private val score = TablatureScore(120, 4, 4, 4f, 4, 16, 2, emptyList(), listOf(1, 2))

    @Test fun instrumentHeaderReservesTheTitleOrAddsASeparateLane() {
        for (dp in listOf(1f, 2.5f, 4f)) for (scale in listOf(1f, 1.5f, 2f)) {
            val number = 16 * dp * scale
            val badge = TabGlyphSize(48 * dp * scale, 12 * dp * scale)
            val chord = 30 * dp * scale
            val unchanged = measureHeader(number, null, chord, 80 * dp, dp, true)
            assertEquals(number, unchanged.titleWidth)
            assertEquals(0f, unchanged.extraHeight)
            val inline = measureHeader(number, badge, chord, 400 * dp, dp, true)
            assertTrue(inline.badgeLeft > number + 6 * dp)
            assertTrue(inline.titleWidth >= inline.badgeLeft + badge.width + 8 * dp)
            val stacked = measureHeader(number, badge, chord, 80 * dp, dp, true)
            assertTrue(stacked.extraHeight > badge.height)
            val layout = metrics(dp, scale)
            val withBadge = placeTabSymbols(emptyList(), layout.copy(headerHeight = layout.headerHeight + stacked.extraHeight))
            assertTrue(withBadge.top > layout.headerHeight + stacked.extraHeight)
        }
    }

    @Test fun twoDigitAndHarmonicWidthsAreReservedAtBothEndsInEveryDensity() {
        for (density in listOf(1f, 1.5f, 3.25f, 4f)) for (font in listOf(1f, 1.5f)) {
            val scale = density * font
            for (kind in listOf(TabSymbol.ARC, TabSymbol.SLIDE, TabSymbol.LEGATO)) {
                val segment = assertNotNull(tabSegment(arc.copy(symbol = kind), 0, 32, 220 * scale, metrics(density, font),
                    { if (it == 12) 35 * scale else 145 * scale }, { tick, _ -> if (tick == 12) 8 * scale else 18 * scale }))
                assertEquals(43 * scale + 2 * density, segment.left, 0.001f)
                assertEquals(127 * scale - 2 * density, segment.right, 0.001f)
                assertFalse(segment.incoming || segment.outgoing)
            }
        }
    }

    @Test fun connectionsAndRangesSplitIntoLocalCoordinatesAcrossThreeSystems() {
        for (symbol in listOf(TabSymbol.ARC, TabSymbol.SLIDE, TabSymbol.LEGATO, TabSymbol.RANGE)) {
            val mark = arc.copy(symbol = symbol, last = 35)
            fun part(row: Int) = tabSegment(mark, row * 16, (row + 1) * 16, 200f, metrics(),
                { tick -> assertTrue(tick / 16 == row); 20f + (tick % 16) * 10f }, { _, _ -> 10f })
            val first = assertNotNull(part(0))
            val middle = assertNotNull(part(1))
            val last = assertNotNull(part(2))
            assertTrue(first.outgoing && !first.incoming && first.right == 198f)
            assertTrue(middle.incoming && middle.outgoing && middle.left == 2f && middle.right == 198f)
            assertTrue(last.incoming && !last.outgoing && last.left == 2f)
            assertEquals(if (symbol == TabSymbol.RANGE) 58f else 38f, last.right)
            assertNull(part(3))
        }
    }

    @Test fun localTechniquesNeverMoveOneStringOrChangeHitTargets() {
        for (dp in listOf(1f, 2.625f, 4f)) for (scale in listOf(1f, 1.5f, 2f)) {
            val m = metrics(dp, scale)
            val plain = placeTabSymbols(emptyList(), m)
            for (string in 1..6) for (symbol in listOf(TabSymbol.ARC, TabSymbol.POINT, TabSymbol.LEGATO,
                TabSymbol.SLIDE, TabSymbol.IN, TabSymbol.OUT)) {
                val mark = arc.copy(symbol = symbol, string = string)
                val g = placeTabSymbols(listOf(TabSegment(mark, 50f, 250f, false, false)), m)
                assertEquals(plain.strings, g.strings)
                g.strings.forEachIndexed { i, y ->
                    assertEquals(i, g.stringIndex(y))
                    if (i > 0) assertEquals(g.stringGap, y - g.strings[i - 1], 0.001f)
                }
                val center = g.symbols.single().y
                if (symbol == TabSymbol.ARC || symbol == TabSymbol.POINT) {
                    val upper = if (string == 1) g.headerHeight else g.strings[string - 2] + m.noteHeight / 2
                    assertTrue(center - m.markHeight / 2 > upper)
                    assertTrue(center + m.markHeight / 2 < g.strings[string - 1])
                }
            }
        }
    }

    @Test fun overlappingStaffMarksOnlyAddSpaceAboveTheSixStrings() {
        val m = metrics(3f, 1.5f)
        fun segment(mark: TabAnnotation) = TabSegment(mark, 50f, 250f, false, false)
        val pull = segment(arc.copy(technique = PULL, label = "P", string = 2))
        val bend = segment(arc.copy(symbol = TabSymbol.BEND, technique = BEND_UP, string = 4, label = "Full"))
        val wave = segment(arc.copy(symbol = TabSymbol.WAVE, technique = VIBRATO))
        val range = segment(arc.copy(symbol = TabSymbol.RANGE, technique = PALM_MUTE, string = 0))
        val g = placeTabSymbols(listOf(pull, bend, wave, range), m)
        fun center(mark: TabSegment) = g.symbols.single { it.segment.mark == mark.mark }.y
        assertTrue(center(range) < center(wave))
        assertTrue(center(wave) < center(bend))
        assertTrue(center(bend) < g.top)
        assertTrue(center(pull) in g.top..g.strings[1])
        val plain = placeTabSymbols(emptyList(), m)
        assertEquals(plain.bottom - plain.top, g.bottom - g.top, 0.001f)
        assertEquals(listOf(0, 1, 0), assignTabLanes(listOf(pull, bend, bend.copy(left = 270f, right = 280f)), 3f).map { it.lane })
    }

    @Test fun pointLabelsFitAfterTheFretAndBeforeAnOutgoingArc() {
        val m = metrics(2f, 1.5f)
        val tap = arc.copy(symbol = TabSymbol.POINT, technique = TAP, label = "T", last = arc.first)
        val marks = listOf(tap, arc)
        val halfInk = 24f
        fun segment(mark: TabAnnotation) = assertNotNull(tabSegment(mark, 0, 32, 500f, m,
            { tick -> if (tick == 12) 100f else 400f }, { _, _ -> halfInk }, afterNote = m.pointWidth(marks)))
        val point = segment(tap)
        assertTrue(point.left > 100f + halfInk)
        assertEquals(m.width(tap), point.right - point.left)
        assertTrue(segment(arc).left > point.right + m.dp)
        val (_, right) = m.reserve(12, halfInk, TabAnnotations(marks, 16))
        assertTrue(100f + right > segment(arc).left)
        val slide = arc.copy(symbol = TabSymbol.OUT, string = 6, label = "")
        assertEquals(0f, m.pointWidth(marks, slide.string))
        val (_, shared) = m.reserve(12, halfInk, TabAnnotations(listOf(tap, slide), 16))
        val (_, separate) = m.reserve(12, halfInk, TabAnnotations(listOf(slide), 16))
        assertEquals(maxOf(separate, halfInk + m.pointWidth(marks) + 3f * m.dp), shared)
    }

    @Test fun durationWavesKeepTheirPitchAndDoNotBleedAcrossTheNextBar() {
        val wave = arc.copy(symbol = TabSymbol.WAVE, technique = VIBRATO_WIDE, last = 15)
        val piece = assertNotNull(tabSegment(wave, 0, 32, 380f, metrics(), { it * 10f }, { _, _ -> 0f },
            endOfValue = { 155f }))
        assertEquals(153f, piece.right)
        for (scale in listOf(1f, 3.25f)) {
            assertEquals(3f * scale, waveOffset(1.75f * scale, 7f * scale, 3f * scale), 0.0001f)
            assertEquals(3f * scale, waveOffset(15.75f * scale, 7f * scale, 3f * scale), 0.0001f)
        }
    }

    @Test fun oldPerNoteMarksAndExplicitSpansShareOneVisualConnection() {
        val a = score.withNoteAt(1, 12, 1, TablatureNoteEvent(1, 12)).getOrThrow()
        val b = a.withNoteAt(2, 0, 1, TablatureNoteEvent(1, 10, "LEGATO_SLIDE")).getOrThrow()
        val slide = tabAnnotations(b).all.single()
        assertFalse(slide.rising)
        assertEquals(TabSymbol.LEGATO, slide.symbol)
        val c = b.withTechniqueSpan(b.noteConnections().single()).getOrThrow()
        assertEquals(listOf(slide), tabAnnotations(c).all)
        val tied = a.withNoteAt(2, 0, 1, TablatureNoteEvent(1, 12, "TIE")).getOrThrow()
        assertEquals("", tabAnnotations(tied).all.single().label)
        val pm = a.withNoteAt(1, 12, 1, TablatureNoteEvent(1, 10, "PALM_MUTE")).getOrThrow()
            .withNoteAt(2, 0, 2, TablatureNoteEvent(2, 10, "PALM_MUTE")).getOrThrow()
        assertEquals(31, tabAnnotations(pm).all.single().last)
    }

    @Test fun inputAndLabelsDistinguishReferencesMutesAndGhostNotes() {
        val ref = TablatureNoteEvent(1, 0, chordReference = true)
        assertEquals("X", ref.displayLabel())
        val dead = ref.withTechnique(DEAD_NOTE)
        assertFalse(dead.chordReference)
        assertEquals("×", dead.displayLabel())
        assertEquals("(24)", TablatureNoteEvent(1, 24, "GHOST_NOTE").displayLabel())
        assertEquals("<12>", TablatureNoteEvent(1, 12, "HARMONIC").displayLabel())
        for (v in listOf("0", "24", "×", "X")) assertTrue(validInlineFret(v, 24))
        for (v in listOf("", "25", "+2", "002", "-1")) assertFalse(validInlineFret(v, 24))
    }

    @Test fun editingAnotherStringAtTheRangeStartDoesNotClaimOrClearIt() {
        val anchor = TablatureNoteEvent(4, 10, "PALM_MUTE")
        val other = TablatureNoteEvent(1, 12)
        val range = TablatureTechniqueSpan("PALM_MUTE", TablaturePosition(1, 12), TablaturePosition(2, 3))
        val original = score.withNoteAt(1, 12, 4, anchor).getOrThrow().withNoteAt(1, 12, 1, other).getOrThrow()
            .withTechniqueSpan(range).getOrThrow()
        val owner = TablatureCellPosition(1, 12, 4)
        val sibling = TablatureCellPosition(1, 12, 1)
        assertEquals(range, original.rangeForEditor(owner.position()))
        assertNull(original.rangeForEditor(sibling.position()))
        val edited = original.editTabCell(sibling, other, 12, other.withTechnique(VIBRATO), false,
            TabTechniqueEdit()).getOrThrow()
        assertEquals(listOf(range), edited.techniqueSpans)
        val cleared = edited.editTabCell(owner, anchor, 12, anchor.withTechnique(PICK), false,
            TabTechniqueEdit(originalRange = range)).getOrThrow()
        assertTrue(cleared.techniqueSpans.isEmpty())
        assertTrue(tabAnnotations(cleared).all.none { it.symbol == TabSymbol.RANGE })
    }

    @Test fun cellSaveMovesLinksClearsThemExplicitlyAndProtectsOtherTechniques() {
        val at = TablatureCellPosition(2, 0, 1)
        val start = TablatureNoteEvent(1, 10)
        val target = TablatureNoteEvent(1, 12, "HAMMER")
        val a = score.withNoteAt(1, 12, 1, start).getOrThrow()
        val b = a.editTabCell(at, null, 0, target, false, TabTechniqueEdit()).getOrThrow()
        assertEquals(arc, tabAnnotations(b).all.single())
        val moved = b.editTabCell(at, target, 4, target, false, TabTechniqueEdit()).getOrThrow()
        assertEquals(4, moved.techniqueSpans.single().end.tick)
        val plain = b.editTabCell(at, target, 0, target.withTechnique(PICK), false, TabTechniqueEdit()).getOrThrow()
        assertTrue(plain.noteConnections().isEmpty())
        assertTrue(a.editTabCell(at, null, 0, target.withTechnique(TIE), false, TabTechniqueEdit()).isFailure)
        val harmonic = TablatureNoteEvent(2, 7, "ARTIFICIAL_HARM", harmonicNodeFret = 19)
        val chord = b.withNoteAt(2, 0, 2, harmonic).getOrThrow()
        val swept = chord.editTabCell(at, target, 0, target.withTechnique(STRUM_UP), true, TabTechniqueEdit()).getOrThrow()
        assertEquals(harmonic, swept.events.last().notes.last())
        assertTrue(chord.editTabCell(at, target, 0, harmonic, false, TabTechniqueEdit()).isFailure)
    }
}
