package com.hujiayucc.fretlogic.ui.score.recognition

import kotlin.math.abs
import kotlin.math.roundToInt

internal fun detectAndStripChordDiagrams(
    luma: IntArray,
    width: Int,
    height: Int,
    lines: List<Int>,
    measureNumber: Int,
    effectiveX0: Int,
    xEnd: Int,
    spacing: Float,
    fgThresh: Int,
    grid: BooleanArray,
    bw: Int,
    mh: Int,
    yTop: Int
): List<AnalyzedChordDiagram> {
    val diagTop = maxOf(0, (lines.first() - 4.6f * spacing).roundToInt())
    val diagBot = (lines.first() - 2).coerceAtLeast(diagTop)
    if (diagBot - diagTop + 1 < (1.6f * spacing).roundToInt()) return emptyList()
    val scanX0 = maxOf(0, effectiveX0 - (0.6f * spacing).roundToInt())
    val scanX1 = minOf(width - 1, xEnd + (0.6f * spacing).roundToInt())
    val scanW = scanX1 - scanX0 + 1
    val scanH = diagBot - diagTop + 1
    if (scanW < 10) return emptyList()
    val diagThresh = minOf(fgThresh, 175)
    val scanGrid = BooleanArray(scanW * scanH) { idx ->
        val y = diagTop + idx / scanW
        val x = scanX0 + idx % scanW
        luma[y * width + x] < diagThresh
    }
    val out = mutableListOf<AnalyzedChordDiagram>()
    val comps = findComponents(scanGrid, scanW, scanH)
    for (comp in comps) {
        val cw = comp.maxX - comp.minX + 1
        val ch = comp.maxY - comp.minY + 1
        if (cw < 2.1f * spacing || cw > 5.6f * spacing || ch < 1.7f * spacing) continue
        val wireThreshold = (cw * 0.70f).roundToInt()
        val wireRuns = mutableListOf<MutableList<Int>>()
        for (sy in comp.minY..comp.maxY) {
            var cnt = 0
            for (sx in comp.minX..comp.maxX) {
                if (scanGrid[sy * scanW + sx]) cnt++
            }
            if (cnt >= wireThreshold) {
                val cur = wireRuns.lastOrNull()
                if (cur == null || sy > cur.last() + 1) wireRuns += mutableListOf(sy) else cur += sy
            }
        }
        val cleanWires = wireRuns
            .filter { run -> run.size <= maxOf(4, (spacing * 0.30f).roundToInt()) }
            .map { it.average().roundToInt() }
        if (cleanWires.size < 4) continue
        val wireTop = cleanWires.first()
        val wireBot = cleanWires.last()
        val gridH = wireBot - wireTop + 1
        if (gridH < 1.8f * spacing) continue
        val filteredWires = mutableListOf<Int>()
        for (wy in cleanWires) {
            if (filteredWires.isEmpty() || wy - filteredWires.last() >= maxOf(7, (gridH * 0.21f).roundToInt())) {
                filteredWires += wy
            }
        }
        if (filteredWires.size < 4) continue

        val wireXs = (comp.minX..comp.maxX).filter { sx ->
            (-1..1).any { o -> wireTop + o in 0 until scanH && scanGrid[(wireTop + o) * scanW + sx] } &&
                (-1..1).any { o -> wireBot + o in 0 until scanH && scanGrid[(wireBot + o) * scanW + sx] }
        }
        if (wireXs.size < (2.1f * spacing).roundToInt()) continue
        val gridL = wireXs.first()
        val gridR = wireXs.last()
        val vCols = (gridL..gridR).filter { sx ->
            val vDark = (wireTop..wireBot).count { sy -> scanGrid[sy * scanW + sx] }
            vDark >= gridH * 0.80f
        }
        val vRuns = mutableListOf<MutableList<Int>>()
        for (sx in vCols) {
            val cur = vRuns.lastOrNull()
            if (cur == null || sx > cur.last() + 2) vRuns += mutableListOf(sx) else cur += sx
        }
        if (vRuns.size != 6) continue
        val vCenters = vRuns.map { it.average().roundToInt() }
        val colStep = (vCenters.last() - vCenters.first()) / 5f
        if (colStep < 4f) continue

        val boxLeftAbs = scanX0 + gridL
        val boxRightAbs = scanX0 + gridR
        val boxCenterX = (boxLeftAbs + boxRightAbs) / 2f
        if (boxCenterX < effectiveX0 - spacing * 0.5f || boxCenterX > xEnd + spacing * 0.5f) continue

        val dotR = maxOf(2, (colStep * 0.28f).roundToInt())
        val relativeFrets = mutableListOf<Int?>()
        for (vx in vCenters) {
            var frettedRow: Int? = null
            for (rIdx in 0 until filteredWires.lastIndex) {
                val cy = (filteredWires[rIdx] + filteredWires[rIdx + 1]) / 2
                val wideRows = (maxOf(0, cy - dotR)..minOf(scanH - 1, cy + dotR)).count { sy ->
                    val rowHits = (maxOf(0, vx - dotR)..minOf(scanW - 1, vx + dotR)).count { sx ->
                        scanGrid[sy * scanW + sx]
                    }
                    rowHits >= maxOf(4, dotR + 1)
                }
                if (wideRows >= maxOf(3, dotR)) {
                    frettedRow = rIdx + 1
                }
            }
            if (frettedRow != null) {
                relativeFrets += frettedRow
                continue
            }
            val topSymY0 = maxOf(0, (wireTop - 0.78f * colStep).roundToInt())
            val topSymY1 = maxOf(topSymY0, wireTop - 2)
            var pts = 0
            var minSx = scanW
            var maxSx = -1
            var minSy = scanH
            var maxSy = -1
            for (sy in topSymY0..topSymY1) {
                for (sx in maxOf(0, vx - dotR)..minOf(scanW - 1, vx + dotR)) {
                    if (scanGrid[sy * scanW + sx]) {
                        pts++
                        if (sx < minSx) minSx = sx
                        if (sx > maxSx) maxSx = sx
                        if (sy < minSy) minSy = sy
                        if (sy > maxSy) maxSy = sy
                    }
                }
            }
            if (pts < 5 || maxSx < minSx) {
                relativeFrets += null
            } else {
                val mcx = (minSx + maxSx) / 2f
                val mcy = (minSy + maxSy) / 2f
                var centerHits = 0
                for (sy in minSy..maxSy) {
                    for (sx in minSx..maxSx) {
                        if (scanGrid[sy * scanW + sx] && abs(sx - mcx) <= 0.6f && abs(sy - mcy) <= 0.6f) {
                            centerHits++
                        }
                    }
                }
                relativeFrets += if (centerHits >= 1) null else 0
            }
        }

        // Extract optional left base-fret digit box aligned with top fret row (clear of left dot radius & top x/o marks)
        val leftD0 = maxOf(0, boxLeftAbs - (1.65f * colStep).roundToInt())
        val leftD1 = maxOf(leftD0, boxLeftAbs - maxOf(4, (0.45f * colStep).roundToInt()))
        val row1Y0 = minOf(height - 1, diagTop + filteredWires[0] + 1)
        val row1Y1 = minOf(height - 1, diagTop + filteredWires[1] + 2)
        var dMinX = Int.MAX_VALUE
        var dMaxX = Int.MIN_VALUE
        var dMinY = Int.MAX_VALUE
        var dMaxY = Int.MIN_VALUE
        var dCnt = 0
        var blankRun = 0
        for (x in leftD1 downTo leftD0) {
            var colCnt = 0
            for (y in row1Y0..row1Y1) {
                if (luma[y * width + x] < diagThresh) {
                    colCnt++
                    if (x < dMinX) dMinX = x
                    if (x > dMaxX) dMaxX = x
                    if (y < dMinY) dMinY = y
                    if (y > dMaxY) dMaxY = y
                }
            }
            if (colCnt > 0) {
                dCnt += colCnt
                blankRun = 0
            } else if (dCnt > 0) {
                blankRun++
                if (blankRun >= 3) break
            }
        }
        val baseFretSlot = if (dCnt >= 5 && dMaxX >= dMinX && dMaxY >= dMinY) {
            val dw = dMaxX - dMinX + 1
            val dh = dMaxY - dMinY + 1
            val patch = BooleanArray(dw * dh) { idx ->
                val py = dMinY + idx / dw
                val px = dMinX + idx % dw
                luma[py * width + px] < diagThresh
            }
            AnalyzedNoteSlot(
                measure = measureNumber,
                stringNumber = 0,
                origLeft = dMinX.toFloat(),
                origTop = dMinY.toFloat(),
                origRight = (dMaxX + 1).toFloat(),
                origBottom = (dMaxY + 1).toFloat(),
                width = dw,
                height = dh,
                pixels = patch
            )
        } else null

        val eraseX0 = maxOf(0, boxLeftAbs - (1.70f * colStep).roundToInt() - effectiveX0)
        val eraseX1 = minOf(bw - 1, boxRightAbs + (0.45f * colStep).roundToInt() - effectiveX0)
        val eraseY1 = minOf(mh - 1, diagTop + wireBot + 1 - yTop)
        if (eraseX1 >= eraseX0 && eraseY1 >= 0) {
            for (dy in 0..eraseY1) {
                for (dx in eraseX0..eraseX1) {
                    grid[dy * bw + dx] = false
                }
            }
        }

        val boxTopAbs = (diagTop + wireTop).toFloat()
        val boxBotAbs = (diagTop + wireBot).toFloat()
        out += AnalyzedChordDiagram(
            measure = measureNumber,
            startX = boxLeftAbs.toFloat(),
            centerX = boxCenterX,
            boxLeft = boxLeftAbs.toFloat(),
            boxTop = boxTopAbs,
            boxRight = boxRightAbs.toFloat(),
            boxBottom = boxBotAbs,
            labelTop = maxOf(0f, boxTopAbs - 2.8f * spacing),
            labelBottom = boxTopAbs,
            baseFretSlot = baseFretSlot,
            relativeFrets = relativeFrets
        )
    }
    return out.sortedBy { it.startX }
}
