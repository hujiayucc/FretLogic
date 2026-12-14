package com.hujiayucc.fretlogic.core.score

import kotlin.math.floor
import kotlin.math.sqrt

internal data class ScoreImageSize(val width: Int, val height: Int)

private const val standardScoreImageMaxEdge = 4096
private const val elongatedScoreImageMaxEdge = 8192
private const val elongatedScoreImageAspectRatio = 2.5
private const val scoreImageMaxPixels = 18_000_000.0
private const val legacyDecodeMaxPixels = 26_000_000.0

internal data class LegacyScoreImageDecodePlan(
    val sampleSize: Int,
    val decodedWidth: Int,
    val decodedHeight: Int,
    val outputSize: ScoreImageSize
)

/** Picks a bounded target size while preserving all page content and resolution on narrow long scans. */
internal fun scoreImageTargetSize(width: Int, height: Int): ScoreImageSize {
    require(width > 0 && height > 0)
    val longest = maxOf(width, height)
    val shortest = minOf(width, height)
    val maxEdge = if (longest.toDouble() / shortest >= elongatedScoreImageAspectRatio) {
        elongatedScoreImageMaxEdge
    } else {
        standardScoreImageMaxEdge
    }
    val scale = minOf(
        1.0,
        maxEdge.toDouble() / longest,
        sqrt(scoreImageMaxPixels / (width.toDouble() * height))
    )
    return ScoreImageSize(
        floor(width * scale).toInt().coerceAtLeast(1),
        floor(height * scale).toInt().coerceAtLeast(1)
    )
}

/** Chooses a BitmapFactory sample that preserves the requested target when memory allows. */
internal fun legacyScoreImageDecodePlan(
    sourceWidth: Int,
    sourceHeight: Int,
    targetWidth: Int,
    targetHeight: Int
): LegacyScoreImageDecodePlan {
    require(sourceWidth > 0 && sourceHeight > 0 && targetWidth > 0 && targetHeight > 0)
    var sample = 1
    var highestResolutionWithinBudget: LegacyScoreImageDecodePlan? = null
    var bestTargetMatch: LegacyScoreImageDecodePlan? = null
    while (sample > 0) {
        val decodedWidth = kotlin.math.ceil(sourceWidth.toDouble() / sample).toInt().coerceAtLeast(1)
        val decodedHeight = kotlin.math.ceil(sourceHeight.toDouble() / sample).toInt().coerceAtLeast(1)
        val pixelCount = decodedWidth.toDouble() * decodedHeight
        if (pixelCount <= legacyDecodeMaxPixels) {
            val meetsTarget = decodedWidth >= targetWidth && decodedHeight >= targetHeight
            val plan = LegacyScoreImageDecodePlan(
                sampleSize = sample,
                decodedWidth = decodedWidth,
                decodedHeight = decodedHeight,
                outputSize = if (meetsTarget) ScoreImageSize(targetWidth, targetHeight)
                    else ScoreImageSize(decodedWidth, decodedHeight)
            )
            if (highestResolutionWithinBudget == null) highestResolutionWithinBudget = plan
            if (meetsTarget) bestTargetMatch = plan else if (bestTargetMatch != null) break
        }
        if (sample >= (1 shl 29)) break
        sample *= 2
    }
    return bestTargetMatch ?: requireNotNull(highestResolutionWithinBudget) {
        "No score image decode size fits the memory budget"
    }
}
