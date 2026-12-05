package com.hujiayucc.fretlogic.ui.score.recognition

import com.hujiayucc.fretlogic.core.theory.codec.TablatureMeasureHint
import com.hujiayucc.fretlogic.core.theory.codec.TablatureOcrToken
import com.hujiayucc.fretlogic.core.theory.codec.TablatureStaffSystem
import com.hujiayucc.fretlogic.core.theory.codec.TablatureStemHint
import com.hujiayucc.fretlogic.core.theory.codec.TablatureTechniqueHint
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.roundToInt

internal data class AnalyzedNoteSlot(
    val measure: Int,
    val stringNumber: Int,
    val origLeft: Float,
    val origTop: Float,
    val origRight: Float,
    val origBottom: Float,
    val width: Int,
    val height: Int,
    val pixels: BooleanArray,
    val preclassifiedText: String? = null
)

internal data class AnalyzedHeaderSlot(
    val measure: Int,
    val origLeft: Float,
    val origTop: Float,
    val origRight: Float,
    val origBottom: Float,
    val width: Int,
    val height: Int,
    val pixels: BooleanArray
)

internal data class AnalyzedChordDiagram(
    val measure: Int,
    val startX: Float,
    val centerX: Float,
    val boxLeft: Float,
    val boxTop: Float,
    val boxRight: Float,
    val boxBottom: Float,
    val labelTop: Float,
    val labelBottom: Float,
    val baseFretSlot: AnalyzedNoteSlot?,
    val relativeFrets: List<Int?>
)

internal data class AnalyzedMeasureResult(
    val measure: Int,
    val measureHint: TablatureMeasureHint,
    val noteSlots: List<AnalyzedNoteSlot>,
    val techniqueHints: List<TablatureTechniqueHint>,
    val headerSlots: List<AnalyzedHeaderSlot> = emptyList(),
    val chordDiagrams: List<AnalyzedChordDiagram> = emptyList()
)

internal data class DetectedStaffLayout(
    val systems: List<TablatureStaffSystem>,
    val headerCeilingsY: List<Float>
)

internal object TablaturePixelAnalyzer {
    private const val PI_DOUBLE = kotlin.math.PI

    fun detectSystems(luma: IntArray, width: Int, height: Int): DetectedStaffLayout {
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

    fun detectVibratoMarkers(
        luma: IntArray,
        width: Int,
        height: Int,
        systems: List<TablatureStaffSystem>,
        chordDiagrams: List<AnalyzedChordDiagram> = emptyList()
    ): List<TablatureOcrToken> =
        buildList {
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

    fun analyzeMeasure(
        luma: IntArray,
        width: Int,
        height: Int,
        system: TablatureStaffSystem,
        measureNumber: Int,
        leftBoundary: Float,
        rightBoundary: Float,
        isFirstInSystem: Boolean,
        isLastInSystem: Boolean,
        headerCeilingY: Float
    ): AnalyzedMeasureResult {
        val lines = system.stringLineY.map { it.roundToInt() }
        val spacing = (lines.last() - lines.first()) / 5f
        val staffSpan = lines.last() - lines.first()
        var xStart = (leftBoundary.roundToInt() + 3).coerceIn(0, width - 1)
        var xEnd = (rightBoundary.roundToInt() - 3).coerceIn(xStart, width - 1)

        // Advance past double/repeat vertical barlines at the left edge of any measure
        val scanFwd = minOf(xEnd, leftBoundary.roundToInt() + (1.25f * spacing).roundToInt())
        for (tx in xStart..scanFwd) {
            val darkV = (lines.first()..lines.last()).count { y -> isVertLinePixel(luma, width, height, tx, y) }
            if (darkV >= staffSpan * 0.85f) {
                xStart = maxOf(xStart, (tx + 3).coerceAtMost(xEnd))
            }
        }

        // Trim back before double/repeat vertical barlines at the right edge of any measure
        val scanBack = maxOf(xStart, rightBoundary.roundToInt() - (1.25f * spacing).roundToInt())
        for (tx in (rightBoundary.roundToInt() - 2) downTo scanBack) {
            if (tx !in xStart until width) continue
            val darkV = (lines.first()..lines.last()).count { y -> isVertLinePixel(luma, width, height, tx, y) }
            if (darkV >= staffSpan * 0.85f) {
                xEnd = minOf(xEnd, (tx - 2).coerceAtLeast(xStart))
            }
        }

        val effectiveX0 = if (isFirstInSystem) {
            skipLeftClefAndTimeSignature(luma, width, height, lines, spacing, xStart, xEnd)
        } else {
            xStart
        }
        val bw = (xEnd - effectiveX0 + 1).coerceAtLeast(1)
        val yTop = maxOf(headerCeilingY.roundToInt(), (lines.first() - 3.6f * spacing).roundToInt()).coerceAtLeast(0)
        val yBot = minOf(height - 1, (lines.last() + 0.75f * spacing).roundToInt())
        val mh = (yBot - yTop + 1).coerceAtLeast(1)
        val fgThresh = adaptiveForegroundThreshold(luma, width, effectiveX0, xEnd, lines.first(), lines.last())
        val grid = BooleanArray(bw * mh)
        for (dy in 0 until mh) {
            val y = yTop + dy
            for (dx in 0 until bw) {
                grid[dy * bw + dx] = luma[y * width + (effectiveX0 + dx)] < fgThresh
            }
        }

        val chordDiagrams = detectAndStripChordDiagrams(
            luma = luma,
            width = width,
            height = height,
            lines = lines,
            measureNumber = measureNumber,
            effectiveX0 = effectiveX0,
            xEnd = xEnd,
            spacing = spacing,
            fgThresh = fgThresh,
            grid = grid,
            bw = bw,
            mh = mh,
            yTop = yTop
        )

        removePureHorizontalStringLines(grid, bw, mh, lines, yTop)
        val wavyRolls = stripVerticalWavyRolls(grid, bw, mh, lines, yTop, effectiveX0, spacing)
        val rawStems = detectStemsBelowStaff(luma, width, height, lines, effectiveX0, xEnd, spacing)
        stripVerticalStemsInStaff(grid, bw, mh, rawStems, effectiveX0)

        val staffTopDy = ((lines.first() - 0.58f * spacing).roundToInt() - yTop).coerceAtLeast(0)
        val headerAnalysis = analyzeHeaderTechniques(grid, bw, mh, lines, yTop, staffTopDy, effectiveX0, spacing, measureNumber)
        stripHeaderBendTraces(grid, bw, mh, staffTopDy)

        val circles = detectAndStripCircles(grid, bw, mh, spacing, effectiveX0, yTop)
        val allStems = augmentHalfNoteStemsUnderCircles(luma, width, height, lines, effectiveX0, xEnd, spacing, circles, rawStems)
        val stemInfos = extractStemRhythm(luma, width, height, lines, effectiveX0, xEnd, spacing, allStems, circles)
        val openingRestBeats = detectAndStripOpeningRest(grid, bw, mh, lines, yTop, effectiveX0, spacing, stemInfos, circles)
        val staffSlurHints = detectStaffSlurArcs(grid, bw, mh, lines, yTop, effectiveX0, spacing, measureNumber)

        val techniqueHints = mutableListOf<TablatureTechniqueHint>()
        techniqueHints += headerAnalysis.hints
        techniqueHints += staffSlurHints

        val noteSlots = mutableListOf<AnalyzedNoteSlot>()
        val stemXs = stemInfos.map { it.x.toFloat() }
        for (sIdx in lines.indices) {
            val ly = lines[sIdx]
            val sy0 = maxOf(0, (ly - 0.52f * spacing).roundToInt() - yTop)
            val sy1 = minOf(mh - 1, (ly + 0.52f * spacing).roundToInt() - yTop)
            val sh = (sy1 - sy0 + 1).coerceAtLeast(1)
            val sgrid = BooleanArray(bw * sh)
            for (r in 0 until sh) {
                System.arraycopy(grid, (sy0 + r) * bw, sgrid, r * bw, bw)
            }
            val ldy = ly - yTop - sy0
            val comps = findComponents(sgrid, bw, sh).filterNot { comp ->
                val cw = comp.maxX - comp.minX + 1
                val ch = comp.maxY - comp.minY + 1
                cw <= 3 && ch >= sh - 1 && comp.minY == 0 && comp.maxY == sh - 1
            }
            val preMerged = mergeVerticallySplitGlyphs(comps)
            val digitComps = mutableListOf<ComponentBox>()
            val slashComps = mutableListOf<ComponentBox>()
            for (comp in preMerged) {
                val cw = comp.maxX - comp.minX + 1
                val ch = comp.maxY - comp.minY + 1
                val cyMid = (comp.minY + comp.maxY) / 2f
                if (isDiagonalSlash(comp, bw, ldy, spacing)) {
                    slashComps += comp
                    continue
                }
                if (ch < 0.45f * spacing || abs(cyMid - ldy) > 0.25f * spacing) continue
                if (comp.minY > ldy - 0.15f * spacing || comp.maxY < ldy + 0.15f * spacing) continue
                digitComps += comp
            }
            val mergedDigits = mergeTrueOverlappingX(digitComps)
            val grouped = groupDigitsWithStems(mergedDigits, stemXs, effectiveX0.toFloat(), spacing)

            for (slash in slashComps) {
                val leftBox = grouped.filter { it.maxX < slash.minX }.maxByOrNull { it.maxX }
                val rightBox = grouped.filter { it.minX > slash.maxX }.minByOrNull { it.minX }
                val leftGap = leftBox?.let { (slash.minX - it.maxX).toFloat() } ?: Float.POSITIVE_INFINITY
                val rightGap = rightBox?.let { (it.minX - slash.maxX).toFloat() } ?: Float.POSITIVE_INFINITY
                val slashMidX = effectiveX0 + (slash.minX + slash.maxX) / 2f
                when {
                    rightBox != null && rightGap <= 0.65f * spacing &&
                        (leftBox == null || leftGap > maxOf(0.85f * spacing, rightGap * 2.0f)) -> {
                        techniqueHints += TablatureTechniqueHint(
                            measure = measureNumber,
                            x = effectiveX0 + (rightBox.minX + rightBox.maxX) / 2f,
                            art = "SLIDE_IN",
                            stringNumber = sIdx + 1
                        )
                    }
                    leftBox != null && leftGap <= 0.65f * spacing &&
                        (rightBox == null || rightGap > maxOf(1.25f * spacing, leftGap * 2.4f)) -> {
                        techniqueHints += TablatureTechniqueHint(
                            measure = measureNumber,
                            x = effectiveX0 + (leftBox.minX + leftBox.maxX) / 2f,
                            art = "SLIDE_OUT",
                            stringNumber = sIdx + 1
                        )
                    }
                    else -> {
                        techniqueHints += TablatureTechniqueHint(
                            measure = measureNumber,
                            x = slashMidX,
                            art = "SLIDE",
                            stringNumber = sIdx + 1,
                            spanEndX = rightBox?.let { effectiveX0 + (it.minX + it.maxX) / 2f }
                        )
                    }
                }
            }

            for (box in grouped) {
                val gw = box.maxX - box.minX + 1
                val gh = box.maxY - box.minY + 1
                val patch = BooleanArray(gw * gh)
                for (py in 0 until gh) {
                    for (px in 0 until gw) {
                        patch[py * gw + px] = sgrid[(box.minY + py) * bw + (box.minX + px)]
                    }
                }
                val deadX = isDeadNoteCross(patch, gw, gh)
                val diamond = !deadX && isDiamondHarmonic(patch, gw, gh, spacing)
                if (diamond) {
                    techniqueHints += TablatureTechniqueHint(
                        measure = measureNumber,
                        x = effectiveX0 + (box.minX + box.maxX) / 2f,
                        art = "HARMONIC",
                        stringNumber = sIdx + 1
                    )
                }
                noteSlots += AnalyzedNoteSlot(
                    measure = measureNumber,
                    stringNumber = sIdx + 1,
                    origLeft = (effectiveX0 + box.minX).toFloat(),
                    origTop = (yTop + sy0 + box.minY).toFloat(),
                    origRight = (effectiveX0 + box.maxX + 1).toFloat(),
                    origBottom = (yTop + sy0 + box.maxY + 1).toFloat(),
                    width = gw,
                    height = gh,
                    pixels = patch,
                    preclassifiedText = if (deadX) "X" else null
                )
            }
        }

        val wholeNoteX = circles.firstOrNull()?.takeIf { stemInfos.isEmpty() }?.centerX
        val rollSpacingTol = spacing * 0.75f
        val emitMultiStringRolls = chordDiagrams.isNotEmpty()
        for (roll in wavyRolls) {
            val hasNoteAtRoll = noteSlots.any { slot ->
                val slotCx = (slot.origLeft + slot.origRight) / 2f
                abs(slotCx - roll.centerX) <= rollSpacingTol
            }
            if (!hasNoteAtRoll) {
                val spannedStrings = if (emitMultiStringRolls) {
                    val rollMinY = yTop + roll.minDy
                    val rollMaxY = yTop + roll.maxDy
                    lines.indices.filter { sIdx ->
                        lines[sIdx] >= rollMinY - 0.38f * spacing && lines[sIdx] <= rollMaxY + 0.38f * spacing
                    }
                } else emptyList()
                if (spannedStrings.isNotEmpty()) {
                    for (sIdx in spannedStrings) {
                        val rollRowY = lines[sIdx].toFloat()
                        noteSlots += AnalyzedNoteSlot(
                            measure = measureNumber,
                            stringNumber = sIdx + 1,
                            origLeft = roll.centerX - 3f,
                            origTop = rollRowY - 5f,
                            origRight = roll.centerX + 3f,
                            origBottom = rollRowY + 5f,
                            width = 1,
                            height = 1,
                            pixels = BooleanArray(1) { true },
                            preclassifiedText = "ROLL"
                        )
                    }
                } else {
                    val rollRowY = lines[minOf(4, lines.lastIndex)].toFloat()
                    noteSlots += AnalyzedNoteSlot(
                        measure = measureNumber,
                        stringNumber = minOf(5, lines.size),
                        origLeft = roll.centerX - 3f,
                        origTop = rollRowY - 5f,
                        origRight = roll.centerX + 3f,
                        origBottom = rollRowY + 5f,
                        width = 1,
                        height = 1,
                        pixels = BooleanArray(1) { true },
                        preclassifiedText = "X"
                    )
                }
            }
        }
        val interiorRestXs = detectInteriorRestDashes(grid, bw, mh, lines, yTop, effectiveX0, spacing, noteSlots, stemInfos)
        val restDashCount = if (noteSlots.isEmpty()) {
            maxOf(interiorRestXs.size, countInterStringRestDashes(grid, bw, mh, lines, yTop, spacing))
        } else 0
        val isConfirmedRest = noteSlots.isEmpty() && (restDashCount > 0 || openingRestBeats > 0f)
        val measureHint = TablatureMeasureHint(
            measure = measureNumber,
            openingRestBeats = openingRestBeats,
            stems = stemInfos.map { TablatureStemHint(it.x.toFloat(), it.beats, it.isTriplet) },
            wholeNoteX = wholeNoteX,
            isConfirmedRest = isConfirmedRest,
            rests = interiorRestXs.map { rx -> TablatureStemHint(rx, 1.0f) }
        )
        return AnalyzedMeasureResult(measureNumber, measureHint, noteSlots, techniqueHints, headerAnalysis.headerSlots, chordDiagrams)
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

    private fun isVertLinePixel(luma: IntArray, w: Int, h: Int, x: Int, y: Int): Boolean {
        val v = luma[y * w + x]
        if (v >= 185) return false
        if (v < 135) return true
        val left = if (x >= 3) luma[y * w + (x - 3)] else 255
        val right = if (x + 3 < w) luma[y * w + (x + 3)] else 255
        return maxOf(left, right) - v >= 35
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

    private fun adaptiveForegroundThreshold(luma: IntArray, w: Int, x0: Int, x1: Int, y0: Int, y1: Int): Int {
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

    private fun skipLeftClefAndTimeSignature(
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

    private fun removePureHorizontalStringLines(grid: BooleanArray, bw: Int, mh: Int, lines: List<Int>, yTop: Int) {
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

    private fun detectStemsBelowStaff(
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

    private fun stripVerticalStemsInStaff(grid: BooleanArray, bw: Int, mh: Int, stems: List<Int>, effectiveX0: Int) {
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

    private data class HeaderAnalysisResult(
        val hints: List<TablatureTechniqueHint>,
        val headerSlots: List<AnalyzedHeaderSlot>
    )

    private data class WavyRollSpan(
        val centerX: Float,
        val minDy: Int,
        val maxDy: Int
    )

    private fun detectAndStripChordDiagrams(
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

    private fun stripVerticalWavyRolls(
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

    private fun detectInteriorRestDashes(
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

    private fun countInterStringRestDashes(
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

    private fun analyzeHeaderTechniques(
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

    private fun detectStaffSlurArcs(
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

    private fun isDeadNoteCross(patch: BooleanArray, w: Int, h: Int): Boolean {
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

    private fun isDiamondHarmonic(patch: BooleanArray, w: Int, h: Int, spacing: Float): Boolean {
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

    private fun stripHeaderBendTraces(grid: BooleanArray, bw: Int, mh: Int, staffTopDy: Int) {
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

    private data class CircleInfo(val minX: Int, val maxX: Int, val centerX: Float)

    private fun detectAndStripCircles(
        grid: BooleanArray,
        bw: Int,
        mh: Int,
        spacing: Float,
        effectiveX0: Int,
        yTop: Int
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
            val sector = (((atan2((py - cy0).toDouble(), (px - cx0).toDouble()) + PI_DOUBLE) / (2.0 * PI_DOUBLE)) * 16).toInt()
                .coerceIn(0, 15)
            sectors[sector] = true
        }
        if (sectors.count { it } < 13) return false
        ringPts.forEach { grid[it] = false }
        return true
    }

    private fun augmentHalfNoteStemsUnderCircles(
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

    private data class StemRhythm(
        val x: Int,
        val bottomY: Int,
        val rawBeams: Int,
        var hasDot: Boolean,
        val inCircle: Boolean,
        var isTriplet: Boolean,
        var beats: Float = 0.25f
    )

    private fun extractStemRhythm(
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

    private fun detectAndStripOpeningRest(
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

    private data class ComponentBox(
        var minX: Int,
        var minY: Int,
        var maxX: Int,
        var maxY: Int,
        val points: MutableList<Int>
    )

    private fun findComponents(grid: BooleanArray, bw: Int, mh: Int): List<ComponentBox> {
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

    private fun mergeVerticallySplitGlyphs(comps: List<ComponentBox>): List<ComponentBox> {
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

    private fun isDiagonalSlash(comp: ComponentBox, bw: Int, ldy: Int, spacing: Float): Boolean {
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

    private fun mergeTrueOverlappingX(comps: List<ComponentBox>): List<ComponentBox> {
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

    private fun groupDigitsWithStems(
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
}
