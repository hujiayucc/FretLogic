package com.hujiayucc.fretlogic.ui.score

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import androidx.core.graphics.createBitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognizer
import com.hujiayucc.fretlogic.core.theory.codec.ScorePageLineToken
import com.hujiayucc.fretlogic.core.theory.codec.TablatureOcrToken
import com.hujiayucc.fretlogic.core.theory.codec.TablatureStaffSystem
import com.hujiayucc.fretlogic.ui.score.recognition.AnalyzedMeasureResult
import com.hujiayucc.fretlogic.ui.score.recognition.AnalyzedNoteSlot
import com.hujiayucc.fretlogic.ui.score.recognition.SegmentedDigitsSheet
import com.hujiayucc.fretlogic.ui.score.recognition.TablatureMeasureImage
import com.hujiayucc.fretlogic.ui.score.recognition.vibratoDigitImage
import java.text.Normalizer

internal suspend fun recognizeSegmentedNoteTokens(
    bitmap: Bitmap,
    recognizer: TextRecognizer,
    measureResults: List<AnalyzedMeasureResult>,
    measureBoundsByNumber: Map<Int, Triple<TablatureStaffSystem, Float, Float>>,
    wholePageTokens: List<TablatureOcrToken>,
    vibrato: List<TablatureOcrToken>
): List<TablatureOcrToken> {
    val allSlots = measureResults.flatMap { it.noteSlots }
    val (preclassifiedSlots, ocrSlots) = allSlots.partition { it.preclassifiedText != null }
    val mappedFretTokens = mutableListOf<TablatureOcrToken>()
    preclassifiedSlots.forEach { slot ->
        mappedFretTokens += TablatureOcrToken(
            text = slot.preclassifiedText!!,
            left = slot.origLeft,
            top = slot.origTop,
            right = slot.origRight,
            bottom = slot.origBottom
        )
    }
    val missedSlots = mutableListOf<AnalyzedNoteSlot>()

    for (batch in ocrSlots.chunked(48)) {
        val sheet = SegmentedDigitsSheet(batch)
        try {
            val result = recognizer.process(InputImage.fromBitmap(sheet.bitmap, 0)).awaitResult()
            val (mapped, missed) = sheet.mapRecognizedElements(ocrSymbolsForSheet(result))
            mappedFretTokens += mapped
            missedSlots += missed
        } finally {
            sheet.bitmap.recycle()
        }
    }

    val wholePageDigits = wholePageTokens.filter { it.text.toIntOrNull() in 0..24 }
    for (slot in missedSlots) {
        recoverMissedSlotToken(slot, recognizer, wholePageDigits)?.let { mappedFretTokens += it }
    }

    val tokensByMeasure = HashMap<Int, MutableList<TablatureOcrToken>>()
    mappedFretTokens.forEach { tok ->
        val cx = (tok.left + tok.right) / 2f
        val cy = (tok.top + tok.bottom) / 2f
        val ownerMeasure = measureBoundsByNumber.entries.firstOrNull { (_, entry) ->
            val (sys, left, right) = entry
            val spacing = (sys.stringLineY.last() - sys.stringLineY.first()) / 5f
            cx >= left && cx <= right &&
                cy >= sys.stringLineY.first() - spacing && cy <= sys.stringLineY.last() + spacing
        }?.key
        if (ownerMeasure != null) {
            tokensByMeasure.getOrPut(ownerMeasure) { mutableListOf() }.add(tok)
        }
    }

    val fallbackTokens = mutableListOf<TablatureOcrToken>()
    for (res in measureResults) {
        if (tokensByMeasure[res.measure].orEmpty().isNotEmpty() || res.measureHint.isConfirmedRest) continue
        val (system, left, right) = measureBoundsByNumber[res.measure] ?: continue
        fallbackTokens += recoverEmptyMeasureTokens(bitmap, recognizer, system, left, right, vibrato)
    }
    return mappedFretTokens + fallbackTokens
}

internal suspend fun recoverMissedSlotToken(
    slot: AnalyzedNoteSlot,
    recognizer: TextRecognizer,
    wholePageDigits: List<TablatureOcrToken>
): TablatureOcrToken? {
    suspend fun recognizeIsolated(smooth: Boolean): String? {
        val isolated = SegmentedDigitsSheet.buildIsolatedSlotBitmap(slot, smooth = smooth)
        return try {
            val result = recognizer.process(InputImage.fromBitmap(isolated, 0)).awaitResult()
            SegmentedDigitsSheet.normalizeDigitText(result.text).toIntOrNull()?.takeIf { it in 0..24 }?.toString()
        } finally {
            isolated.recycle()
        }
    }
    suspend fun recognizeAnchored(): String? {
        val (anchored, slotLeft, slotRight) = SegmentedDigitsSheet.buildAnchoredSlotBitmap(slot)
        return try {
            val result = recognizer.process(InputImage.fromBitmap(anchored, 0)).awaitResult()
            val inside = ocrSymbolsForSheet(result).filter { tok ->
                val cx = (tok.left + tok.right) / 2f
                cx in (slotLeft - 6f)..(slotRight + 6f)
            }.joinToString("") { it.text }
            SegmentedDigitsSheet.normalizeDigitText(inside).toIntOrNull()?.takeIf { it in 0..24 }?.toString()
        } finally {
            anchored.recycle()
        }
    }
    val fret = recognizeIsolated(smooth = false)
        ?: recognizeAnchored()
        ?: recognizeIsolated(smooth = true)
        ?: wholePageDigits.firstOrNull { digit ->
            val dCx = (digit.left + digit.right) / 2f
            val dCy = (digit.top + digit.bottom) / 2f
            val sCx = (slot.origLeft + slot.origRight) / 2f
            val sCy = (slot.origTop + slot.origBottom) / 2f
            val spanW = maxOf(10f, (slot.origRight - slot.origLeft) * 0.85f)
            val spanH = maxOf(10f, (slot.origBottom - slot.origTop) * 0.85f)
            kotlin.math.abs(dCx - sCx) <= spanW && kotlin.math.abs(dCy - sCy) <= spanH
        }?.text
    return fret?.let {
        TablatureOcrToken(it, slot.origLeft, slot.origTop, slot.origRight, slot.origBottom)
    }
}

internal suspend fun recoverEmptyMeasureTokens(
    bitmap: Bitmap,
    recognizer: TextRecognizer,
    system: TablatureStaffSystem,
    left: Float,
    right: Float,
    vibrato: List<TablatureOcrToken>
): List<TablatureOcrToken> {
    val crop = TablatureMeasureImage(bitmap, system, left, right)
    try {
        val retry = recognizer.process(InputImage.fromBitmap(crop.bitmap, 0)).awaitResult()
        val recovered = ocrElements(retry).mapNotNull(crop::locate).mapNotNull(::normalizeRecoveredFret)
            .toMutableList()
        if (recovered.size > 1) {
            for (string in system.stringLineY.indices) {
                val row = crop.isolateString(string)
                try {
                    val result = recognizer.process(InputImage.fromBitmap(row, 0)).awaitResult()
                    val extra = ocrElements(result).mapNotNull { crop.locateString(it, string) }
                        .mapNotNull(::normalizeRecoveredFret)
                    recovered += extra.filter { candidate ->
                        recovered.none { it.top == candidate.top &&
                            it.left < candidate.right && it.right > candidate.left }
                    }
                } finally {
                    row.recycle()
                }
            }
        }
        return if (recovered.isNotEmpty()) recovered else recoverVibratoNote(recognizer, bitmap, system, left, right, vibrato)
    } finally {
        crop.bitmap.recycle()
    }
}

internal suspend fun recoverVibratoNote(
    recognizer: TextRecognizer,
    bitmap: Bitmap,
    system: TablatureStaffSystem,
    left: Float,
    right: Float,
    vibrato: List<TablatureOcrToken>
): List<TablatureOcrToken> = buildList {
    val spacing = (system.stringLineY.last() - system.stringLineY.first()) / 5f
    val top = system.stringLineY.first()
    val marker = vibrato.firstOrNull { it.left in left..right && it.top in (top - 5f * spacing)..top }
        ?: return@buildList
    for (y in system.stringLineY) {
        val digit = vibratoDigitImage(bitmap, marker.left, y, spacing)
        try {
            val result = recognizer.process(InputImage.fromBitmap(digit, 0)).awaitResult()
            val text = Normalizer.normalize(result.text.trim(), Normalizer.Form.NFKC)
                .trim('(', ')', ' ', '[', ']')
            if (text.toIntOrNull() in 0..24) {
                add(TablatureOcrToken(text, marker.left - 1, y - 1, marker.left + 1, y + 1))
            }
        } finally {
            digit.recycle()
        }
    }
}

internal fun normalizeRecoveredFret(token: TablatureOcrToken): TablatureOcrToken? {
    val text = Normalizer.normalize(token.text, Normalizer.Form.NFKC)
    return token.copy(text = text).takeIf { text.any(Char::isDigit) }
}

internal suspend fun recognizeMarginLineTokens(
    bitmap: Bitmap,
    systems: List<TablatureStaffSystem>,
    recognizer: TextRecognizer
): List<ScorePageLineToken> {
    if (bitmap.width < 120 || bitmap.height < 120) return emptyList()
    val bands = buildList {
        val topH = (bitmap.height * 0.13f).toInt().coerceIn(32, bitmap.height)
        add(0 to topH)
        val staffBot = systems.lastOrNull()?.let { sys ->
            val sp = ((sys.stringLineY.last() - sys.stringLineY.first()) / 5f).coerceAtLeast(8f)
            (sys.stringLineY.last() + sp * 1.4f).toInt()
        }
        val botStart = maxOf((bitmap.height * 0.80f).toInt(), staffBot ?: (bitmap.height * 0.84f).toInt())
            .coerceIn(0, bitmap.height - 24)
        add(botStart to bitmap.height)
    }
    val out = mutableListOf<ScorePageLineToken>()
    val scale = 2
    for ((y0, y1) in bands) {
        val bandH = y1 - y0
        if (bandH <= 8) continue
        val strip = createBitmap(bitmap.width * scale, bandH * scale)
        try {
            Canvas(strip).apply {
                drawColor(Color.WHITE)
                drawBitmap(
                    bitmap,
                    Rect(0, y0, bitmap.width, y1),
                    Rect(0, 0, strip.width, strip.height),
                    null
                )
            }
            val result = recognizer.process(InputImage.fromBitmap(strip, 0)).awaitResult()
            out += ocrLines(result).map { line ->
                line.copy(
                    left = line.left / scale,
                    top = y0 + line.top / scale,
                    right = line.right / scale,
                    bottom = y0 + line.bottom / scale
                )
            }
        } finally {
            strip.recycle()
        }
    }
    return out
}
