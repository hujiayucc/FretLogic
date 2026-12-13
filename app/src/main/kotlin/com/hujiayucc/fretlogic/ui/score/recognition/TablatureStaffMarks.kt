package com.hujiayucc.fretlogic.ui.score.recognition

import com.hujiayucc.fretlogic.core.theory.codec.TablatureOcrToken
import com.hujiayucc.fretlogic.core.theory.codec.TablatureStaffSystem
import kotlin.math.abs
import kotlin.math.roundToInt

internal data class WavyRollSpan(
    val centerX: Float,
    val minDy: Int,
    val maxDy: Int
)

internal fun detectVibratoWaveMarkers(
    luma: IntArray,
    width: Int,
    height: Int,
    systems: List<TablatureStaffSystem>,
    chordDiagrams: List<AnalyzedChordDiagram> = emptyList()
): List<TablatureOcrToken> = buildList {
    for (system in systems) {
        val top = system.stringLineY.first()
        val spacing = (system.stringLineY.last() - top) / 5f
        val yStart = (top - spacing * 5).roundToInt().coerceAtLeast(0)
        val yEnd = (top - spacing * 0.75f).roundToInt().coerceAtMost(height - 1)
        val xStart = system.measureBoundariesX.first().roundToInt().coerceAtLeast(0)
        val xEnd = system.measureBoundariesX.last().roundToInt().coerceAtMost(width - 1)
        val radius = (spacing * 0.25f).roundToInt().coerceAtLeast(2)
        val firstRow = (yStart - radius).coerceAtLeast(0)
        val lastRow = (yEnd + radius).coerceAtMost(height - 1)
        if (xStart >= xEnd || firstRow > lastRow) continue

        val candidates = mutableListOf<TablatureOcrToken>()
        for (y in yStart..yEnd) {
            var runStart = xStart
            var darkColumns = 0
            var previousCenter = 0f
            var movement = 0f
            var empty = 0
            val rowCenters = mutableListOf<Float>()
            for (x in xStart..xEnd + 1) {
                var first = -1
                var last = -1
                if (x <= xEnd) {
                    for (row in maxOf(firstRow, y - radius)..minOf(lastRow, y + radius)) {
                        if (luma[row * width + x] < 145) {
                            if (first < 0) first = row
                            last = row
                        }
                    }
                }
                if (first >= 0) {
                    if (darkColumns == 0) {
                        runStart = x
                        rowCenters.clear()
                    }
                    val center = (first + last) / 2f
                    rowCenters += center
                    if (darkColumns > 0) movement += abs(center - previousCenter)
                    previousCenter = center
                    darkColumns++
                    empty = 0
                } else {
                    empty++
                    if (empty <= 2 && x <= xEnd) continue
                    if (darkColumns >= spacing * 4.5f && movement >= darkColumns * 0.23f && rowCenters.size >= 8) {
                        val right = x - empty + 1
                        var dir = 0
                        var reversals = 0
                        var anchor = rowCenters.first()
                        var minC = anchor
                        var maxC = anchor
                        for (c in rowCenters) {
                            if (c < minC) minC = c
                            if (c > maxC) maxC = c
                            val delta = c - anchor
                            if (abs(delta) >= 0.8f) {
                                val nd = if (delta > 0f) 1 else -1
                                if (dir != 0 && nd != dir) reversals++
                                dir = nd
                                anchor = c
                            }
                        }
                        val minReversals = maxOf(4, (darkColumns / maxOf(12f, spacing * 0.65f)).roundToInt())
                        val overlapsDiagram = chordDiagrams.any { d ->
                            right >= d.boxLeft - spacing * 0.4f && runStart <= d.boxRight + spacing * 0.4f &&
                                y >= d.boxTop - spacing * 0.9f && y <= d.boxBottom + spacing * 0.3f
                        }
                        if (!overlapsDiagram && reversals >= minReversals && (maxC - minC) >= 2.0f) {
                            candidates += TablatureOcrToken("~", runStart.toFloat(), y.toFloat(), right.toFloat(), y.toFloat())
                        }
                    }
                    runStart = x + 1
                    darkColumns = 0
                    movement = 0f
                    rowCenters.clear()
                }
            }
        }
        for (wave in candidates.sortedByDescending { it.right - it.left }) {
            if (none { abs(it.top - wave.top) <= 2 * radius && it.left <= wave.right && it.right >= wave.left }) {
                add(wave)
            }
        }
    }
}

internal fun stripVerticalWavyRolls(
    grid: BooleanArray,
    bw: Int,
    mh: Int,
    lines: List<Int>,
    yTop: Int,
    effectiveX0: Int,
    spacing: Float
): List<WavyRollSpan> {
    val comps = findComponents(grid, bw, mh)
    val topY = (lines.first() - yTop - (0.3f * spacing).roundToInt()).coerceAtLeast(0)
    val botY = (lines.last() - yTop + (0.3f * spacing).roundToInt()).coerceAtMost(mh - 1)
    val rolls = mutableListOf<WavyRollSpan>()
    for (comp in comps) {
        val cw = comp.maxX - comp.minX + 1
        val ch = comp.maxY - comp.minY + 1
        if (ch < 2.5f * spacing || cw > 0.95f * spacing) continue
        if (comp.minY > botY - (2.1f * spacing).roundToInt() || comp.maxY < topY + (2.0f * spacing).roundToInt()) continue
        val colSpanByRow = HashMap<Int, Pair<Int, Int>>()
        for (idx in comp.points) {
            val py = idx / bw
            val px = idx % bw
            val cur = colSpanByRow[py]
            colSpanByRow[py] = if (cur == null) px to px else minOf(cur.first, px) to maxOf(cur.second, px)
        }
        if (colSpanByRow.size < (ch * 0.7f).roundToInt()) continue
        val avgRowW = colSpanByRow.values.map { it.second - it.first + 1 }.average()
        if (avgRowW > maxOf(5.0, 0.42 * spacing)) continue

        // Require wavy horizontal oscillation along Y so straight vertical chord stems are preserved
        val sortedMids = colSpanByRow.entries.sortedBy { it.key }.map { (it.value.first + it.value.second) / 2f }
        var dir = 0
        var dirChanges = 0
        var anchor = sortedMids.first()
        for (xMid in sortedMids) {
            val delta = xMid - anchor
            if (abs(delta) >= 1.1f) {
                val newDir = if (delta > 0f) 1 else -1
                if (dir != 0 && newDir != dir) dirChanges++
                dir = newDir
                anchor = xMid
            }
        }
        if (dirChanges >= 2) {
            comp.points.forEach { grid[it] = false }
            rolls += WavyRollSpan(
                centerX = effectiveX0 + (comp.minX + comp.maxX) / 2f,
                minDy = comp.minY,
                maxDy = comp.maxY
            )
        }
    }
    return rolls.sortedBy { it.centerX }
}

internal fun detectInteriorRestDashes(
    grid: BooleanArray,
    bw: Int,
    mh: Int,
    lines: List<Int>,
    yTop: Int,
    effectiveX0: Int,
    spacing: Float,
    noteSlots: List<AnalyzedNoteSlot>,
    stemInfos: List<StemRhythm>
): List<Float> {
    val bandTop = (lines.getOrElse(1) { lines.first() } - yTop).coerceIn(0, mh - 1)
    val bandBot = (lines.getOrElse(4) { lines.last() } - yTop).coerceIn(bandTop, mh - 1)
    val comps = findComponents(grid, bw, mh)
    val restXs = mutableListOf<Float>()
    for (comp in comps) {
        if (comp.minY < bandTop || comp.maxY > bandBot) continue
        val cw = comp.maxX - comp.minX + 1
        val ch = comp.maxY - comp.minY + 1
        if (ch in 2..maxOf(6, (0.35f * spacing).roundToInt()) &&
            cw in maxOf(6, (0.38f * spacing).roundToInt())..(1.95f * spacing).roundToInt()
        ) {
            val cy = yTop + (comp.minY + comp.maxY) / 2f
            val clearOfStrings = lines.none { abs(cy - it) <= 2f }
            val fill = comp.points.size.toFloat() / (cw * ch)
            if (!clearOfStrings || fill < 0.52f) continue
            val cx = effectiveX0 + (comp.minX + comp.maxX) / 2f
            val overlapsNote = noteSlots.any { slot -> abs((slot.origLeft + slot.origRight) / 2f - cx) <= 0.55f * spacing }
            val overlapsStem = stemInfos.any { stem -> abs(stem.x - cx) <= 0.55f * spacing }
            if (!overlapsNote && !overlapsStem) {
                restXs += cx
            }
        }
    }
    return restXs.sorted()
}

internal fun countInterStringRestDashes(
    grid: BooleanArray,
    bw: Int,
    mh: Int,
    lines: List<Int>,
    yTop: Int,
    spacing: Float
): Int {
    val topDy = (lines.first() - yTop).coerceIn(0, mh - 1)
    val botDy = (lines.last() - yTop).coerceIn(topDy, mh - 1)
    val comps = findComponents(grid, bw, mh)
    var count = 0
    for (comp in comps) {
        if (comp.minY <= topDy || comp.maxY >= botDy) continue
        val cw = comp.maxX - comp.minX + 1
        val ch = comp.maxY - comp.minY + 1
        if (ch <= maxOf(4, (0.28f * spacing).roundToInt()) &&
            cw in maxOf(5, (0.35f * spacing).roundToInt())..(1.9f * spacing).roundToInt()
        ) {
            val cy = yTop + (comp.minY + comp.maxY) / 2f
            val clearOfStrings = lines.none { abs(cy - it) <= 2f }
            val fill = comp.points.size.toFloat() / (cw * ch)
            if (clearOfStrings && fill >= 0.55f) count++
        }
    }
    return count
}

internal fun isDeadNoteCross(patch: BooleanArray, w: Int, h: Int): Boolean {
    if (w < 5 || h < 5) return false
    val aspect = w.toFloat() / h
    if (aspect < 0.50f || aspect > 1.85f) return false
    val cx = (w - 1) / 2f
    val cy = (h - 1) / 2f
    var tl = 0
    var tr = 0
    var bl = 0
    var br = 0
    var centerHits = 0
    var topMid = 0
    var botMid = 0
    var leftMid = 0
    var rightMid = 0
    var total = 0
    val colCounts = IntArray(w)
    for (py in 0 until h) {
        for (px in 0 until w) {
            if (!patch[py * w + px]) continue
            total++
            colCounts[px]++
            if (abs(px - cx) <= 1.1f && abs(py - cy) <= 1.5f) {
                centerHits++
            }
            when {
                px < cx - 0.5f && py < cy - 0.5f -> tl++
                px > cx + 0.5f && py < cy - 0.5f -> tr++
                px < cx - 0.5f && py > cy + 0.5f -> bl++
                px > cx + 0.5f && py > cy + 0.5f -> br++
            }
            if (py <= 1 && abs(px - cx) <= maxOf(1.0f, w * 0.16f)) topMid++
            if (py >= h - 2 && abs(px - cx) <= maxOf(1.0f, w * 0.16f)) botMid++
            if (px <= 1 && abs(py - cy) <= maxOf(1.0f, h * 0.16f)) leftMid++
            if (px >= w - 2 && abs(py - cy) <= maxOf(1.0f, h * 0.16f)) rightMid++
        }
    }
    if (total < 8 || centerHits < 2) return false
    val minQ = minOf(minOf(tl, tr), minOf(bl, br))
    if (minQ < maxOf(2, (total * 0.11f).toInt())) return false
    if (colCounts.any { it >= h * 0.72f }) return false
    val midFilled = listOf(topMid, botMid, leftMid, rightMid).count { it > 0 }
    return midFilled <= 1
}

internal fun isDiamondHarmonic(patch: BooleanArray, w: Int, h: Int, spacing: Float): Boolean {
    if (w < 0.55f * spacing || h < 0.55f * spacing) return false
    val cx = (w - 1) / 2f
    val cy = (h - 1) / 2f
    var centerHits = 0
    var outerCornerHits = 0
    var midPeakHits = 0
    var total = 0
    for (py in 0 until h) {
        for (px in 0 until w) {
            if (!patch[py * w + px]) continue
            total++
            if (abs(px - cx) <= w * 0.16f && abs(py - cy) <= h * 0.16f) centerHits++
            if ((px <= w * 0.18f || px >= w * 0.82f) && (py <= h * 0.18f || py >= h * 0.82f)) {
                outerCornerHits++
            }
            if ((py <= 1 || py >= h - 2) && abs(px - cx) <= maxOf(1.5f, w * 0.22f)) midPeakHits++
            if ((px <= 1 || px >= w - 2) && abs(py - cy) <= maxOf(1.5f, h * 0.22f)) midPeakHits++
        }
    }
    return total >= 12 && centerHits == 0 && outerCornerHits == 0 && midPeakHits >= 4
}

internal fun stripHeaderBendTraces(grid: BooleanArray, bw: Int, mh: Int, staffTopDy: Int) {
    val seen = BooleanArray(bw * mh)
    val queue = IntArray(bw * mh)
    var head = 0
    var tail = 0
    for (dy in 0 until minOf(mh, staffTopDy)) {
        for (dx in 0 until bw) {
            val idx = dy * bw + dx
            if (grid[idx]) {
                seen[idx] = true
                queue[tail++] = idx
            }
        }
    }
    while (head < tail) {
        val idx = queue[head++]
        grid[idx] = false
        val cy = idx / bw
        val cx = idx % bw
        for (ny in maxOf(0, cy - 1)..minOf(mh - 1, cy + 1)) {
            for (nx in maxOf(0, cx - 1)..minOf(bw - 1, cx + 1)) {
                val nIdx = ny * bw + nx
                if (!grid[nIdx] || seen[nIdx]) continue
                if (ny < staffTopDy) {
                    seen[nIdx] = true
                    queue[tail++] = nIdx
                } else {
                    var lRun = nx
                    while (lRun > 0 && grid[ny * bw + (lRun - 1)]) lRun--
                    var rRun = nx
                    while (rRun + 1 < bw && grid[ny * bw + (rRun + 1)]) rRun++
                    if (rRun - lRun + 1 <= 4) {
                        seen[nIdx] = true
                        queue[tail++] = nIdx
                    }
                }
            }
        }
    }
}
