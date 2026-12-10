package com.hujiayucc.fretlogic.core.theory

import com.hujiayucc.fretlogic.core.theory.codec.ScorePageCandidateInput
import com.hujiayucc.fretlogic.core.theory.codec.ScorePageLineToken
import com.hujiayucc.fretlogic.core.theory.codec.ScorePageOrdering
import com.hujiayucc.fretlogic.core.theory.codec.TablatureImageImporter
import com.hujiayucc.fretlogic.core.theory.codec.TablatureOcrToken
import com.hujiayucc.fretlogic.core.theory.codec.TablatureStaffSystem
import kotlin.test.Test
import kotlin.test.assertEquals

class ScorePageOrderingTest {
    private fun staffBlock(topY: Float = 400f, botY: Float = 500f): TablatureStaffSystem {
        val step = (botY - topY) / 5f
        return TablatureStaffSystem(
            stringLineY = (0..5).map { topY + it * step },
            measureBoundariesX = listOf(120f, 820f, 1520f)
        )
    }

    @Test
    fun sortsUnorderedFractionAndKeywordPagesWhileIgnoringTimeSignaturesAndNumberedNotationRows() {
        val sys = listOf(staffBlock(400f, 500f), staffBlock(1600f, 1700f))
        // Scrambled input order: Page 3, Page 1, Page 2
        val page3 = ScorePageCandidateInput(
            originalIndex = 0,
            pageWidth = 1654f,
            pageHeight = 2339f,
            staffSystems = sys,
            wholePageText = "4/4 1/2 full",
            lineTokens = listOf(
                ScorePageLineToken("4/4", 160f, 410f, 195f, 470f),
                ScorePageLineToken("3/3", 1480f, 2240f, 1540f, 2270f)
            )
        )
        val page1 = ScorePageCandidateInput(
            originalIndex = 1,
            pageWidth = 1654f,
            pageHeight = 2339f,
            staffSystems = sys,
            wholePageText = "Title\n= 80\n4/4",
            lineTokens = listOf(
                ScorePageLineToken("4/4", 160f, 410f, 195f, 470f),
                ScorePageLineToken("Page 1 / 3", 740f, 2235f, 900f, 2265f)
            )
        )
        val page2 = ScorePageCandidateInput(
            originalIndex = 2,
            pageWidth = 1654f,
            pageHeight = 2339f,
            staffSystems = sys,
            wholePageText = "1/2",
            lineTokens = listOf(
                ScorePageLineToken("1/2", 600f, 360f, 640f, 382f),
                ScorePageLineToken("2/3", 1480f, 2240f, 1540f, 2270f)
            )
        )

        val sorted = ScorePageOrdering.sortPages(listOf(page3, page1, page2))
        assertEquals(listOf(1, 2, 0), sorted.map { it.first.originalIndex })
        assertEquals(listOf(1, 2, 3), sorted.map { it.second.pageNumber })
    }

    @Test
    fun handlesStandaloneFooterDigitsIgnoringNumberedNotationRowsAndUnnumberedOpeningPage() {
        val sys = listOf(staffBlock(450f, 550f), staffBlock(1500f, 1600f))
        // Two-page score where page 2 is selected first and NumberedNotation digits '3','5','2' sit below staff
        val p2 = ScorePageCandidateInput(
            originalIndex = 0,
            pageWidth = 1654f,
            pageHeight = 2339f,
            staffSystems = sys,
            wholePageText = "3 5 2 3 5 2",
            lineTokens = listOf(
                ScorePageLineToken("3", 200f, 1680f, 220f, 1710f),
                ScorePageLineToken("5", 260f, 1680f, 280f, 1710f),
                ScorePageLineToken("2", 320f, 1680f, 340f, 1710f),
                // Standalone bottom-center page '2'
                ScorePageLineToken("2", 815f, 2190f, 839f, 2225f)
            )
        )
        // Page 1 has no printed page number but contains tempo & time signature
        val p1 = ScorePageCandidateInput(
            originalIndex = 1,
            pageWidth = 1654f,
            pageHeight = 2339f,
            staffSystems = sys,
            wholePageText = "Intro\n= 72\n4/4",
            lineTokens = listOf(
                ScorePageLineToken("1", 122f, 415f, 140f, 435f),
                ScorePageLineToken("4/4", 160f, 460f, 195f, 520f)
            )
        )

        val sorted = ScorePageOrdering.sortPages(listOf(p2, p1))
        assertEquals(listOf(1, 0), sorted.map { it.first.originalIndex })
    }

    @Test
    fun mergesMultiPageTablaturePreviewsInOrder() {
        val sys = TablatureStaffSystem(
            stringLineY = listOf(100f, 112f, 124f, 136f, 148f, 160f),
            measureBoundariesX = listOf(50f, 450f)
        )
        val p1 = TablatureImageImporter.parse(
            tokens = listOf(TablatureOcrToken("5", 100f, 110f, 112f, 114f)),
            systems = listOf(sys),
            bpm = 84,
            ticksPerBeat = 8
        ).getOrThrow()
        val p2 = TablatureImageImporter.parse(
            tokens = listOf(TablatureOcrToken("7", 100f, 110f, 112f, 114f)),
            systems = listOf(sys),
            bpm = 96,
            ticksPerBeat = 8
        ).getOrThrow()

        val merged = TablatureImageImporter.mergePages(listOf(p1, p2)).getOrThrow()
        assertEquals(84, merged.score.bpm)
        assertEquals(2, merged.score.measureCount)
        assertEquals(listOf(5, 7), merged.score.events.flatMap { it.notes }.map { it.fret })
        assertEquals(listOf(1, 2), merged.score.events.filter { it.notes.isNotEmpty() }.map { it.measure })
    }
}
