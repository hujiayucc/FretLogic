package com.hujiayucc.fretlogic

import com.hujiayucc.fretlogic.ui.score.recognition.TablaturePixelAnalyzer
import com.hujiayucc.fretlogic.ui.score.recognition.clampMeasureScanRange
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class TablaturePixelAnalyzerTest {
    private class SyntheticTabCanvas(
        val width: Int = 640,
        val height: Int = 400
    ) {
        val luma = IntArray(width * height) { 255 }

        fun fillRect(x0: Int, y0: Int, x1: Int, y1: Int, value: Int) {
            for (y in y0.coerceIn(0, height - 1)..y1.coerceIn(0, height - 1)) {
                for (x in x0.coerceIn(0, width - 1)..x1.coerceIn(0, width - 1)) {
                    luma[y * width + x] = minOf(luma[y * width + x], value)
                }
            }
        }

        fun drawLine(x0: Int, y0: Int, x1: Int, y1: Int, value: Int, radius: Int = 0) {
            val steps = maxOf(abs(x1 - x0), abs(y1 - y0)).coerceAtLeast(1)
            for (s in 0..steps) {
                val x = (x0 + (x1 - x0) * s.toFloat() / steps).roundToInt()
                val y = (y0 + (y1 - y0) * s.toFloat() / steps).roundToInt()
                fillRect(x - radius, y - radius, x + radius, y + radius, value)
            }
        }

        fun drawOvalRing(cx: Int, cy: Int, rx: Int, ry: Int, value: Int) {
            for (y in (cy - ry - 2)..(cy + ry + 2)) {
                if (y !in 0 until height) continue
                for (x in (cx - rx - 2)..(cx + rx + 2)) {
                    if (x !in 0 until width) continue
                    val nx = (x - cx) / rx.toFloat()
                    val ny = (y - cy) / ry.toFloat()
                    val dist = nx * nx + ny * ny
                    if (dist in 0.78f..1.18f) {
                        luma[y * width + x] = minOf(luma[y * width + x], value)
                    }
                }
            }
        }

        fun drawSixLineStaff(lines: List<Int>, x0: Int, barlinesX: List<Int>) {
            val x1 = barlinesX.last()
            for (ly in lines) {
                fillRect(x0, ly, x1, ly, 140)
            }
            for (bx in barlinesX) {
                fillRect(bx, lines.first(), bx, lines.last(), 40)
            }
        }
    }

    @Test
    fun aDigitAndItsStemDoNotSplitTheBar() {
        val canvas = SyntheticTabCanvas()
        val lines = (0..5).map { 120 + it * 20 }
        canvas.drawSixLineStaff(lines, 60, listOf(60, 330, 580))
        canvas.fillRect(210, 120, 211, 126, 20)
        canvas.fillRect(210, 131, 211, 252, 20)
        // A genuine continuous barline may also extend below the staff.
        canvas.fillRect(330, 220, 330, 250, 20)
        val system = TablaturePixelAnalyzer.detectSystems(canvas.luma, canvas.width, canvas.height).systems.single()
        assertEquals(listOf(60f, 330f, 580f), system.measureBoundariesX)
    }

    @Test
    fun detectsSystemsRhythmsCirclesSlashesAndNoteSlots() {
        val canvas = SyntheticTabCanvas()
        val lines = listOf(120, 140, 160, 180, 200, 220)
        canvas.drawSixLineStaff(lines, 60, listOf(60, 260, 420, 580))

        // Clef/TAB block at left edge of system
        canvas.fillRect(72, 134, 92, 206, 20)

        // Measure 1: opening 16th rest
        canvas.fillRect(108, 148, 116, 182, 15)

        // Measure 1: note 1 (s5), diagonal slash (s3), note 2 (s4)
        canvas.fillRect(145, 193, 155, 207, 10)
        canvas.fillRect(205, 173, 215, 187, 10)
        canvas.drawLine(175, 167, 185, 153, 15, radius = 1)

        // Two 16th-note stems below staff + double beams
        canvas.fillRect(149, 222, 151, 268, 20)
        canvas.fillRect(209, 222, 211, 268, 20)
        canvas.fillRect(149, 258, 211, 260, 20)
        canvas.fillRect(149, 266, 211, 268, 20)

        // Measure 2: circled half-note double stop (s2 + s3) with stem below staff
        canvas.drawOvalRing(340, 150, 22, 22, 25)
        canvas.fillRect(335, 134, 345, 146, 10)
        canvas.fillRect(335, 154, 345, 166, 10)
        canvas.fillRect(339, 222, 341, 254, 20)

        // Measure 3: circled whole note (s2) with no stem
        canvas.drawOvalRing(500, 140, 16, 16, 25)
        canvas.fillRect(496, 134, 504, 146, 10)

        val layout = TablaturePixelAnalyzer.detectSystems(canvas.luma, canvas.width, canvas.height)
        assertEquals(1, layout.systems.size)
        val system = layout.systems.single()
        assertEquals(listOf(60f, 260f, 420f, 580f), system.measureBoundariesX)

        val m1 = TablaturePixelAnalyzer.analyzeMeasure(
            luma = canvas.luma,
            width = canvas.width,
            height = canvas.height,
            system = system,
            measureNumber = 1,
            leftBoundary = system.measureBoundariesX[0],
            rightBoundary = system.measureBoundariesX[1],
            isFirstInSystem = true,
            isLastInSystem = false,
            headerCeilingY = layout.headerCeilingsY.single()
        )
        assertEquals(0.25f, m1.measureHint.openingRestBeats)
        assertEquals(listOf(5, 4), m1.noteSlots.sortedBy { it.origLeft }.map { it.stringNumber })
        assertEquals(listOf(0.25f, 0.25f), m1.measureHint.stems.map { it.beats })
        assertTrue(m1.techniqueHints.any { it.art == "SLIDE" && it.stringNumber == 3 })

        val m2 = TablaturePixelAnalyzer.analyzeMeasure(
            luma = canvas.luma,
            width = canvas.width,
            height = canvas.height,
            system = system,
            measureNumber = 2,
            leftBoundary = system.measureBoundariesX[1],
            rightBoundary = system.measureBoundariesX[2],
            isFirstInSystem = false,
            isLastInSystem = false,
            headerCeilingY = layout.headerCeilingsY.single()
        )
        val m2Strings = m2.noteSlots
            .sortedWith(compareBy({ it.origLeft }, { it.stringNumber }))
            .map { it.stringNumber }
        assertEquals(listOf(2, 3), m2Strings)
        assertEquals(listOf(2.0f), m2.measureHint.stems.map { it.beats })

        val m3 = TablaturePixelAnalyzer.analyzeMeasure(
            luma = canvas.luma,
            width = canvas.width,
            height = canvas.height,
            system = system,
            measureNumber = 3,
            leftBoundary = system.measureBoundariesX[2],
            rightBoundary = system.measureBoundariesX[3],
            isFirstInSystem = false,
            isLastInSystem = true,
            headerCeilingY = layout.headerCeilingsY.single()
        )
        assertEquals(listOf(2), m3.noteSlots.map { it.stringNumber })
        assertNotNull(m3.measureHint.wholeNoteX)
    }

    @Test
    fun detectsSixLineStaffWhenOnePrintedLineIsLightGray() {
        val canvas = SyntheticTabCanvas()
        val lines = listOf(120, 140, 160, 180, 200, 220)
        for (line in lines) {
            val value = if (line == 160) 190 else 140
            canvas.fillRect(60, line, 580, line, value)
        }
        for (barline in listOf(60, 260, 420, 580)) {
            canvas.fillRect(barline, lines.first(), barline, lines.last(), 40)
        }

        val layout = TablaturePixelAnalyzer.detectSystems(canvas.luma, canvas.width, canvas.height)

        assertEquals(1, layout.systems.size)
        assertEquals(lines.map(Int::toFloat), layout.systems.single().stringLineY)
        assertEquals(listOf(60f, 260f, 420f, 580f), layout.systems.single().measureBoundariesX)
    }

    @Test
    fun stripsInternalVerticalStemsWhenNoStemsAppearBelowStaff() {
        val canvas = SyntheticTabCanvas()
        val lines = listOf(120, 140, 160, 180, 200, 220)
        canvas.drawSixLineStaff(lines, 60, listOf(60, 580))

        // Real note box on string 2 + thin vertical stem crossing inside strings 3..5 (no stem below staff)
        canvas.fillRect(200, 133, 210, 147, 10)
        canvas.fillRect(205, 165, 206, 212, 20)

        val layout = TablaturePixelAnalyzer.detectSystems(canvas.luma, canvas.width, canvas.height)
        val system = layout.systems.single()
        val res = TablaturePixelAnalyzer.analyzeMeasure(
            luma = canvas.luma,
            width = canvas.width,
            height = canvas.height,
            system = system,
            measureNumber = 1,
            leftBoundary = system.measureBoundariesX[0],
            rightBoundary = system.measureBoundariesX[1],
            isFirstInSystem = true,
            isLastInSystem = true,
            headerCeilingY = layout.headerCeilingsY.single()
        )
        assertEquals(listOf(2), res.noteSlots.map { it.stringNumber })
    }

    @Test
    fun extractsSlurArcsDeadNoteCrossesBendsAndContextAwareSlidesWithoutOcrLetters() {
        val canvas = SyntheticTabCanvas()
        val lines = listOf(120, 140, 160, 180, 200, 220)
        canvas.drawSixLineStaff(lines, 60, listOf(60, 580))

        // 1) Dead-note X on string 4 at x=120..132
        canvas.drawLine(120, 172, 132, 188, 15, radius = 0)
        canvas.drawLine(120, 188, 132, 172, 15, radius = 0)

        // 2) Two note glyphs on string 3 connected ONLY by an arch slur (⌒) above string 3 (no H/P letter)
        canvas.fillRect(180, 153, 190, 167, 10)
        canvas.fillRect(225, 153, 235, 167, 10)
        // Thin curved cap arch spanning x=186..230 cleanly above note boxes on string 3 (y=143..150)
        for (x in 186..230) {
            val t = (x - 208f) / 22f
            val y = (143f + 6f * t * t).roundToInt()
            canvas.fillRect(x, y, x, y + 1, 15)
        }

        // 3) Trailing diagonal slide-out '\' right after note on string 5 (x=290..300)
        canvas.fillRect(272, 193, 282, 207, 10)
        canvas.drawLine(287, 193, 297, 207, 15, radius = 0)

        // 4) Bend arrow above staff rising from x=380 into header (y=75..112)
        canvas.fillRect(376, 133, 386, 147, 10)
        canvas.drawLine(385, 118, 398, 76, 15, radius = 0)
        canvas.drawLine(394, 82, 398, 76, 15, radius = 0)
        canvas.drawLine(402, 82, 398, 76, 15, radius = 0)

        val layout = TablaturePixelAnalyzer.detectSystems(canvas.luma, canvas.width, canvas.height)
        val system = layout.systems.single()
        val res = TablaturePixelAnalyzer.analyzeMeasure(
            luma = canvas.luma,
            width = canvas.width,
            height = canvas.height,
            system = system,
            measureNumber = 1,
            leftBoundary = system.measureBoundariesX[0],
            rightBoundary = system.measureBoundariesX[1],
            isFirstInSystem = true,
            isLastInSystem = true,
            headerCeilingY = layout.headerCeilingsY.single()
        )
        assertTrue(res.noteSlots.any { it.stringNumber == 4 && it.preclassifiedText == "X" })
        assertTrue(res.techniqueHints.any { it.art == "SLUR_ARC" && it.spanEndX != null })
        assertTrue(res.techniqueHints.any { it.art == "SLIDE_OUT" && it.stringNumber == 5 })
        assertTrue(res.techniqueHints.any { it.art == "BEND_UP" && it.spanEndX != null })
    }

    @Test
    fun mergesDoubleBarlinesTrimsTrailingStrumLegendConfirmsRestBarsAndPreservesWavyRolls() {
        val canvas = SyntheticTabCanvas()
        val lines = listOf(120, 140, 160, 180, 200, 220)
        // Double barline at x=280 and x=300 (<= 2.2 * sp = 44px -> collapsed to 1 boundary)
        // Followed by measure 2 (300..440), then double bar at 440..456 + 4 arrow shafts in legend box (456..580)
        canvas.drawSixLineStaff(lines, 60, listOf(60, 280, 300, 440, 456, 580))

        // Measure 1 (60..280): pure inter-string rest dashes '— —'
        canvas.fillRect(110, 149, 132, 151, 15)
        canvas.fillRect(190, 149, 212, 151, 15)

        // Measure 2 (300..440): continuous vertical wavy strum roll crossing strings 1..6
        val rollPts = listOf(360 to 124, 364 to 142, 356 to 160, 364 to 178, 356 to 196, 360 to 214)
        for ((start, end) in rollPts.zipWithNext()) {
            canvas.drawLine(start.first, start.second, end.first, end.second, 15)
        }

        // Trailing strum legend box (456..580): 4 tall vertical arrow shafts inside lines 1..6 (88% height, not barlines)
        for (ax in listOf(480, 505, 530, 555)) {
            canvas.fillRect(ax, 126, ax + 1, 214, 15)
            canvas.drawLine(ax - 4, 132, ax, 126, 15)
            canvas.drawLine(ax + 4, 132, ax, 126, 15)
        }

        val layout = TablaturePixelAnalyzer.detectSystems(canvas.luma, canvas.width, canvas.height)
        val system = layout.systems.single()
        // Double barlines merged & trailing 4-arrow legend trimmed -> exact 2 musical bars
        assertEquals(3, system.measureBoundariesX.size)

        val m1 = TablaturePixelAnalyzer.analyzeMeasure(
            luma = canvas.luma,
            width = canvas.width,
            height = canvas.height,
            system = system,
            measureNumber = 1,
            leftBoundary = system.measureBoundariesX[0],
            rightBoundary = system.measureBoundariesX[1],
            isFirstInSystem = true,
            isLastInSystem = false,
            headerCeilingY = layout.headerCeilingsY.single()
        )
        assertTrue(m1.noteSlots.isEmpty())
        assertTrue(m1.measureHint.isConfirmedRest)

        val m2 = TablaturePixelAnalyzer.analyzeMeasure(
            luma = canvas.luma,
            width = canvas.width,
            height = canvas.height,
            system = system,
            measureNumber = 2,
            leftBoundary = system.measureBoundariesX[1],
            rightBoundary = system.measureBoundariesX[2],
            isFirstInSystem = false,
            isLastInSystem = true,
            headerCeilingY = layout.headerCeilingsY.single()
        )
        assertTrue(m2.noteSlots.any { it.preclassifiedText == "X" })
    }

    @Test
    fun detectsAndStripsChordDiagramsExtractsBaseFretAndSkipsTabTimeSigAndRestDash() {
        val canvas = SyntheticTabCanvas(width = 760, height = 480)
        val lines = listOf(220, 240, 260, 280, 300, 320)
        canvas.drawSixLineStaff(lines, 60, listOf(60, 420, 700))

        // Synthetic 6x4 chord diagram inside diagTop..diagBot (128..218) above Measure 1
        val diagX0 = 180
        val colStep = 12
        val diagY0 = 150
        val rowStep = 16
        for (c in 0..5) {
            val sx = diagX0 + c * colStep
            canvas.fillRect(sx, diagY0, sx, diagY0 + 3 * rowStep, 15)
        }
        for (r in 0..3) {
            val fy = diagY0 + r * rowStep
            canvas.fillRect(diagX0, fy, diagX0 + 5 * colStep, fy, 15)
        }
        // 'x' mark over string 6 (col 0) and 'o' ring over string 1 (col 5) inside wireTop - 0.78 * colStep .. wireTop - 2
        canvas.drawLine(diagX0 - 3, 141, diagX0 + 3, 147, 15)
        canvas.drawLine(diagX0 - 3, 147, diagX0 + 3, 141, 15)
        canvas.drawOvalRing(diagX0 + 5 * colStep, 144, 3, 3, 15)
        // Finger dots for [null, 1, 3, 2, 1, 0]
        val dotPositions = listOf(1 to 1, 2 to 3, 3 to 2, 4 to 1)
        for ((col, row) in dotPositions) {
            val dx = diagX0 + col * colStep
            val dy = diagY0 + (row - 1) * rowStep + rowStep / 2
            canvas.fillRect(dx - 3, dy - 3, dx + 3, dy + 3, 10)
        }
        // Base fret digit patch left of row 1
        canvas.fillRect(diagX0 - 13, diagY0 + 4, diagX0 - 7, diagY0 + 13, 15)

        // Left T/A/B clef + 4/4 time signature in Measure 1
        canvas.fillRect(76, 226, 94, 240, 15)
        canvas.fillRect(76, 264, 94, 278, 15)
        canvas.fillRect(76, 298, 94, 314, 15)
        canvas.fillRect(114, 226, 134, 260, 15)
        canvas.fillRect(114, 278, 134, 312, 15)

        // Actual 'X' cross at x=210 on string 3 (y=260) + stem below staff
        canvas.drawLine(204, 254, 216, 266, 15)
        canvas.drawLine(204, 266, 216, 254, 15)
        canvas.fillRect(209, 326, 210, 354, 15)

        // Interior rest dash '-' at x=300..322 inside staff
        canvas.fillRect(300, 269, 322, 271, 15)

        val layout = TablaturePixelAnalyzer.detectSystems(canvas.luma, canvas.width, canvas.height)
        val system = layout.systems.single()
        val m1 = TablaturePixelAnalyzer.analyzeMeasure(
            luma = canvas.luma,
            width = canvas.width,
            height = canvas.height,
            system = system,
            measureNumber = 1,
            leftBoundary = system.measureBoundariesX[0],
            rightBoundary = system.measureBoundariesX[1],
            isFirstInSystem = true,
            isLastInSystem = false,
            headerCeilingY = layout.headerCeilingsY.single()
        )

        assertEquals(1, m1.chordDiagrams.size)
        val diag = m1.chordDiagrams.single()
        assertEquals(listOf(null, 1, 3, 2, 1, 0), diag.relativeFrets)
        assertNotNull(diag.baseFretSlot)
        assertTrue(m1.techniqueHints.none { it.art.startsWith("BEND") })
        assertEquals(1, m1.measureHint.rests.size)
        assertTrue(m1.noteSlots.any { it.preclassifiedText == "X" && it.stringNumber == 3 })
        assertTrue(m1.noteSlots.none { it.origRight < 150f })
    }

    @Test
    fun measureScanRangeStaysWithinBitmapBoundsAtRightEdge() {
        val cases = listOf(
            Triple(50f, 90f, 100),
            Triple(98f, 100f, 100),
            Triple(99.6f, 100f, 100),
            Triple(120f, 140f, 100)
        )
        for ((leftBoundary, rightBoundary, widthLimit) in cases) {
            val (left, scanWidth) = clampMeasureScanRange(leftBoundary, rightBoundary, widthLimit)
            assertTrue(left in 0 until widthLimit, "left=$left for width=$widthLimit")
            assertTrue(scanWidth >= 1 && left + scanWidth <= widthLimit,
                "left=$left scanWidth=$scanWidth width=$widthLimit")
        }
    }
}
