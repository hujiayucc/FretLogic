package com.hujiayucc.fretlogic

import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.ui.components.SweepArrowDirection
import com.hujiayucc.fretlogic.ui.components.assignSweepLanes
import com.hujiayucc.fretlogic.ui.components.connectedSweepSpans
import com.hujiayucc.fretlogic.ui.components.displayLabel
import com.hujiayucc.fretlogic.ui.components.effectiveSweepArt
import com.hujiayucc.fretlogic.ui.components.mapBarTapToTimelineX
import com.hujiayucc.fretlogic.ui.components.mapContentXToTick
import com.hujiayucc.fretlogic.ui.components.tablatureRows
import com.hujiayucc.fretlogic.ui.components.techniqueSuffix
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TablatureRowsTest {
    @Test fun narrowScreensWrapWithinPrintedSystemsAndKeepTheirLastMeasure() {
        val measures = listOf(20f, 30f, 40f, 25f, 95f, 30f)
        val ends = listOf(3, 4, 6)
        assertEquals(listOf(0..2, 3..3, 4..5), tablatureRows(measures, ends, 150f))
        assertEquals(listOf(0..1, 2..2, 3..3, 4..4, 5..5), tablatureRows(measures, ends, 50f))
    }

    @Test fun scoresWithoutImageLayoutWrapUsingAvailableWidth() {
        assertEquals(listOf(0..2, 3..5, 6..6), tablatureRows(List(7) { 20f }, emptyList(), 60f))
    }

    @Test fun lastBarTapUsesDrawnContentWidthAndClampsTrailingSpace() {
        val barWidth = 200f
        val contentWidth = 100f
        assertEquals(150f, mapBarTapToTimelineX(localX = 75f, contentWidth = contentWidth, barWidth = barWidth), 0.001f)
        assertEquals(barWidth, mapBarTapToTimelineX(localX = 450f, contentWidth = contentWidth, barWidth = barWidth), 0.001f)
        assertEquals(0f, mapBarTapToTimelineX(localX = -10f, contentWidth = contentWidth, barWidth = barWidth), 0.001f)
    }

    @Test fun contentXMapsAcrossNonlinearOnsetColumnsAndReachesTailSubdivisions() {
        val displayTicks = FloatArray(16) { Float.NaN }
        displayTicks[0] = 20f
        displayTicks[8] = 80f
        val barWidth = 140f

        assertEquals(0, mapContentXToTick(20f, barWidth, displayTicks, 16))
        assertEquals(4, mapContentXToTick(50f, barWidth, displayTicks, 16))
        assertEquals(8, mapContentXToTick(80f, barWidth, displayTicks, 16))
        assertEquals(15, mapContentXToTick(barWidth, barWidth, displayTicks, 16))

        val emptyDisplay = FloatArray(16) { Float.NaN }
        assertEquals(0, mapContentXToTick(0f, 100f, emptyDisplay, 16))
        assertTrue(mapContentXToTick(98f, 100f, emptyDisplay, 16) >= 14)
    }

    @Test fun strumArrowsPointUpForDownStrumAndDownForUpStrumAndConnectAcrossSimultaneousStrings() {
        // String 1 is at the top of TAB and string 6 at the bottom:
        // STRUM_DOWN sweeps 6->1 (upward ↑), STRUM_UP sweeps 1->6 (downward ↓).
        assertEquals("↑", techniqueSuffix("STRUM_DOWN"))
        assertEquals("↓", techniqueSuffix("STRUM_UP"))
        assertEquals("↗", techniqueSuffix("ARP_ROLL"))
        assertEquals("↘", techniqueSuffix("ARP_DOWN"))

        val downStrumNotes = listOf(
            TablatureNoteEvent(1, 0, art = "STRUM_DOWN", chordReference = true),
            TablatureNoteEvent(2, 0, art = "STRUM_DOWN", chordReference = true),
            TablatureNoteEvent(4, 2, art = "STRUM_DOWN")
        )
        val downEvent = TablatureScoreEvent(1, 0, 4, "CHORD", downStrumNotes)
        val downSpans = connectedSweepSpans(downEvent)
        assertEquals(1, downSpans.size)
        val downSpan = downSpans.single()
        assertEquals(SweepArrowDirection.UP, downSpan.direction)
        assertFalse(downSpan.wavy)
        assertEquals(1, downSpan.topString)
        assertEquals(4, downSpan.bottomString)
        assertEquals(setOf(1, 2, 4), downSpan.stringNumbers)
        // Individual mini arrows are suppressed once merged into a connected span.
        assertEquals("X", downStrumNotes[0].displayLabel(effectiveSweepArt(downEvent, downStrumNotes[0]), suppressSweepSuffix = true))
        assertEquals("2", downStrumNotes[2].displayLabel(effectiveSweepArt(downEvent, downStrumNotes[2]), suppressSweepSuffix = true))

        val upStrumEvent = TablatureScoreEvent(
            1, 4, 4, "CHORD",
            listOf(
                TablatureNoteEvent(1, 0, art = "STRUM_UP", chordReference = true),
                TablatureNoteEvent(3, 0, art = "STRUM_UP", chordReference = true)
            )
        )
        val upSpan = connectedSweepSpans(upStrumEvent).single()
        assertEquals(SweepArrowDirection.DOWN, upSpan.direction)
        assertFalse(upSpan.wavy)
        assertEquals(1, upSpan.topString)
        assertEquals(3, upSpan.bottomString)

        val arpEvent = TablatureScoreEvent(
            1, 8, 4, "CHORD",
            listOf(
                TablatureNoteEvent(2, 1, art = "ARP_ROLL"),
                TablatureNoteEvent(5, 3, art = "ARP_ROLL")
            )
        )
        val arpSpan = connectedSweepSpans(arpEvent).single()
        assertEquals(SweepArrowDirection.UP, arpSpan.direction)
        assertTrue(arpSpan.wavy)

        // Single-string sweep keeps its corrected suffix and does not create a multi-string span.
        val singleNote = TablatureNoteEvent(1, 0, art = "STRUM_DOWN", chordReference = true)
        val singleEvent = TablatureScoreEvent(1, 12, 4, "STRUM_DOWN", listOf(singleNote))
        assertTrue(connectedSweepSpans(singleEvent).isEmpty())
        assertEquals("X↑", singleNote.displayLabel(effectiveSweepArt(singleEvent, singleNote), suppressSweepSuffix = false))

        // Overlapping opposite-direction sweeps on the same tick occupy separate lanes.
        val overlapping = TablatureScoreEvent(
            1, 0, 4, "CHORD",
            listOf(
                TablatureNoteEvent(1, 0, art = "STRUM_DOWN"),
                TablatureNoteEvent(4, 2, art = "STRUM_DOWN"),
                TablatureNoteEvent(2, 0, art = "STRUM_UP"),
                TablatureNoteEvent(5, 2, art = "STRUM_UP")
            )
        )
        val lanes = assignSweepLanes(connectedSweepSpans(overlapping))
        assertEquals(listOf(0, 1), lanes.map { it.second })
    }
}
