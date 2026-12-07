package com.hujiayucc.fretlogic.ui.score.recognition

import com.hujiayucc.fretlogic.core.theory.codec.TablatureOcrToken
import com.hujiayucc.fretlogic.core.theory.codec.TablatureStaffSystem
import com.hujiayucc.fretlogic.core.theory.codec.TablatureTechniqueHint
import kotlin.math.abs
import kotlin.math.roundToInt

internal data class HeaderAnalysisResult(
    val hints: List<TablatureTechniqueHint>,
    val headerSlots: List<AnalyzedHeaderSlot>
)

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

internal fun analyzeHeaderTechniques(
    grid: BooleanArray,
    bw: Int,
    mh: Int,
    lines: List<Int>,
    yTop: Int,
    staffTopDy: Int,
    effectiveX0: Int,
    spacing: Float,
    measureNumber: Int
): HeaderAnalysisResult {
    if (staffTopDy <= 4) return HeaderAnalysisResult(emptyList(), emptyList())
    val headerGrid = BooleanArray(bw * mh) { idx ->
        val dy = idx / bw
        dy < staffTopDy + (0.6f * spacing).roundToInt() && grid[idx]
    }
    val comps = findComponents(headerGrid, bw, mh)
    val hints = mutableListOf<TablatureTechniqueHint>()
    val excludedHeaderComps = HashSet<ComponentBox>()

    for (comp in comps) {
        val cw = comp.maxX - comp.minX + 1
        val ch = comp.maxY - comp.minY + 1
        // Geometric bend arrows rising cleanly above staffTopDy (anchored near staff top)
        if (ch >= 1.1f * spacing && comp.minY < staffTopDy - (0.3f * spacing).roundToInt() &&
            comp.maxY >= staffTopDy - (0.28f * spacing).roundToInt()
        ) {
            val bottomFloor = comp.maxY - maxOf(5, (ch * 0.32f).roundToInt())
            val leftHalfLimit = comp.minX + maxOf(4, (cw * 0.45f).roundToInt())
            val leftFootPts = comp.points.filter { (it / bw) >= bottomFloor && (it % bw) <= leftHalfLimit }
            val lowPts = comp.points.filter { (it / bw) >= comp.maxY - 4 }
            if (lowPts.isEmpty() && leftFootPts.isEmpty()) continue
            excludedHeaderComps += comp

            val footDx = when {
                leftFootPts.isNotEmpty() -> leftFootPts.minOf { it % bw }.toFloat()
                else -> comp.minX.toFloat()
            }
            val startX = effectiveX0 + footDx
            val endX = effectiveX0 + comp.maxX.toFloat()
            val peakTopPts = comp.points.filter { it / bw <= comp.minY + 4 }
            val peakX = if (peakTopPts.isNotEmpty()) {
                effectiveX0 + peakTopPts.map { it % bw }.average().toFloat()
            } else {
                endX
            }
            val rightDropPts = comp.points.count { idx ->
                val y = idx / bw
                val x = idx % bw
                x > comp.minX + cw * 0.65f && y > comp.minY + ch * 0.55f
            }
            val topSpanRatio = comp.points.count { idx -> idx / bw <= comp.minY + 3 }.toFloat() / comp.points.size
            val art = when {
                cw >= 2.2f * spacing && (endX - startX) >= 1.8f * spacing && rightDropPts < 8 -> "BEND_HOLD_UP"
                rightDropPts >= 6 && cw >= 1.0f * spacing && topSpanRatio < 0.45f -> {
                    if (abs(peakX - startX) <= 0.38f * spacing && topSpanRatio >= 0.14f) "PREBEND_REL" else "BEND_UP_REL"
                }
                else -> "BEND_UP"
            }
            hints += TablatureTechniqueHint(measureNumber, startX, art, spanEndX = endX)
            continue
        }

        // Concave header slur/tie arches above line 1
        if (isSlurArc(comp, bw, spacing)) {
            excludedHeaderComps += comp
            hints += TablatureTechniqueHint(
                measure = measureNumber,
                x = effectiveX0 + comp.minX.toFloat(),
                art = "SLUR_ARC",
                stringNumber = null,
                spanEndX = effectiveX0 + comp.maxX.toFloat()
            )
        }
    }

    // Detect collinear dashed spans (P.M.---- / let ring ----)
    val dashBoxes = comps.filter { comp ->
        comp !in excludedHeaderComps && comp.maxY < staffTopDy &&
            (comp.maxX - comp.minX + 1) in 3..(0.85f * spacing).roundToInt() &&
            (comp.maxY - comp.minY + 1) <= maxOf(4, (0.25f * spacing).roundToInt())
    }.sortedBy { it.minX }
    val usedDash = BooleanArray(dashBoxes.size)
    for (i in dashBoxes.indices) {
        if (usedDash[i]) continue
        val base = dashBoxes[i]
        val baseCy = (base.minY + base.maxY) / 2f
        val chain = mutableListOf(base)
        var lastX = base.maxX
        for (j in i + 1 until dashBoxes.size) {
            if (usedDash[j]) continue
            val cand = dashBoxes[j]
            val candCy = (cand.minY + cand.maxY) / 2f
            val gap = cand.minX - lastX
            if (abs(candCy - baseCy) <= 3f && gap in 2..(1.4f * spacing).roundToInt()) {
                chain += cand
                lastX = cand.maxX
            }
        }
        if (chain.size >= 3) {
            chain.forEach { d ->
                excludedHeaderComps += d
                val idx = dashBoxes.indexOf(d)
                if (idx >= 0) usedDash[idx] = true
            }
            hints += TablatureTechniqueHint(
                measure = measureNumber,
                x = effectiveX0 + chain.first().minX.toFloat(),
                art = "SPAN_DASH",
                spanEndX = effectiveX0 + chain.last().maxX.toFloat()
            )
        }
    }

    // Extract compact non-curve header glyph clusters (tiny 'P', 'H', 'sl.', 'tr', '1/2', 'full')
    val glyphMinDy = maxOf(0, (lines.first() - 2.4f * spacing).roundToInt() - yTop)
    val glyphMaxDy = (staffTopDy + (0.25f * spacing).roundToInt()).coerceAtMost(mh - 1)
    val glyphComps = comps.filter { comp ->
        if (comp in excludedHeaderComps) return@filter false
        val cw = comp.maxX - comp.minX + 1
        val ch = comp.maxY - comp.minY + 1
        val isVibratoSegment = cw > 2.2f * spacing && ch <= 0.35f * spacing
        !isVibratoSegment && comp.minY >= glyphMinDy && comp.maxY <= glyphMaxDy &&
            ch >= 0.25f * spacing && ch <= 1.35f * spacing &&
            cw in 2..(3.8f * spacing).roundToInt()
    }.sortedBy { it.minX }

    val mergedHeaderClusters = mutableListOf<ComponentBox>()
    for (c in glyphComps) {
        val prev = mergedHeaderClusters.lastOrNull()
        if (prev != null &&
            c.minX - prev.maxX <= 0.45f * spacing &&
            (c.maxX - prev.minX + 1) <= 4.2f * spacing &&
            minOf(prev.maxY, c.maxY) >= maxOf(prev.minY, c.minY) - maxOf(2, (0.25f * spacing).roundToInt())
        ) {
            prev.minX = minOf(prev.minX, c.minX)
            prev.minY = minOf(prev.minY, c.minY)
            prev.maxX = maxOf(prev.maxX, c.maxX)
            prev.maxY = maxOf(prev.maxY, c.maxY)
            prev.points.addAll(c.points)
        } else {
            mergedHeaderClusters += ComponentBox(c.minX, c.minY, c.maxX, c.maxY, c.points.toMutableList())
        }
    }

    val headerSlots = mergedHeaderClusters.mapNotNull { box ->
        val gw = box.maxX - box.minX + 1
        val gh = box.maxY - box.minY + 1
        if (gh < 0.35f * spacing) return@mapNotNull null
        val patch = BooleanArray(gw * gh)
        for (py in 0 until gh) {
            for (px in 0 until gw) {
                patch[py * gw + px] = headerGrid[(box.minY + py) * bw + (box.minX + px)]
            }
        }
        AnalyzedHeaderSlot(
            measure = measureNumber,
            origLeft = (effectiveX0 + box.minX).toFloat(),
            origTop = (yTop + box.minY).toFloat(),
            origRight = (effectiveX0 + box.maxX + 1).toFloat(),
            origBottom = (yTop + box.maxY + 1).toFloat(),
            width = gw,
            height = gh,
            pixels = patch
        )
    }

    return HeaderAnalysisResult(hints, headerSlots)
}

internal fun detectStaffSlurArcs(
    grid: BooleanArray,
    bw: Int,
    mh: Int,
    lines: List<Int>,
    yTop: Int,
    effectiveX0: Int,
    spacing: Float,
    measureNumber: Int
): List<TablatureTechniqueHint> {
    val scanTop = maxOf(0, (lines.first() - yTop - 3))
    val staffGrid = BooleanArray(bw * mh) { idx ->
        val dy = idx / bw
        dy >= scanTop && grid[idx]
    }
    val comps = findComponents(staffGrid, bw, mh)
    val hints = mutableListOf<TablatureTechniqueHint>()
    for (comp in comps) {
        val info = classifySlurArc(comp, bw, spacing) ?: continue
        val midY = yTop + (comp.minY + comp.maxY) / 2f
        val preferredString = if (info == 1) { // cap ⌒ above string
            lines.indices.filter { lines[it] >= midY - 0.35f * spacing }
                .minByOrNull { abs(lines[it] - midY) }
        } else { // cup ︶ below string
            lines.indices.filter { lines[it] <= midY + 0.35f * spacing }
                .minByOrNull { abs(lines[it] - midY) }
        } ?: lines.indices.minByOrNull { abs(lines[it] - midY) } ?: 0
        comp.points.forEach { grid[it] = false }
        hints += TablatureTechniqueHint(
            measure = measureNumber,
            x = effectiveX0 + comp.minX.toFloat(),
            art = "SLUR_ARC",
            stringNumber = preferredString + 1,
            spanEndX = effectiveX0 + comp.maxX.toFloat()
        )
    }
    return hints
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

private fun isSlurArc(comp: ComponentBox, bw: Int, spacing: Float): Boolean =
    classifySlurArc(comp, bw, spacing) != null

// Returns 1 for cap (⌒), -1 for cup (︶), null otherwise
private fun classifySlurArc(comp: ComponentBox, bw: Int, spacing: Float): Int? {
    val cw = comp.maxX - comp.minX + 1
    val ch = comp.maxY - comp.minY + 1
    if (cw < 0.68f * spacing || cw > 5.5f * spacing) return null
    if (ch < 3 || ch > 1.25f * spacing) return null
    val colYs = HashMap<Int, MutableList<Int>>()
    for (idx in comp.points) {
        colYs.getOrPut(idx % bw) { mutableListOf() }.add(idx / bw)
    }
    val coverage = colYs.size.toFloat() / cw
    if (coverage < 0.65f) return null
    val meanSpan = colYs.values.map { ys -> ys.max() - ys.min() + 1 }.average().toFloat()
    if (meanSpan > maxOf(3.2f, 0.25f * spacing)) return null

    val b1 = comp.minX + cw / 3f
    val b2 = comp.minX + 2f * cw / 3f
    val leftYs = mutableListOf<Float>()
    val midYs = mutableListOf<Float>()
    val rightYs = mutableListOf<Float>()
    for ((x, ys) in colYs) {
        val colMean = ys.average().toFloat()
        when {
            x < b1 -> leftYs += colMean
            x < b2 -> midYs += colMean
            else -> rightYs += colMean
        }
    }
    if (leftYs.isEmpty() || midYs.isEmpty() || rightYs.isEmpty()) return null
    val yL = leftYs.average().toFloat()
    val yM = midYs.average().toFloat()
    val yR = rightYs.average().toFloat()
    if (abs(yL - yR) > maxOf(5.0f, 0.45f * ch)) return null
    val minCurveDelta = maxOf(1.3f, 0.08f * spacing)
    return when {
        yM <= minOf(yL, yR) - minCurveDelta -> 1
        yM >= maxOf(yL, yR) + minCurveDelta -> -1
        else -> null
    }
}
