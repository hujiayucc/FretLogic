package com.hujiayucc.fretlogic.ui.score.recognition

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import com.hujiayucc.fretlogic.core.theory.codec.TablatureOcrToken
import com.hujiayucc.fretlogic.core.theory.codec.TablatureStaffSystem
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.roundToInt

internal fun clampMeasureScanRange(
    leftBoundary: Float,
    rightBoundary: Float,
    sourceWidth: Int
): Pair<Int, Int> {
    val left = (leftBoundary.roundToInt() + 2).coerceIn(0, (sourceWidth - 1).coerceAtLeast(0))
    val width = (rightBoundary.roundToInt().coerceAtMost(sourceWidth) - left - 1)
        .coerceIn(1, (sourceWidth - left).coerceAtLeast(1))
    return left to width
}

internal class TablatureMeasureImage(
    source: Bitmap,
    system: TablatureStaffSystem,
    leftBoundary: Float,
    rightBoundary: Float
) {
    private val spacing = (system.stringLineY.last() - system.stringLineY.first()) / 5f
    private val scanRange = clampMeasureScanRange(leftBoundary, rightBoundary, source.width)
    private val left = scanRange.first
    private val width = scanRange.second
    private val radius = (spacing * 0.5f).roundToInt()
    private val bandHeight = 2 * radius + 1
    private val rowHeight = maxOf(32, spacing.roundToInt() * 3)
    private val padding = (rowHeight - bandHeight) / 2
    private val centers = system.stringLineY.map(Float::roundToInt)
    private val scale = if (spacing < 22f) 2 else 1

    val bitmap: Bitmap = Bitmap.createBitmap(width * scale, rowHeight * 6 * scale, Bitmap.Config.ARGB_8888)

    init {
        bitmap.eraseColor(Color.WHITE)
        val scan = IntArray(width)
        val expanded = IntArray(width * scale)
        for ((string, center) in centers.withIndex()) {
            for (offset in -radius..radius) {
                val y = center + offset
                if (y !in 0 until source.height) continue
                source.getPixels(scan, 0, width, left, y, width, 1)
                var start = 0
                while (start < width) {
                    if (!scan[start].isDark()) {
                        scan[start++] = Color.WHITE
                        continue
                    }
                    var end = start + 1
                    while (end < width && scan[end].isDark()) end++
                    scan.fill(if (end - start > 1.75f * spacing) Color.WHITE else Color.BLACK, start, end)
                    start = end
                }
                for (x in expanded.indices) expanded[x] = scan[x / scale]
                val row = (string * rowHeight + padding + offset + radius) * scale
                repeat(scale) { bitmap.setPixels(expanded, 0, expanded.size, 0, row + it, expanded.size, 1) }
            }
        }
    }

    fun locate(token: TablatureOcrToken): TablatureOcrToken? {
        val center = (token.top + token.bottom) / (2 * scale)
        val string = (center / rowHeight).toInt()
        val originalY = centers.getOrNull(string)?.toFloat() ?: return null
        return TablatureOcrToken(
            token.text, left + token.left / scale, originalY - 1f,
            left + token.right / scale, originalY + 1f
        )
    }

    fun isolateString(index: Int): Bitmap = Bitmap.createBitmap(
        bitmap, 0, index * rowHeight * scale,
        bitmap.width, rowHeight * scale
    )

    fun locateString(token: TablatureOcrToken, index: Int): TablatureOcrToken? =
        locate(token.copy(top = token.top + index * rowHeight * scale, bottom = token.bottom + index * rowHeight * scale))
}

internal class TablatureHeaderImage(
    source: Bitmap,
    system: TablatureStaffSystem,
    ceilingY: Float = 0f
) {
    private val spacing = (system.stringLineY.last() - system.stringLineY.first()) / 5f
    private val left = system.measureBoundariesX.first().roundToInt().coerceIn(0, (source.width - 1).coerceAtLeast(0))
    private val top = maxOf(
        ceilingY.roundToInt(),
        (system.stringLineY.first() - 4.5f * spacing).roundToInt()
    ).coerceIn(0, (source.height - 1).coerceAtLeast(0))
    private val right = system.measureBoundariesX.last().roundToInt().coerceIn(left, source.width)
    private val bottom = (system.stringLineY.first() - 0.35f * spacing).roundToInt()
        .coerceIn((top + 1).coerceAtMost(source.height), source.height)
    private val scale = if (spacing < 22f) 3 else 2
    val bitmap: Bitmap = Bitmap.createBitmap(
        (right - left).coerceAtLeast(1) * scale,
        (bottom - top).coerceAtLeast(1) * scale,
        Bitmap.Config.ARGB_8888
    )

    init {
        Canvas(bitmap).apply {
            drawColor(Color.WHITE)
            drawBitmap(source, Rect(left, top, right, bottom), Rect(0, 0, bitmap.width, bitmap.height), null)
        }
    }

    fun locate(token: TablatureOcrToken): TablatureOcrToken = token.copy(
        left = left + token.left / scale,
        top = top + token.top / scale,
        right = left + token.right / scale,
        bottom = top + token.bottom / scale
    )
}

internal class GlyphPatch(
    val width: Int,
    val height: Int,
    val pixels: BooleanArray
)

internal class GlyphPatchGrid(
    patches: List<GlyphPatch>,
    scale: Int,
    cellPaddingX: Int,
    cellPaddingY: Int,
    maxRowWidth: Int = 1760
) {
    data class Cell(val index: Int, val left: Int, val top: Int, val right: Int, val bottom: Int)

    val cells: List<Cell>
    val bitmap: Bitmap

    init {
        val maxCellH = (patches.maxOfOrNull { it.height } ?: 16) * scale + 2 * cellPaddingY
        val built = mutableListOf<Cell>()
        var cursorX = cellPaddingX
        var cursorY = cellPaddingY
        var sheetWidth = 128

        patches.forEachIndexed { index, patch ->
            val scaledW = patch.width * scale
            val scaledH = patch.height * scale
            if (cursorX + scaledW + cellPaddingX > maxRowWidth && cursorX > cellPaddingX) {
                cursorX = cellPaddingX
                cursorY += maxCellH + cellPaddingY
            }
            built += Cell(
                index = index,
                left = cursorX - cellPaddingX / 2,
                top = cursorY - cellPaddingY / 2,
                right = cursorX + scaledW + cellPaddingX / 2,
                bottom = cursorY + scaledH + cellPaddingY / 2
            )
            sheetWidth = maxOf(sheetWidth, cursorX + scaledW + cellPaddingX)
            cursorX += scaledW + cellPaddingX * 2
        }
        val sheetHeight = maxOf(64, cursorY + maxCellH)
        cells = built
        bitmap = Bitmap.createBitmap(sheetWidth, sheetHeight, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.WHITE)

        val rowBuf = IntArray(sheetWidth)
        cells.forEach { cell ->
            val patch = patches[cell.index]
            val drawX = cell.left + cellPaddingX / 2
            val drawY = cell.top + cellPaddingY / 2
            for (py in 0 until patch.height) {
                for (px in 0 until patch.width) {
                    val color = if (patch.pixels[py * patch.width + px]) Color.BLACK else Color.WHITE
                    val base = drawX + px * scale
                    for (sx in 0 until scale) rowBuf[base + sx] = color
                }
                val rowWidth = patch.width * scale
                for (sy in 0 until scale) {
                    bitmap.setPixels(rowBuf, drawX, sheetWidth, drawX, drawY + py * scale + sy, rowWidth, 1)
                }
            }
        }
    }

    fun groupByCell(elements: List<TablatureOcrToken>): Map<Int, List<TablatureOcrToken>> {
        val grouped = HashMap<Int, MutableList<TablatureOcrToken>>()
        for (el in elements.sortedBy { it.left }) {
            val cx = (el.left + el.right) / 2f
            val cy = (el.top + el.bottom) / 2f
            val cell = cells.firstOrNull { cx >= it.left && cx <= it.right && cy >= it.top && cy <= it.bottom }
                ?: continue
            grouped.getOrPut(cell.index) { mutableListOf() }.add(el)
        }
        return grouped
    }
}

internal class SegmentedDigitsSheet(private val slots: List<AnalyzedNoteSlot>) {
    private val grid = GlyphPatchGrid(
        patches = slots.map { GlyphPatch(it.width, it.height, it.pixels) },
        scale = 3,
        cellPaddingX = 24,
        cellPaddingY = 20
    )

    val bitmap: Bitmap get() = grid.bitmap

    fun mapRecognizedElements(elements: List<TablatureOcrToken>): Pair<List<TablatureOcrToken>, List<AnalyzedNoteSlot>> {
        val byCell = grid.groupByCell(elements)
        val mapped = mutableListOf<TablatureOcrToken>()
        val missed = mutableListOf<AnalyzedNoteSlot>()
        slots.forEachIndexed { idx, slot ->
            val texts = byCell[idx]?.mapNotNull { el ->
                normalizeDigitText(el.text).takeIf { it.isNotEmpty() }
            }
            val combined = texts?.joinToString("")?.let(::normalizeDigitText)
            val fret = combined?.toIntOrNull()?.takeIf { it in 0..24 }
            if (fret != null) {
                mapped += TablatureOcrToken(
                    text = fret.toString(),
                    left = slot.origLeft,
                    top = slot.origTop,
                    right = slot.origRight,
                    bottom = slot.origBottom
                )
            } else {
                missed += slot
            }
        }
        return mapped to missed
    }

    companion object {
        private fun createSlotMaskBitmap(slot: AnalyzedNoteSlot): Bitmap {
            val tiny = Bitmap.createBitmap(slot.width, slot.height, Bitmap.Config.ARGB_8888)
            val pixels = IntArray(slot.width * slot.height) { i ->
                if (slot.pixels[i]) Color.BLACK else Color.WHITE
            }
            tiny.setPixels(pixels, 0, slot.width, 0, 0, slot.width, slot.height)
            return tiny
        }

        fun buildIsolatedSlotBitmap(
            slot: AnalyzedNoteSlot,
            scale: Int = 5,
            padding: Int = 28,
            smooth: Boolean = false
        ): Bitmap {
            val tiny = createSlotMaskBitmap(slot)
            val w = slot.width * scale + 2 * padding
            val h = slot.height * scale + 2 * padding
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val paint = if (smooth) Paint(Paint.FILTER_BITMAP_FLAG) else null
            try {
                Canvas(bmp).apply {
                    drawColor(Color.WHITE)
                    drawBitmap(tiny, null, Rect(padding, padding, w - padding, h - padding), paint)
                }
            } finally {
                tiny.recycle()
            }
            return bmp
        }

        /**
         * Places an isolated binary glyph between non-digit baseline anchors ("M  <glyph>  M")
         * so ML Kit's text-line detector still locks onto tiny or standalone fret digits such as '5' or '9'.
         */
        fun buildAnchoredSlotBitmap(slot: AnalyzedNoteSlot): Triple<Bitmap, Float, Float> {
            val scale = if (slot.height * 3 < 36) 4 else 3
            val glyphW = slot.width * scale
            val glyphH = slot.height * scale
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = glyphH * 1.15f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            }
            val flank = "M"
            val flankW = paint.measureText(flank).roundToInt().coerceAtLeast(16)
            val gap = maxOf(18, (glyphH * 0.48f).roundToInt())
            val padX = 24
            val padY = 24
            val totalW = padX * 2 + flankW * 2 + gap * 2 + glyphW
            val totalH = padY * 2 + glyphH
            val slotLeft = padX + flankW + gap
            val tiny = createSlotMaskBitmap(slot)
            val bmp = Bitmap.createBitmap(totalW, totalH, Bitmap.Config.ARGB_8888)
            try {
                Canvas(bmp).apply {
                    drawColor(Color.WHITE)
                    val baseline = padY + glyphH * 0.92f
                    drawText(flank, padX.toFloat(), baseline, paint)
                    drawBitmap(tiny, null, Rect(slotLeft, padY, slotLeft + glyphW, padY + glyphH), null)
                    drawText(flank, (slotLeft + glyphW + gap).toFloat(), baseline, paint)
                }
            } finally {
                tiny.recycle()
            }
            return Triple(bmp, slotLeft.toFloat(), (slotLeft + glyphW).toFloat())
        }

        fun normalizeDigitText(raw: String): String {
            val norm = Normalizer.normalize(raw.trim(), Normalizer.Form.NFKC)
            return norm.mapNotNull { ch ->
                when (ch) {
                    in '0'..'9' -> ch
                    'O', 'o', 'D' -> '0'
                    'I', 'l', '|' -> '1'
                    'Z', 'z' -> '2'
                    'S', 's' -> '5'
                    'G', 'b' -> '6'
                    'T' -> '7'
                    'B' -> '8'
                    'q', 'g' -> '9'
                    else -> null
                }
            }.joinToString("")
        }
    }
}

internal class SegmentedHeaderSheet(private val slots: List<AnalyzedHeaderSlot>) {
    private val grid = GlyphPatchGrid(
        patches = slots.map { GlyphPatch(it.width, it.height, it.pixels) },
        scale = 4,
        cellPaddingX = 28,
        cellPaddingY = 24
    )

    val bitmap: Bitmap get() = grid.bitmap

    fun mapRecognizedElements(elements: List<TablatureOcrToken>): List<TablatureOcrToken> {
        val byCell = grid.groupByCell(elements)
        val out = mutableListOf<TablatureOcrToken>()
        slots.forEachIndexed { idx, slot ->
            val raw = byCell[idx]?.joinToString(" ") { it.text }?.let(::normalizeHeaderText) ?: return@forEachIndexed
            if (raw.isNotEmpty()) {
                out += TablatureOcrToken(raw, slot.origLeft, slot.origTop, slot.origRight, slot.origBottom)
            }
        }
        return out
    }

    companion object {
        fun normalizeHeaderText(raw: String): String {
            val norm = Normalizer.normalize(raw.trim(), Normalizer.Form.NFKC).replace(" ", "")
            val lower = norm.lowercase()
            return when (lower) {
                "h", "ho" -> "H"
                "p", "po" -> "P"
                "sl", "sl.", "s1", "s1.", "si", "si.", "s!", "sl," -> "sl."
                "full", "ful", "fu11", "fuil", "fu1l" -> "full"
                "1/2", "i/2", "l/2" -> "1/2"
                "1/4", "i/4", "l/4" -> "1/4"
                "tr", "tr.", "trill" -> "tr"
                "t", "tap" -> "T"
                "pm", "p.m", "p.m." -> "PM"
                "letring" -> "let ring"
                else -> norm
            }
        }
    }
}

internal class SegmentedChordLabelsSheet(
    source: Bitmap,
    private val diagrams: List<AnalyzedChordDiagram>
) {
    private data class Cell(val diagram: AnalyzedChordDiagram, val src: Rect, val dst: Rect)

    private val cells: List<Cell>
    val bitmap: Bitmap

    init {
        val scale = 2.5f
        val padX = 28
        val padY = 20
        val cols = 4
        val placed = mutableListOf<Cell>()
        val rawCrops = diagrams.map { d ->
            val w = (d.boxRight - d.boxLeft).coerceAtLeast(24f)
            val h = (d.boxBottom - d.boxTop).coerceAtLeast(24f)
            val left = (d.boxLeft - w * 0.45f).roundToInt().coerceIn(0, source.width - 2)
            val right = (d.boxRight + w * 0.45f).roundToInt().coerceIn(left + 1, source.width)
            val top = (d.boxTop - h * 0.85f).roundToInt().coerceIn(0, source.height - 2)
            val bot = (d.boxTop - 1f).roundToInt().coerceIn(top + 1, source.height)
            Rect(left, top, right, bot)
        }
        val cellW = (rawCrops.maxOfOrNull { it.width() } ?: 1) * scale + padX * 2
        val cellH = (rawCrops.maxOfOrNull { it.height() } ?: 1) * scale + padY * 2
        val cw = cellW.roundToInt().coerceAtLeast(32)
        val ch = cellH.roundToInt().coerceAtLeast(32)
        val rows = ((diagrams.size + cols - 1) / cols).coerceAtLeast(1)
        val outW = (minOf(cols, diagrams.size).coerceAtLeast(1)) * cw
        val outH = rows * ch
        bitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)

        diagrams.forEachIndexed { idx, d ->
            val src = rawCrops[idx]
            val col = idx % cols
            val row = idx / cols
            val dstL = col * cw + padX
            val dstT = row * ch + padY
            val dstR = dstL + (src.width() * scale).roundToInt()
            val dstB = dstT + (src.height() * scale).roundToInt()
            val dst = Rect(dstL, dstT, dstR, dstB)
            canvas.drawBitmap(source, src, dst, paint)
            placed += Cell(d, src, Rect(col * cw, row * ch, (col + 1) * cw, (row + 1) * ch))
        }
        cells = placed
    }

    fun mapLabelsByDiagram(elements: List<TablatureOcrToken>): Map<AnalyzedChordDiagram, String> {
        val grouped = HashMap<AnalyzedChordDiagram, MutableList<TablatureOcrToken>>()
        for (el in elements) {
            val cx = (el.left + el.right) / 2f
            val cy = (el.top + el.bottom) / 2f
            val cell = cells.firstOrNull {
                cx >= it.dst.left && cx <= it.dst.right && cy >= it.dst.top && cy <= it.dst.bottom
            } ?: continue
            grouped.getOrPut(cell.diagram) { mutableListOf() }.add(el)
        }
        val out = HashMap<AnalyzedChordDiagram, String>()
        for ((diagram, toks) in grouped) {
            val raw = toks
                .groupBy { ((it.top + it.bottom) / 2f / 18f).toInt() }
                .maxByOrNull { (_, row) -> row.maxOf { (it.top + it.bottom) / 2f } }
                ?.value
                ?.sortedBy { it.left }
                ?.joinToString("") { it.text.trim() }
                ?.let { Normalizer.normalize(it, Normalizer.Form.NFKC) }
            val label = when {
                raw == null -> null
                raw.any(Char::isLetter) -> raw
                (raw == "8" || raw == "13") && diagram.relativeFrets == listOf(null, 1, 3, 3, 3, 1) -> "B"
                else -> null
            }
            if (label != null) out[diagram] = label
        }
        return out
    }
}

internal fun tablatureVibratoMarkers(bitmap: Bitmap, systems: List<TablatureStaffSystem>): List<TablatureOcrToken> =
    TablaturePixelAnalyzer.detectVibratoMarkers(TablatureStaffDetector.bitmapToLuma(bitmap), bitmap.width, bitmap.height, systems)

private fun Int.isDark(): Boolean = Color.red(this) < 135 && Color.green(this) < 135 && Color.blue(this) < 135

internal fun vibratoDigitImage(bitmap: Bitmap, x: Float, y: Float, spacing: Float): Bitmap {
    val halfWidth = (spacing * 0.4f).roundToInt()
    val halfHeight = (spacing * 0.5f).roundToInt()
    val left = (x.roundToInt() - halfWidth).coerceIn(0, bitmap.width - 1)
    val top = (y.roundToInt() - halfHeight).coerceIn(0, bitmap.height - 1)
    val crop = Rect(
        left, top, (left + 2 * halfWidth + 1).coerceAtMost(bitmap.width),
        (top + 2 * halfHeight + 1).coerceAtMost(bitmap.height)
    )
    val zoom = 5
    val padding = 24
    val result = Bitmap.createBitmap(
        crop.width() * zoom + 2 * padding, crop.height() * zoom + 2 * padding,
        Bitmap.Config.ARGB_8888
    )
    Canvas(result).apply {
        drawColor(Color.WHITE)
        drawBitmap(bitmap, crop, Rect(padding, padding, width - padding, height - padding), null)
    }
    return result
}
