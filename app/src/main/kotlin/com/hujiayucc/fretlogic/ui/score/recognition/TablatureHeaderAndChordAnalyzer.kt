package com.hujiayucc.fretlogic.ui.score.recognition

import com.hujiayucc.fretlogic.core.theory.codec.TablatureTechniqueHint
import kotlin.math.abs
import kotlin.math.roundToInt

internal data class HeaderAnalysisResult(
    val hints: List<TablatureTechniqueHint>,
    val headerSlots: List<AnalyzedHeaderSlot>
)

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
