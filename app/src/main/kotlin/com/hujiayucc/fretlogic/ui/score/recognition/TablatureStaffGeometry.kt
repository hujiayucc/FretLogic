package com.hujiayucc.fretlogic.ui.score.recognition

import com.hujiayucc.fretlogic.core.theory.codec.TablatureStaffSystem
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

internal fun detectStaffSystems(luma: IntArray, width: Int, height: Int): DetectedStaffLayout {
    if (width < 240 || height < 240) return DetectedStaffLayout(emptyList(), emptyList())
    val xStart = (width * 0.08f).roundToInt().coerceAtLeast(0)
    val xEnd = (width * 0.92f).roundToInt().coerceAtMost(width)
    val xStep = ceil((xEnd - xStart) / 1_200f).toInt().coerceAtLeast(1)
    val sampleCount = ((xEnd - xStart + xStep - 1) / xStep).coerceAtLeast(1)
    val darkThreshold = sampleCount * 0.36f
    val faintLineThreshold = sampleCount * 0.70f
    val candidateRows = mutableListOf<Pair<Int, Float>>()

    for (y in 2 until height - 2) {
        var darkCount = 0
        var faintLineCount = 0
        var x = xStart
        while (x < xEnd) {
            if (isHorizLinePixel(luma, width, height, x, y)) {
                darkCount++
            } else if (isFaintHorizLinePixel(luma, width, height, x, y)) {
                faintLineCount++
            }
            x += xStep
        }
        if (darkCount >= darkThreshold || faintLineCount >= faintLineThreshold) {
            val lineStrength = if (darkCount >= darkThreshold) darkCount else faintLineCount
            candidateRows += y to lineStrength.toFloat() / sampleCount
        }
    }

    val lineRows = collapseNearbyRows(candidateRows)
    val groups = findSixLineGroups(lineRows)
    val systems = mutableListOf<TablatureStaffSystem>()
    val ceilings = mutableListOf<Float>()

    for ((gIdx, lines) in groups.withIndex()) {
        val bounds = horizontalBounds(luma, width, height, lines) ?: continue
        val boundaries = extractMeasureBoundaries(
            luma = luma,
            w = width,
            h = height,
            lines = lines,
            left = bounds.first,
            right = bounds.second,
            allowTrailingLegendTrim = gIdx == groups.lastIndex
        )
        val system = TablatureStaffSystem(
            stringLineY = lines.map { it.toFloat() },
            measureBoundariesX = boundaries.map(Int::toFloat)
        )
        if (system.measureBoundariesX.size >= 2) {
            val spacing = (lines.last() - lines.first()) / 5f
            val minAllowedY = lines.first() - spacing * 5.2f
            val upperLine = lineRows.lastOrNull { it < lines.first() - spacing * 0.65f && it >= minAllowedY }
            val ceiling = if (upperLine != null) (upperLine + spacing * 0.6f) else (lines.first() - spacing * 4.5f)
            systems += system
            ceilings += ceiling.coerceAtLeast(0f)
        }
    }
    return DetectedStaffLayout(systems, ceilings)
}

internal fun isVertLinePixel(luma: IntArray, w: Int, h: Int, x: Int, y: Int): Boolean {
    val v = luma[y * w + x]
    if (v >= 185) return false
    if (v < 135) return true
    val left = if (x >= 3) luma[y * w + (x - 3)] else 255
    val right = if (x + 3 < w) luma[y * w + (x + 3)] else 255
    return maxOf(left, right) - v >= 35
}

internal fun adaptiveForegroundThreshold(luma: IntArray, w: Int, x0: Int, x1: Int, y0: Int, y1: Int): Int {
    var sum = 0L
    var cnt = 0
    var y = y0
    while (y <= y1) {
        var x = x0
        while (x <= x1) {
            val v = luma[y * w + x]
            if (v >= 170) {
                sum += v
                cnt++
            }
            x += 4
        }
        y += 3
    }
    val bg = if (cnt > 0) (sum / cnt).toInt() else 250
    return (bg * 0.65f).roundToInt().coerceIn(115, 175)
}

internal fun skipLeftClefAndTimeSignature(
    luma: IntArray,
    w: Int,
    h: Int,
    lines: List<Int>,
    spacing: Float,
    xStart: Int,
    xEnd: Int
): Int {
    val scanLimit = minOf(xEnd, xStart + (9.5f * spacing).roundToInt())
    val tabBw = scanLimit - xStart + 1
    if (tabBw <= 0) return xStart
    val tY0 = maxOf(0, (lines.first() - 0.5f * spacing).roundToInt())
    val tY1 = minOf(h - 1, (lines.last() + 0.5f * spacing).roundToInt())
    val tH = (tY1 - tY0 + 1).coerceAtLeast(1)
    val tgrid = BooleanArray(tabBw * tH)
    for (dy in 0 until tH) {
        val y = tY0 + dy
        for (dx in 0 until tabBw) {
            tgrid[dy * tabBw + dx] = luma[y * w + (xStart + dx)] < 165
        }
    }
    removePureHorizontalStringLines(tgrid, tabBw, tH, lines, tY0)
    val colDark = BooleanArray(tabBw) { dx -> (0 until tH).any { dy -> tgrid[dy * tabBw + dx] } }
    var effectiveX0 = xStart
    var dx = 0
    while (dx < tabBw) {
        if (colDark[dx]) {
            val sx = dx
            while (dx < tabBw && (dx until minOf(tabBw, dx + 3)).any { colDark[it] }) dx++
            val ex = dx - 1
            var minY = Int.MAX_VALUE
            var maxY = Int.MIN_VALUE
            for (dy in 0 until tH) {
                for (cx in sx..ex) {
                    if (tgrid[dy * tabBw + cx]) {
                        val y = tY0 + dy
                        if (y < minY) minY = y
                        if (y > maxY) maxY = y
                    }
                }
            }
            if (minY <= maxY) {
                val spanY = maxY - minY
                val isNearLeftClef = sx < 5.5f * spacing
                val isClef = isNearLeftClef && (spanY > 3.2f * spacing || (sx < 4.5f * spacing && spanY > 2.3f * spacing))
                val midY = (lines.first() + lines.last()) / 2f
                val upperW = (sx..ex).count { cx ->
                    (0 until tH).any { dy -> tY0 + dy < midY && tgrid[dy * tabBw + cx] }
                }
                val lowerW = (sx..ex).count { cx ->
                    (0 until tH).any { dy -> tY0 + dy > midY && tgrid[dy * tabBw + cx] }
                }
                val isTimeSig = !isNearLeftClef && effectiveX0 > xStart && spanY > 3.2f * spacing &&
                    upperW >= (0.35f * spacing).roundToInt() && lowerW >= (0.35f * spacing).roundToInt()
                if (isClef || isTimeSig) {
                    val hasStem = (xStart + sx..xStart + ex).any { x ->
                        val sY0 = minOf(h - 1, lines.last() + 2)
                        val sY1 = minOf(h - 1, (lines.last() + 2f * spacing).roundToInt())
                        (sY0..sY1).count { y -> luma[y * w + x] < 180 } > spacing
                    }
                    if (!hasStem) effectiveX0 = maxOf(effectiveX0, xStart + ex + 3)
                }
            }
        } else {
            dx++
        }
    }
    return effectiveX0
}

internal fun removePureHorizontalStringLines(grid: BooleanArray, bw: Int, mh: Int, lines: List<Int>, yTop: Int) {
    for (ly in lines) {
        val ldy = ly - yTop
        if (ldy !in 0 until mh) continue
        fun isSolidBridgeCol(x: Int): Boolean {
            if (x !in 0 until bw || ldy - 2 < 0 || ldy + 2 >= mh) return false
            return grid[(ldy - 2) * bw + x] && grid[(ldy - 1) * bw + x] &&
                grid[(ldy + 1) * bw + x] && grid[(ldy + 2) * bw + x]
        }
        val rawPure = BooleanArray(bw) { dx ->
            val aboveClear = (2..4).all { off -> ldy - off < 0 || !grid[(ldy - off) * bw + dx] }
            val belowClear = (2..4).all { off -> ldy + off >= mh || !grid[(ldy + off) * bw + dx] }
            aboveClear && belowClear
        }
        val crossingProtected = BooleanArray(bw) { dx ->
            if (ldy - 1 < 0 || ldy + 1 >= mh) return@BooleanArray false
            if (isSolidBridgeCol(dx - 1) || isSolidBridgeCol(dx + 1)) return@BooleanArray false
            val hasAbove2 = (maxOf(0, dx - 1)..minOf(bw - 1, dx + 1)).any { nx -> ldy - 2 >= 0 && grid[(ldy - 2) * bw + nx] }
            val hasBelow2 = (maxOf(0, dx - 1)..minOf(bw - 1, dx + 1)).any { nx -> ldy + 2 < mh && grid[(ldy + 2) * bw + nx] }
            val verticalPinch = hasAbove2 && hasBelow2 && grid[(ldy - 1) * bw + dx] && grid[(ldy + 1) * bw + dx]
            val diagRight = dx in 1 until bw - 1 && ldy - 2 >= 0 && ldy + 2 < mh &&
                grid[(ldy - 1) * bw + (dx - 1)] && grid[(ldy + 1) * bw + (dx + 1)] &&
                (maxOf(0, dx - 2)..dx).any { nx -> grid[(ldy - 2) * bw + nx] } &&
                (dx..minOf(bw - 1, dx + 2)).any { nx -> grid[(ldy + 2) * bw + nx] }
            val diagLeft = dx in 1 until bw - 1 && ldy - 2 >= 0 && ldy + 2 < mh &&
                grid[(ldy - 1) * bw + (dx + 1)] && grid[(ldy + 1) * bw + (dx - 1)] &&
                (dx..minOf(bw - 1, dx + 2)).any { nx -> grid[(ldy - 2) * bw + nx] } &&
                (maxOf(0, dx - 2)..dx).any { nx -> grid[(ldy + 2) * bw + nx] }
            verticalPinch || diagRight || diagLeft
        }
        val protectUpperPixel = BooleanArray(bw) { dx ->
            ldy - 2 >= 0 && ldy - 1 >= 0 && grid[(ldy - 1) * bw + dx] &&
                !isSolidBridgeCol(dx - 1) && !isSolidBridgeCol(dx + 1) &&
                (dx <= 0 || !grid[(ldy - 1) * bw + (dx - 1)]) &&
                (dx + 1 >= bw || !grid[(ldy - 1) * bw + (dx + 1)]) &&
                (maxOf(0, dx - 1)..minOf(bw - 1, dx + 1)).any { nx -> grid[(ldy - 2) * bw + nx] }
        }
        val protectLowerPixel = BooleanArray(bw) { dx ->
            ldy + 2 < mh && ldy + 1 < mh && grid[(ldy + 1) * bw + dx] &&
                !isSolidBridgeCol(dx - 1) && !isSolidBridgeCol(dx + 1) &&
                (dx <= 0 || !grid[(ldy + 1) * bw + (dx - 1)]) &&
                (dx + 1 >= bw || !grid[(ldy + 1) * bw + (dx + 1)]) &&
                (maxOf(0, dx - 1)..minOf(bw - 1, dx + 1)).any { nx -> grid[(ldy + 2) * bw + nx] }
        }
        fun clearStringColumn(dx: Int) {
            if (crossingProtected[dx]) return
            if (ldy - 1 >= 0 && !protectUpperPixel[dx]) grid[(ldy - 1) * bw + dx] = false
            grid[ldy * bw + dx] = false
            if (ldy + 1 < mh && !protectLowerPixel[dx]) grid[(ldy + 1) * bw + dx] = false
        }

        val pureCol = BooleanArray(bw)
        var runIdx = 0
        while (runIdx < bw) {
            if (rawPure[runIdx]) {
                val rx0 = runIdx
                while (runIdx < bw && rawPure[runIdx]) runIdx++
                if (runIdx - rx0 >= 4) {
                    for (k in rx0 until runIdx) {
                        pureCol[k] = true
                        clearStringColumn(k)
                    }
                }
            } else {
                runIdx++
            }
        }
        for (dx in 0 until bw) {
            if (pureCol[dx]) continue
            val c2Above = ldy - 2 < 0 || !grid[(ldy - 2) * bw + dx]
            val c2Below = ldy + 2 >= mh || !grid[(ldy + 2) * bw + dx]
            if (!c2Above || !c2Below) continue
            fun touchesPure(stepDir: Int): Boolean {
                for (dist in 1..3) {
                    val nx = dx + stepDir * dist
                    if (nx !in 0 until bw) return false
                    if (pureCol[nx]) return true
                    val hasLine = (-1..1).any { o -> ldy + o in 0 until mh && grid[(ldy + o) * bw + nx] }
                    if (!hasLine) return false
                    if ((ldy - 2 in 0 until mh && grid[(ldy - 2) * bw + nx]) ||
                        (ldy + 2 in 0 until mh && grid[(ldy + 2) * bw + nx])
                    ) return false
                }
                return false
            }
            if (touchesPure(-1) || touchesPure(1)) {
                clearStringColumn(dx)
            }
        }
    }
}

private fun isHorizLinePixel(luma: IntArray, w: Int, h: Int, x: Int, y: Int): Boolean {
    val v = luma[y * w + x]
    if (v >= 188) return false
    if (v < 130) return true
    val up = if (y >= 3) luma[(y - 3) * w + x] else 255
    val down = if (y + 3 < h) luma[(y + 3) * w + x] else 255
    return maxOf(up, down) - v >= 35
}

private fun isFaintHorizLinePixel(luma: IntArray, w: Int, h: Int, x: Int, y: Int): Boolean {
    val v = luma[y * w + x]
    if (v < 188 || v >= 205) return false
    val up = if (y >= 3) luma[(y - 3) * w + x] else 255
    val down = if (y + 3 < h) luma[(y + 3) * w + x] else 255
    return maxOf(up, down) - v >= 35
}

private fun collapseNearbyRows(rows: List<Pair<Int, Float>>): List<Int> {
    if (rows.isEmpty()) return emptyList()
    val groups = mutableListOf<MutableList<Pair<Int, Float>>>()
    rows.forEach { row ->
        val current = groups.lastOrNull()
        if (current == null || row.first > current.last().first + 1) groups += mutableListOf(row)
        else current += row
    }
    return groups.map { group -> group.maxBy { it.second }.first }
}

private fun findSixLineGroups(rows: List<Int>): List<List<Int>> {
    val groups = mutableListOf<List<Int>>()
    var start = 0
    while (start + 5 < rows.size) {
        val candidate = rows.subList(start, start + 6)
        val gaps = candidate.zipWithNext { upper, lower -> lower - upper }
        val meanGap = gaps.average().toFloat()
        val evenlySpaced = meanGap in 4f..36f &&
            gaps.all { gap -> abs(gap - meanGap) <= maxOf(1.8f, meanGap * 0.16f) }
        if (evenlySpaced) {
            groups += candidate
            start += 6
        } else {
            start++
        }
    }
    return groups
}

private fun horizontalBounds(luma: IntArray, w: Int, h: Int, lines: List<Int>): Pair<Int, Int>? {
    var left = w
    var right = -1
    for (x in 4 until (w - 12)) {
        var hits = 0
        for (ly in lines) {
            val has0 = (-1..1).any { dy -> (ly + dy) in 0 until h && luma[(ly + dy) * w + x] < 185 }
            val has6 = (-1..1).any { dy -> (ly + dy) in 0 until h && luma[(ly + dy) * w + (x + 6)] < 185 }
            val has12 = (-1..1).any { dy -> (ly + dy) in 0 until h && luma[(ly + dy) * w + (x + 12)] < 185 }
            if (has0 && has6 && has12) hits++
        }
        if (hits >= 4) {
            left = minOf(left, x)
            right = maxOf(right, x + 12)
        }
    }
    if (left >= right) return null
    val staffH = lines.last() - lines.first() + 1
    for (tx in maxOf(0, left - 6)..left) {
        val dv = (lines.first()..lines.last()).count { y -> isVertLinePixel(luma, w, h, tx, y) }
        if (dv >= staffH * 0.90f) {
            left = tx
            break
        }
    }
    for (tx in minOf(w - 1, right + 6) downTo right) {
        val dv = (lines.first()..lines.last()).count { y -> isVertLinePixel(luma, w, h, tx, y) }
        if (dv >= staffH * 0.90f) {
            right = tx
            break
        }
    }
    return if (left < right) left to right else null
}

private fun extractMeasureBoundaries(
    luma: IntArray,
    w: Int,
    h: Int,
    lines: List<Int>,
    left: Int,
    right: Int,
    allowTrailingLegendTrim: Boolean
): List<Int> {
    val top = lines.first()
    val bottom = lines.last()
    val staffHeight = bottom - top + 1
    val spacing = staffHeight / 5f
    val minVerticalPixels = staffHeight * 0.95f
    val candidates = mutableListOf<Int>()
    for (x in left..right) {
        var darkPixels = 0
        for (y in top..bottom) {
            if (isVertLinePixel(luma, w, h, x, y)) darkPixels++
        }
        if (darkPixels >= minVerticalPixels) candidates += x
    }
    val runs = mutableListOf<MutableList<Int>>()
    candidates.forEach { x ->
        val current = runs.lastOrNull()
        if (current == null || x > current.last() + 2) runs += mutableListOf(x)
        else current += x
    }
    val minBarGap = maxOf(spacing * 2.2f, staffHeight * 0.45f)
    // A top-string digit may cover most of a vertical stem. Its white halo
    // interrupts the shaft near the top, and the shaft continues below string six.
    val belowEnd = minOf(h - 1, bottom + (spacing * 0.55f).roundToInt())
    val runCenters = runs.map { it.average().roundToInt() }.filterNot { x ->
        belowEnd > bottom + 2 &&
            (bottom + 2..belowEnd).all { y -> isVertLinePixel(luma, w, h, x, y) } &&
            (top..top + spacing.roundToInt() - 2).any { y ->
                (y..y + 2).all { row -> !isVertLinePixel(luma, w, h, x, row) }
            }
    }
    val bars = mutableListOf<Int>()
    for (cx in runCenters) {
        if (cx - left > minBarGap && right - cx > minBarGap) {
            if (bars.isEmpty() || cx - bars.last() > minBarGap) bars += cx
        }
    }
    val bounds = (listOf(left) + bars + right).distinct().sorted().toMutableList()
    if (allowTrailingLegendTrim && bounds.size >= 3 && isTrailingStrumLegend(luma, w, lines, bounds[bounds.lastIndex - 1], bounds.last(), runCenters, spacing)) {
        bounds.removeAt(bounds.lastIndex)
    }
    return bounds
}

private fun isTrailingStrumLegend(
    luma: IntArray,
    w: Int,
    lines: List<Int>,
    segLeft: Int,
    segRight: Int,
    runCenters: List<Int>,
    spacing: Float
): Boolean {
    if (segRight - segLeft < spacing * 4f) return false
    val nearbyBars = runCenters.count { abs(it - segLeft) <= spacing * 2.8f }
    if (nearbyBars < 2) return false
    val top = lines.first()
    val bot = lines.last()
    val nonStringYs = (top..bot).filter { y -> lines.none { abs(y - it) <= 1 } }
    if (nonStringYs.size < 10) return false

    val scanX0 = (segLeft + maxOf(8, (spacing * 0.6f).roundToInt())).coerceAtMost(segRight)
    val scanX1 = (segRight - maxOf(8, (spacing * 0.6f).roundToInt())).coerceAtLeast(scanX0)
    val shaftRuns = mutableListOf<MutableList<Int>>()
    val minShaftCoverage = (nonStringYs.size * 0.65f).roundToInt()
    for (x in scanX0..scanX1) {
        val darkCnt = nonStringYs.count { y -> luma[y * w + x] < 165 }
        if (darkCnt >= minShaftCoverage) {
            val cur = shaftRuns.lastOrNull()
            if (cur == null || x > cur.last() + 2) shaftRuns += mutableListOf(x)
            else cur += x
        }
    }
    if (shaftRuns.size < 4) return false

    val halo = maxOf(10, (spacing * 0.7f).roundToInt())
    var unattachedCols = 0
    for (x in scanX0..scanX1) {
        val nearAnyShaft = shaftRuns.any { run -> x >= run.first() - halo && x <= run.last() + halo }
        if (nearAnyShaft) continue
        val darkCnt = nonStringYs.count { y -> luma[y * w + x] < 165 }
        if (darkCnt >= 3) unattachedCols++
    }
    return unattachedCols <= 2
}
