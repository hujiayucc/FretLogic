package com.hujiayucc.fretlogic.ui.score.recognition

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt

internal data class CircleInfo(val minX: Int, val maxX: Int, val centerX: Float)

internal data class StemRhythm(
    val x: Int,
    val bottomY: Int,
    val rawBeams: Int,
    var hasDot: Boolean,
    val inCircle: Boolean,
    var isTriplet: Boolean,
    var beats: Float = 0.25f
)

internal data class ComponentBox(
    var minX: Int,
    var minY: Int,
    var maxX: Int,
    var maxY: Int,
    val points: MutableList<Int>
)

internal fun detectStemsBelowStaff(
    luma: IntArray,
    w: Int,
    h: Int,
    lines: List<Int>,
    xStart: Int,
    xEnd: Int,
    spacing: Float
): List<Int> {
    val stemY0 = (lines.last() + 2).coerceAtMost(h - 1)
    val stemY1 = (lines.last() + (spacing * 3.0f).roundToInt()).coerceAtMost(h - 1)
    val stemTopY1 = (lines.last() + (spacing * 1.35f).roundToInt()).coerceAtMost(h - 1)
    val checkY = minOf(h - 1, stemY0 + maxOf(3, (spacing * 0.3f).roundToInt()))
    val cols = mutableListOf<Int>()
    for (x in xStart..xEnd) {
        var darkStem = 0
        for (y in stemY0 until stemY1) {
            val m = minOf(
                luma[y * w + x],
                luma[y * w + maxOf(xStart, x - 1)],
                luma[y * w + minOf(xEnd, x + 1)]
            )
            if (m < 180) darkStem++
        }
        var upperDark = 0
        for (y in stemY0 until stemTopY1) {
            if (luma[y * w + x] < 185) upperDark++
        }
        if (darkStem >= (spacing * 0.5f).toInt() && upperDark >= (spacing * 0.45f).toInt()) {
            val leftClear = x - 4 < xStart || luma[checkY * w + (x - 4)] > 180
            val rightClear = x + 4 > xEnd || luma[checkY * w + (x + 4)] > 180
            if (leftClear || rightClear) cols += x
        }
    }
    val runs = mutableListOf<MutableList<Int>>()
    cols.forEach { x ->
        val current = runs.lastOrNull()
        if (current == null || x > current.last() + 2) runs += mutableListOf(x)
        else current += x
    }
    return runs.filter { it.size <= 5 }.map { it.average().roundToInt() }
}

internal fun stripVerticalStemsInStaff(grid: BooleanArray, bw: Int, mh: Int, stems: List<Int>, effectiveX0: Int) {
    for (sx in stems) {
        val sdx = sx - effectiveX0
        if (sdx !in 0 until bw) continue
        var curDy = mh - 1
        while (curDy >= 0) {
            val cols = (maxOf(0, sdx - 2)..minOf(bw - 1, sdx + 2)).filter { grid[curDy * bw + it] }
            if (cols.isEmpty()) {
                if (curDy >= 2) {
                    val gapAbove = (1..2).none { k ->
                        (maxOf(0, sdx - 2)..minOf(bw - 1, sdx + 2)).any { grid[(curDy - k) * bw + it] }
                    }
                    if (gapAbove) break
                }
            } else {
                val leftD = sdx - 4 >= 0 && grid[curDy * bw + (sdx - 4)]
                val rightD = sdx + 4 < bw && grid[curDy * bw + (sdx + 4)]
                if (!leftD && !rightD) {
                    cols.forEach { grid[curDy * bw + it] = false }
                }
            }
            curDy--
        }
    }
}

internal fun detectAndStripCircles(
    grid: BooleanArray,
    bw: Int,
    mh: Int,
    spacing: Float,
    effectiveX0: Int
): List<CircleInfo> {
    val comps = findComponents(grid, bw, mh)
    val circles = mutableListOf<CircleInfo>()
    for (comp in comps) {
        val cw = comp.maxX - comp.minX + 1
        val ch = comp.maxY - comp.minY + 1
        if (ch < 1.25f * spacing || cw < 1.15f * spacing) continue
        val hasDetachedInner = comps.any { other ->
            other !== comp && other.minX >= comp.minX && other.maxX <= comp.maxX &&
                other.minY >= comp.minY && other.maxY <= comp.maxY && other.points.size >= 8
        }
        if (hasDetachedInner) {
            comp.points.forEach { grid[it] = false }
            circles += CircleInfo(
                effectiveX0 + comp.minX,
                effectiveX0 + comp.maxX,
                effectiveX0 + (comp.minX + comp.maxX) / 2f
            )
        } else if (stripOuterOvalFromComponent(grid, bw, comp)) {
            circles += CircleInfo(
                effectiveX0 + comp.minX,
                effectiveX0 + comp.maxX,
                effectiveX0 + (comp.minX + comp.maxX) / 2f
            )
        }
    }
    return circles
}

private fun stripOuterOvalFromComponent(grid: BooleanArray, bw: Int, comp: ComponentBox): Boolean {
    val cw = comp.maxX - comp.minX + 1
    val ch = comp.maxY - comp.minY + 1
    val topXs = comp.points.filter { it / bw <= comp.minY + 1 }.map { it % bw }
    val botXs = comp.points.filter { it / bw >= comp.maxY - 1 }.map { it % bw }
    val midY = (comp.minY + comp.maxY) / 2
    val midXs = comp.points.filter { abs(it / bw - midY) <= 1 }.map { it % bw }
    if (topXs.isEmpty() || botXs.isEmpty() || midXs.isEmpty()) return false
    val topSpan = topXs.max() - topXs.min() + 1
    val botSpan = botXs.max() - botXs.min() + 1
    if (topSpan > cw * 0.75f || botSpan > cw * 0.75f || midXs.min() > comp.minX + 2 || midXs.max() < comp.maxX - 2) {
        return false
    }
    val cx0 = (comp.minX + comp.maxX) / 2f
    val cy0 = (comp.minY + comp.maxY) / 2f
    val rx = (cw / 2f - 1f).coerceAtLeast(1f)
    val ry = (ch / 2f - 1f).coerceAtLeast(1f)
    val ringPts = mutableListOf<Int>()
    for (idx in comp.points) {
        val py = idx / bw
        val px = idx % bw
        val normDist = ((px - cx0) / rx) * ((px - cx0) / rx) + ((py - cy0) / ry) * ((py - cy0) / ry)
        if (normDist >= 0.72f || py <= comp.minY + 2 || py >= comp.maxY - 2) {
            ringPts += idx
        }
    }
    if (ringPts.size < 20) return false
    val sectors = BooleanArray(16)
    for (idx in ringPts) {
        val py = idx / bw
        val px = idx % bw
        val sector = (((atan2((py - cy0).toDouble(), (px - cx0).toDouble()) + PI) / (2.0 * PI)) * 16).toInt()
            .coerceIn(0, 15)
        sectors[sector] = true
    }
    if (sectors.count { it } < 13) return false
    ringPts.forEach { grid[it] = false }
    return true
}

internal fun augmentHalfNoteStemsUnderCircles(
    luma: IntArray,
    w: Int,
    h: Int,
    lines: List<Int>,
    effectiveX0: Int,
    xEnd: Int,
    spacing: Float,
    circles: List<CircleInfo>,
    rawStems: List<Int>
): List<Int> {
    val all = rawStems.toMutableList()
    val cY0 = (lines.last() + spacing * 0.75f).roundToInt().coerceAtMost(h - 1)
    val cY1 = (lines.last() + spacing * 3.2f).roundToInt().coerceAtMost(h - 1)
    val midY = (cY0 + cY1) / 2
    for (circle in circles) {
        if (all.any { abs(it - circle.centerX) <= spacing * 0.65f }) continue
        val scanL = maxOf(effectiveX0, (circle.centerX - 0.38f * spacing).roundToInt())
        val scanR = minOf(xEnd, (circle.centerX + 0.38f * spacing).roundToInt())
        var bestX = -1
        var bestDark = 0
        for (x in scanL..scanR) {
            var dark = 0
            for (y in cY0..cY1) {
                if (luma[y * w + x] < 175) dark++
            }
            val leftClear = x - 3 < effectiveX0 || luma[midY * w + (x - 3)] > 180
            val rightClear = x + 3 > xEnd || luma[midY * w + (x + 3)] > 180
            if (dark >= (spacing * 0.42f).toInt() && (leftClear || rightClear) && dark > bestDark) {
                bestDark = dark
                bestX = x
            }
        }
        if (bestX >= 0) all += bestX
    }
    return all.sorted()
}

internal fun extractStemRhythm(
    luma: IntArray,
    w: Int,
    h: Int,
    lines: List<Int>,
    effectiveX0: Int,
    xEnd: Int,
    spacing: Float,
    stems: List<Int>,
    circles: List<CircleInfo>
): List<StemRhythm> {
    val stemY0 = (lines.last() + 2).coerceAtMost(h - 1)
    val maxScanY = (lines.last() + (spacing * 3.8f).roundToInt()).coerceAtMost(h - 1)
    val list = mutableListOf<StemRhythm>()

    for ((idx, sx) in stems.withIndex()) {
        var bot = stemY0
        var runDark = 0
        var gap = 0
        val minStemRun = maxOf(6, (spacing * 0.45f).roundToInt())
        for (y in stemY0 until maxScanY) {
            val dark = (maxOf(effectiveX0, sx - 2)..minOf(xEnd, sx + 2)).any { x -> luma[y * w + x] < 175 }
            if (dark) {
                bot = y
                runDark++
                gap = 0
            } else if (runDark >= minStemRun) {
                gap++
                if (gap >= 5) break
            } else {
                runDark = 0
            }
        }
        fun countBeams(dirSign: Int): Int {
            val xNear = sx + dirSign * 4
            val xFar = sx + dirSign * maxOf(10, (spacing * 0.65f).roundToInt())
            val a = minOf(xNear, xFar)
            val b = maxOf(xNear, xFar)
            if (a < effectiveX0 || b > xEnd) return 0
            val yFrom = maxOf(stemY0, bot - (spacing * 1.45f).roundToInt())
            val yTo = minOf(h - 1, bot + 2)
            var inBeam = false
            var count = 0
            for (y in yFrom..yTo) {
                val ratio = (a..b).count { x -> luma[y * w + x] < 165 }.toFloat() / (b - a + 1)
                if (ratio >= 0.75f) {
                    if (!inBeam) {
                        count++
                        inBeam = true
                    }
                } else {
                    inBeam = false
                }
            }
            return count
        }
        val beams = minOf(3, maxOf(countBeams(-1), countBeams(1)))
        val inCircle = circles.any { sx >= it.minX - 0.4f * spacing && sx <= it.maxX + 0.4f * spacing }
        val nextSx = stems.getOrNull(idx + 1) ?: (xEnd + 10)
        val dotX0 = minOf(xEnd, sx + 4)
        val dotX1 = minOf(xEnd, minOf(sx + (spacing * 0.85f).roundToInt(), nextSx - 4))
        var hasDot = false
        if (!inCircle && dotX1 >= dotX0) {
            val dy0 = maxOf(stemY0, bot - (spacing * 0.5f).roundToInt())
            val dy1 = minOf(h - 1, bot + 3)
            val dotCols = (dotX0..dotX1).filter { x -> (dy0..dy1).any { y -> luma[y * w + x] < 155 } }
            if (dotCols.size in 2..6) {
                val pts = dotCols.sumOf { x -> (dy0..dy1).count { y -> luma[y * w + x] < 155 } }
                val rightAfter = dotCols.last() + 2
                val clearAfter = rightAfter > xEnd || (dy0..dy1).all { y -> luma[y * w + rightAfter] > 180 }
                if (pts in 6..30 && clearAfter) hasDot = true
            }
        }
        list += StemRhythm(sx, bot, beams, hasDot, inCircle, false)
    }

    // Detect triplet groups ('3' digit below middle of 3 consecutive beamed stems)
    var k = 0
    while (k + 2 < list.size) {
        val s0 = list[k]
        val s1 = list[k + 1]
        val s2 = list[k + 2]
        if (s0.rawBeams >= 1 && s1.rawBeams >= 1 && s2.rawBeams >= 1) {
            val ty0 = minOf(h - 1, s1.bottomY + 3)
            val ty1 = minOf(h - 1, s1.bottomY + (spacing * 1.4f).roundToInt())
            val tx0 = maxOf(effectiveX0, s1.x - (spacing * 0.5f).roundToInt())
            val tx1 = minOf(xEnd, s1.x + (spacing * 0.5f).roundToInt())
            var ink = 0
            for (y in ty0 until ty1) {
                for (x in tx0..tx1) {
                    if (luma[y * w + x] < 160) ink++
                }
            }
            if (ink >= 15) {
                val commonBeam = minOf(s0.rawBeams, s1.rawBeams, s2.rawBeams)
                val tripletBeats = if (commonBeam <= 1) 1f / 3f else 1f / 6f
                for (s in listOf(s0, s1, s2)) {
                    s.isTriplet = true
                    s.hasDot = false
                    s.beats = tripletBeats
                }
                k += 3
                continue
            }
        }
        k++
    }

    for (st in list) {
        if (st.isTriplet) continue
        st.beats = if (st.inCircle && st.rawBeams == 0) {
            2.0f
        } else {
            val base = when (st.rawBeams) {
                0 -> 1.0f
                1 -> 0.5f
                2 -> 0.25f
                else -> 0.125f
            }
            if (st.hasDot) base * 1.5f else base
        }
    }
    return list
}

internal fun detectAndStripOpeningRest(
    grid: BooleanArray,
    bw: Int,
    mh: Int,
    lines: List<Int>,
    yTop: Int,
    effectiveX0: Int,
    spacing: Float,
    stems: List<StemRhythm>,
    circles: List<CircleInfo>
): Float {
    if (stems.isEmpty()) return 0f
    val rlDx = (stems.first().x - 0.45f * spacing - effectiveX0).roundToInt()
    if (rlDx <= 0) return 0f
    val comps = findComponents(grid, bw, mh).filter { comp ->
        val midX = effectiveX0 + (comp.minX + comp.maxX) / 2f
        comp.maxX < rlDx && circles.none { midX >= it.minX && midX <= it.maxX }
    }.sortedBy { it.minX }

    val clusters = mutableListOf<Triple<Int, Int, MutableList<ComponentBox>>>()
    for (c in comps) {
        val last = clusters.lastOrNull()
        if (last != null && c.minX <= last.second + (0.3f * spacing)) {
            clusters[clusters.lastIndex] = Triple(last.first, maxOf(last.second, c.maxX), last.third.apply { add(c) })
        } else {
            clusters += Triple(c.minX, c.maxX, mutableListOf(c))
        }
    }
    for ((cx0, cx1, group) in clusters) {
        val gy0 = yTop + group.minOf { it.minY }
        val gy1 = yTop + group.maxOf { it.maxY }
        val cw = cx1 - cx0 + 1
        if (cw <= 4 && (gy1 - gy0) >= (lines.last() - lines.first()) * 0.80f) {
            group.forEach { comp -> comp.points.forEach { grid[it] = false } }
            continue
        }
        val orderedGroup = group.sortedBy { it.minY }
        val hasRepeatDotGap = orderedGroup.zipWithNext().any { (upper, lower) ->
            lower.minY - upper.maxY > (0.35f * spacing).roundToInt()
        } && orderedGroup.all { (it.maxY - it.minY + 1) <= (0.65f * spacing).roundToInt() }
        if (hasRepeatDotGap) {
            group.forEach { comp -> comp.points.forEach { grid[it] = false } }
            continue
        }
        if (cw <= 1.0f * spacing && (gy1 - gy0) >= 1.15f * spacing) {
            group.forEach { comp -> comp.points.forEach { grid[it] = false } }
            return 0.25f
        }
        if (group.size == 1 && cw <= 0.9f * spacing) {
            val c = group.single()
            val crossesGap = c.points.any { idx ->
                val py = yTop + idx / bw
                (0 until 5).any { k -> abs(py - (lines[k] + lines[k + 1]) / 2f) <= 1.5f }
            }
            val midY = (gy0 + gy1) / 2f
            val onString = lines.any { abs(midY - it) <= 0.25f * spacing }
            if (crossesGap && !onString) {
                c.points.forEach { grid[it] = false }
                return 0.5f
            }
        }
    }
    return 0f
}

internal fun findComponents(grid: BooleanArray, bw: Int, mh: Int): List<ComponentBox> {
    val visited = BooleanArray(bw * mh)
    val queue = IntArray(bw * mh)
    val comps = mutableListOf<ComponentBox>()
    for (sy in 0 until mh) {
        for (sx in 0 until bw) {
            val startIdx = sy * bw + sx
            if (!grid[startIdx] || visited[startIdx]) continue
            var head = 0
            var tail = 0
            queue[tail++] = startIdx
            visited[startIdx] = true
            val pts = mutableListOf<Int>()
            var minX = sx
            var maxX = sx
            var minY = sy
            var maxY = sy
            while (head < tail) {
                val idx = queue[head++]
                pts += idx
                val cy = idx / bw
                val cx = idx % bw
                if (cx < minX) minX = cx
                if (cx > maxX) maxX = cx
                if (cy < minY) minY = cy
                if (cy > maxY) maxY = cy
                for (ny in maxOf(0, cy - 1)..minOf(mh - 1, cy + 1)) {
                    for (nx in maxOf(0, cx - 1)..minOf(bw - 1, cx + 1)) {
                        val nIdx = ny * bw + nx
                        if (grid[nIdx] && !visited[nIdx]) {
                            visited[nIdx] = true
                            queue[tail++] = nIdx
                        }
                    }
                }
            }
            comps += ComponentBox(minX, minY, maxX, maxY, pts)
        }
    }
    return comps
}

internal fun mergeVerticallySplitGlyphs(comps: List<ComponentBox>): List<ComponentBox> {
    val sorted = comps.sortedBy { it.minX }
    val merged = mutableListOf<ComponentBox>()
    for (c in sorted) {
        val prev = merged.lastOrNull()
        if (prev != null && c.minX < prev.maxX && c.minY <= prev.maxY + 3 && prev.minY <= c.maxY + 3) {
            prev.minX = minOf(prev.minX, c.minX)
            prev.minY = minOf(prev.minY, c.minY)
            prev.maxX = maxOf(prev.maxX, c.maxX)
            prev.maxY = maxOf(prev.maxY, c.maxY)
            prev.points.addAll(c.points)
        } else {
            merged += ComponentBox(c.minX, c.minY, c.maxX, c.maxY, c.points.toMutableList())
        }
    }
    return merged
}

internal fun isDiagonalSlash(comp: ComponentBox, bw: Int, ldy: Int, spacing: Float): Boolean {
    val cw = comp.maxX - comp.minX + 1
    val ch = comp.maxY - comp.minY + 1
    if (ch < 0.22f * spacing || ch > 1.05f * spacing || cw < 0.24f * spacing || cw > 1.35f * spacing) {
        return false
    }
    if (abs((comp.minY + comp.maxY) / 2f - ldy) > 0.32f * spacing) return false
    val cxMid = (comp.minX + comp.maxX) / 2f
    val cyMid = (comp.minY + comp.maxY) / 2f
    var tl = 0
    var tr = 0
    var bl = 0
    var br = 0
    for (idx in comp.points) {
        val cy = idx / bw
        val cx = idx % bw
        if (abs(cy - ldy) <= 1 && abs(cx - cxMid) > 3f) continue
        if (cy < cyMid - 0.5f && cx < cxMid - 0.5f) tl++
        else if (cy < cyMid - 0.5f && cx > cxMid + 0.5f) tr++
        else if (cy > cyMid + 0.5f && cx < cxMid - 0.5f) bl++
        else if (cy > cyMid + 0.5f && cx > cxMid + 0.5f) br++
    }
    val tot = tl + tr + bl + br
    if (tot < 6) return false
    val slashUp = tr >= 2 && bl >= 2 && (tl + br) <= tot * 0.14f
    val slashDown = tl >= 2 && br >= 2 && (tr + bl) <= tot * 0.14f
    return slashUp || slashDown
}

internal fun mergeTrueOverlappingX(comps: List<ComponentBox>): List<ComponentBox> {
    val sorted = comps.sortedBy { it.minX }
    val out = mutableListOf<ComponentBox>()
    for (c in sorted) {
        val prev = out.lastOrNull()
        if (prev != null && c.minX < prev.maxX) {
            prev.minX = minOf(prev.minX, c.minX)
            prev.minY = minOf(prev.minY, c.minY)
            prev.maxX = maxOf(prev.maxX, c.maxX)
            prev.maxY = maxOf(prev.maxY, c.maxY)
        } else {
            out += ComponentBox(c.minX, c.minY, c.maxX, c.maxY, mutableListOf())
        }
    }
    return out
}

internal fun groupDigitsWithStems(
    comps: List<ComponentBox>,
    stemXs: List<Float>,
    effectiveX0: Float,
    spacing: Float
): List<ComponentBox> {
    val n = comps.size
    if (n == 0) return emptyList()
    val sorted = comps.sortedBy { it.minX }

    fun centerX(c: ComponentBox) = effectiveX0 + (c.minX + c.maxX) / 2f
    fun width(c: ComponentBox) = c.maxX - c.minX + 1
    fun closestStemDist(cx: Float) = if (stemXs.isEmpty()) 0f else stemXs.minOf { abs(it - cx) }

    fun canPair(c0: ComponentBox, c1: ComponentBox): Boolean {
        val gap = c1.minX - c0.maxX - 1
        val combW = c1.maxX - c0.minX + 1
        if (gap > 0.42f * spacing || combW > 1.55f * spacing) return false
        if (width(c0) > 0.65f * spacing) return false
        if (abs((c0.minY + c0.maxY) - (c1.minY + c1.maxY)) > 0.3f * spacing) return false
        return true
    }

    val dpCost = DoubleArray(n + 1) { 1e18 }
    val dpChoice = IntArray(n) { 1 }
    dpCost[n] = 0.0

    for (i in n - 1 downTo 0) {
        val c0 = sorted[i]
        val cx0 = centerX(c0)
        val d0 = closestStemDist(cx0)
        val singleCost = (if (stemXs.isNotEmpty() && d0 <= 0.55f * spacing) d0 else 0.35f * spacing) + 0.18f * spacing
        var bestCost = singleCost + dpCost[i + 1]
        var choice = 1

        if (i + 1 < n && canPair(c0, sorted[i + 1])) {
            val c1 = sorted[i + 1]
            val cx1 = centerX(c1)
            val combCx = effectiveX0 + (c0.minX + c1.maxX) / 2f
            val dComb = closestStemDist(combCx)
            val d1 = closestStemDist(cx1)
            val s0 = stemXs.minByOrNull { abs(it - cx0) }
            val s1 = stemXs.minByOrNull { abs(it - cx1) }
            val twoStems = s0 != null && s1 != null && s0 != s1 &&
                abs(s0 - cx0) <= 0.45f * spacing && abs(s1 - cx1) <= 0.45f * spacing
            if (!twoStems) {
                val gap = c1.minX - c0.maxX - 1
                val pairCost = if (stemXs.isNotEmpty() && dComb <= 0.45f * spacing) {
                    dComb + maxOf(0, gap) * 0.08f
                } else if (stemXs.isEmpty() || (d0 > 0.55f * spacing && d1 > 0.55f * spacing)) {
                    if (gap <= 0.35f * spacing) 0.20f * spacing + maxOf(0, gap) * 0.25f else 1e9f
                } else {
                    1e9f
                }
                if (pairCost + dpCost[i + 2] < bestCost) {
                    bestCost = pairCost + dpCost[i + 2]
                    choice = 2
                }
            }
        }
        dpCost[i] = bestCost
        dpChoice[i] = choice
    }

    val result = mutableListOf<ComponentBox>()
    var idx = 0
    while (idx < n) {
        if (dpChoice[idx] == 2 && idx + 1 < n) {
            val a = sorted[idx]
            val b = sorted[idx + 1]
            result += ComponentBox(a.minX, minOf(a.minY, b.minY), b.maxX, maxOf(a.maxY, b.maxY), mutableListOf())
            idx += 2
        } else {
            result += sorted[idx]
            idx += 1
        }
    }
    return result
}
