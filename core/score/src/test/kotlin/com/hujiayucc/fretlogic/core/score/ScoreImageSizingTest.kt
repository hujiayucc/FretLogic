package com.hujiayucc.fretlogic.core.score

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ScoreImageSizingTest {
    @Test
    fun ordinaryPagesUseFourThousandNinetySixPixelLongEdge() {
        assertEquals(ScoreImageSize(4096, 2048), scoreImageTargetSize(8192, 4096))
        assertEquals(ScoreImageSize(4096, 3072), scoreImageTargetSize(6000, 4500))
    }

    @Test
    fun narrowTallPagesKeepTheirOriginalResolutionBelowTheLongEdgeAndPixelBudgets() {
        assertEquals(ScoreImageSize(1080, 7200), scoreImageTargetSize(1080, 7200))
        assertEquals(ScoreImageSize(1654, 4000), scoreImageTargetSize(1654, 4000))
    }

    @Test
    fun veryLongPagesRemainWithinTheExtendedEdgeAndPixelBudgets() {
        val size = scoreImageTargetSize(1080, 12_000)
        assertEquals(8192, size.height)
        assertTrue(size.width.toLong() * size.height <= 18_000_000L)
    }

    @Test
    fun smallImagesAreNotUpscaledAndInvalidDimensionsAreRejected() {
        assertEquals(ScoreImageSize(600, 800), scoreImageTargetSize(600, 800))
        assertFailsWith<IllegalArgumentException> { scoreImageTargetSize(0, 800) }
    }

    @Test
    fun legacyBitmapSamplingPreservesTargetWhenBudgetAllowsAndNeverUpscalesAcrossLargeGaps() {
        val fiveThousandSquare = legacyScoreImageDecodePlan(5000, 5000, 4096, 4096)
        assertEquals(1, fiveThousandSquare.sampleSize)
        assertEquals(ScoreImageSize(4096, 4096), fiveThousandSquare.outputSize)

        val tenThousandSquare = legacyScoreImageDecodePlan(10_000, 10_000, 4096, 4096)
        assertEquals(2, tenThousandSquare.sampleSize)
        assertEquals(5000, tenThousandSquare.decodedWidth)
        assertEquals(ScoreImageSize(4096, 4096), tenThousandSquare.outputSize)

        val twelveThousandSquare = legacyScoreImageDecodePlan(12_000, 12_000, 4096, 4096)
        assertEquals(4, twelveThousandSquare.sampleSize)
        assertEquals(3000, twelveThousandSquare.outputSize.width)
        assertTrue(twelveThousandSquare.outputSize.width <= twelveThousandSquare.decodedWidth)
        assertTrue(twelveThousandSquare.outputSize.height <= twelveThousandSquare.decodedHeight)
    }
}
