package com.hujiayucc.fretlogic.ui.score.recognition

import com.hujiayucc.fretlogic.core.theory.codec.TablatureMeasureHint
import com.hujiayucc.fretlogic.core.theory.codec.TablatureOcrToken
import com.hujiayucc.fretlogic.core.theory.codec.TablatureStaffSystem
import com.hujiayucc.fretlogic.core.theory.codec.TablatureStemHint
import com.hujiayucc.fretlogic.core.theory.codec.TablatureTechniqueHint
import kotlin.math.abs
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
    fun detectSystems(luma: IntArray, width: Int, height: Int): DetectedStaffLayout =
        detectStaffSystems(luma, width, height)

    fun detectVibratoMarkers(
        luma: IntArray,
        width: Int,
        height: Int,
        systems: List<TablatureStaffSystem>,
        chordDiagrams: List<AnalyzedChordDiagram> = emptyList()
    ): List<TablatureOcrToken> =
        detectVibratoWaveMarkers(luma, width, height, systems, chordDiagrams)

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

        val circles = detectAndStripCircles(grid, bw, mh, spacing, effectiveX0)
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
}
