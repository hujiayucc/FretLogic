package com.hujiayucc.fretlogic.ui.score

import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.text.Text
import com.hujiayucc.fretlogic.core.theory.codec.ScorePageLineToken
import com.hujiayucc.fretlogic.core.theory.codec.TablatureOcrToken
import com.hujiayucc.fretlogic.core.theory.codec.TablatureStaffSystem
import java.text.Normalizer
import kotlinx.coroutines.suspendCancellableCoroutine

internal fun ocrLines(recognized: Text): List<ScorePageLineToken> =
    recognized.textBlocks.flatMap { block ->
        block.lines.mapNotNull { line ->
            val box = line.boundingBox ?: return@mapNotNull null
            ScorePageLineToken(
                text = line.text,
                left = box.left.toFloat(),
                top = box.top.toFloat(),
                right = box.right.toFloat(),
                bottom = box.bottom.toFloat(),
                elementCount = line.elements.size.coerceAtLeast(1)
            )
        }
    }

internal fun isHeaderTechniqueToken(raw: String): Boolean {
    val norm = Normalizer.normalize(raw.trim(), Normalizer.Form.NFKC)
    if (norm.isEmpty()) return false
    if (norm == "1/2" || norm == "1/4") return true
    return norm.none(Char::isDigit)
}

internal fun ocrSymbolsForSheet(recognized: Text): List<TablatureOcrToken> =
    recognized.textBlocks.flatMap { block ->
        block.lines.flatMap { line ->
            line.elements.flatMap { element ->
                val syms = element.symbols
                if (syms.isEmpty()) {
                    listOfNotNull(element.boundingBox?.let { box ->
                        TablatureOcrToken(
                            element.text, box.left.toFloat(), box.top.toFloat(),
                            box.right.toFloat(), box.bottom.toFloat()
                        )
                    })
                } else {
                    syms.mapNotNull { sym ->
                        val box = sym.boundingBox ?: return@mapNotNull null
                        TablatureOcrToken(
                            sym.text, box.left.toFloat(), box.top.toFloat(),
                            box.right.toFloat(), box.bottom.toFloat()
                        )
                    }
                }
            }
        }
    }.sortedBy { it.left }

internal fun ocrElements(recognized: Text): List<TablatureOcrToken> =
    recognized.textBlocks.flatMap { block ->
        block.lines.flatMap { line ->
            line.elements.mapNotNull { element ->
                val box = element.boundingBox ?: return@mapNotNull null
                TablatureOcrToken(
                    element.text, box.left.toFloat(), box.top.toFloat(),
                    box.right.toFloat(), box.bottom.toFloat()
                )
            }
        }
    }

internal fun tablatureTokens(
    recognized: Text,
    systems: List<TablatureStaffSystem>
): List<TablatureOcrToken> {
    val elements = recognized.textBlocks.flatMap { it.lines }.flatMap { it.elements }
    val rawTokens = elements.flatMapIndexed { elementIndex, element ->
        element.symbols.mapIndexedNotNull { index, symbol ->
            val box = symbol.boundingBox ?: return@mapIndexedNotNull null
            val token = TablatureOcrToken(symbol.text, box.left.toFloat(), box.top.toFloat(),
                box.right.toFloat(), box.bottom.toFloat())
            LocatedSymbol(token, elementIndex, index)
        }
    }
    val numericSymbols = rawTokens.filter { it.token.text.matches(singleDigit) }
    val mergedNumbers = mutableListOf<TablatureOcrToken>()
    systems.forEach { system ->
        val spacing = system.stringLineY.zipWithNext { upper, lower -> lower - upper }
            .filter { it > 0f }
            .average()
            .toFloat()
        system.stringLineY.forEach { lineY ->
            val row = numericSymbols.filter { token ->
                kotlin.math.abs((token.token.top + token.token.bottom) / 2f - lineY) <= spacing * 0.48f
            }.sortedBy { it.token.left }
            var index = 0
            while (index < row.size) {
                val symbol = row[index++]
                val current = symbol.token
                val following = row.getOrNull(index)
                if (following != null) {
                    val next = following.token
                    val gap = next.left - current.right
                    val sameElement = following.elementIndex == symbol.elementIndex
                    val consecutive = sameElement && following.symbolIndex == symbol.symbolIndex + 1
                    val maximumGap = spacing * if (consecutive) 0.42f else 0.15f
                    val canJoin = !sameElement || consecutive
                    val combined = current.text + next.text
                    val sameHeight = kotlin.math.abs(next.top + next.bottom - current.top - current.bottom) <= spacing * 0.5f
                    if (canJoin && gap in -spacing * 0.2f..maximumGap && sameHeight && combined.toIntOrNull() in 10..24) {
                        mergedNumbers += current.copy(
                            text = combined,
                            right = next.right,
                            top = minOf(current.top, next.top),
                            bottom = maxOf(current.bottom, next.bottom)
                        )
                        index++
                        continue
                    }
                }
                mergedNumbers += current
            }
        }
    }
    val fallbackElements = elements.filter { it.symbols.isEmpty() }.mapNotNull { element ->
        val box = element.boundingBox ?: return@mapNotNull null
        TablatureOcrToken(element.text, box.left.toFloat(), box.top.toFloat(), box.right.toFloat(), box.bottom.toFloat())
    }
    val techniqueWords = ocrElements(recognized).filter { token -> !token.text.any(Char::isDigit) }
    val inlineMarks = rawTokens.map { it.token }.filter { it.text == "/" || it.text == "~" }
    return (fallbackElements + mergedNumbers + techniqueWords + inlineMarks).distinct()
}

internal val singleDigit = Regex("[0-9]")

internal data class LocatedSymbol(val token: TablatureOcrToken, val elementIndex: Int, val symbolIndex: Int)

internal fun detectedTempo(text: String): Int? =
    Regex("(?:=|♩)\\s*(\\d{2,3})").find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
        ?.takeIf { it in 40..240 }

internal fun detectedTimeSignatureOrNull(text: String): Pair<Int, Int>? {
    val match = Regex("(?<!\\d)([1-9]|1[0-6])\\s*/\\s*(2|4|8|16)(?!\\d)").find(text)
    return match?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { numerator ->
        match.groupValues.getOrNull(2)?.toIntOrNull()?.let { denominator -> numerator to denominator }
    }
}

internal suspend fun <T> Task<T>.awaitResult(): T =
    suspendCancellableCoroutine { continuation ->
        addOnSuccessListener { value ->
            if (continuation.isActive) continuation.resumeWith(Result.success(value))
        }
        addOnFailureListener { failure ->
            if (continuation.isActive) continuation.resumeWith(Result.failure(failure))
        }
        addOnCanceledListener {
            if (continuation.isActive) continuation.cancel()
        }
    }
