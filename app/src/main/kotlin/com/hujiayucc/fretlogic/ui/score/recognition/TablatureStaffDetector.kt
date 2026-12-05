package com.hujiayucc.fretlogic.ui.score.recognition

import android.graphics.Bitmap
import com.hujiayucc.fretlogic.core.theory.codec.TablatureStaffSystem

internal object TablatureStaffDetector {
    fun detect(bitmap: Bitmap): List<TablatureStaffSystem> =
        detectWithLayout(bitmap).systems

    fun detectWithLayout(bitmap: Bitmap): DetectedStaffLayout {
        if (bitmap.width < 240 || bitmap.height < 240) {
            return DetectedStaffLayout(emptyList(), emptyList())
        }
        return TablaturePixelAnalyzer.detectSystems(bitmapToLuma(bitmap), bitmap.width, bitmap.height)
    }

    internal fun bitmapToLuma(bitmap: Bitmap): IntArray {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val luma = IntArray(w * h)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            luma[i] = (299 * r + 587 * g + 114 * b) / 1000
        }
        return luma
    }
}
