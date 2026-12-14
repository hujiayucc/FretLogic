package com.hujiayucc.fretlogic.core.score

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.IOException

private const val jpegQuality = 95

/** Preserves printed page content and reports the exact dimensions encoded for transport. */
fun prepareScorePage(context: Context, uri: Uri): PreparedScoreImage {
    val resolver = context.contentResolver
    fun open() = resolver.openInputStream(uri) ?: throw IOException("Could not open score image")
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open().use { BitmapFactory.decodeStream(it, null, bounds) }
    require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Invalid score image dimensions" }
    val orientation = open().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
    val swapsDimensions = orientation in 5..8
    val orientedOriginalWidth = if (swapsDimensions) bounds.outHeight else bounds.outWidth
    val orientedOriginalHeight = if (swapsDimensions) bounds.outWidth else bounds.outHeight
    var target = scoreImageTargetSize(orientedOriginalWidth, orientedOriginalHeight)
    var rawTarget = if (swapsDimensions) ScoreImageSize(target.height, target.width) else target

    var bitmap = if (Build.VERSION.SDK_INT >= 28) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val source = info.size
            val decodeTarget = scoreImageTargetSize(source.width, source.height)
            decoder.setTargetSize(decodeTarget.width, decodeTarget.height)
        }
    } else {
        val decodePlan = legacyScoreImageDecodePlan(bounds.outWidth, bounds.outHeight, rawTarget.width, rawTarget.height)
        if (decodePlan.outputSize.width != rawTarget.width || decodePlan.outputSize.height != rawTarget.height) {
            rawTarget = decodePlan.outputSize
            target = if (swapsDimensions) ScoreImageSize(rawTarget.height, rawTarget.width) else rawTarget
        }
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = false }
        options.inSampleSize = decodePlan.sampleSize
        val decoded = open().use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw IOException("Invalid score image")
        val matrix = exifMatrix(orientation)
        val oriented = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (oriented !== decoded) decoded.recycle()
        oriented
    }

    try {
        // Decoder rounding can undershoot the planned target. Never upscale a lower-resolution decode.
        if (bitmap.width < target.width || bitmap.height < target.height) {
            target = ScoreImageSize(bitmap.width, bitmap.height)
        }
        // ImageDecoder applies EXIF orientation itself. Normalize its result and legacy decode
        // to the same target in case the codec rounds a requested target dimension.
        if (bitmap.width != target.width || bitmap.height != target.height) {
            val scaled = Bitmap.createScaledBitmap(bitmap, target.width, target.height, true)
            if (scaled !== bitmap) bitmap.recycle()
            bitmap = scaled
        }
        val page = if (bitmap.hasAlpha()) {
            Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888).also {
                Canvas(it).apply { drawColor(Color.WHITE); drawBitmap(bitmap, 0f, 0f, null) }
            }
        } else bitmap
        val jpeg = try {
            ByteArrayOutputStream().use { bytes ->
                check(page.compress(Bitmap.CompressFormat.JPEG, jpegQuality, bytes))
                bytes.toByteArray()
            }
        } finally {
            if (page !== bitmap) page.recycle()
        }
        return PreparedScoreImage(
            jpeg = jpeg,
            originalWidth = orientedOriginalWidth,
            originalHeight = orientedOriginalHeight,
            sentWidth = target.width,
            sentHeight = target.height
        )
    } finally {
        bitmap.recycle()
    }
}

/** Compatibility wrapper for existing callers that only need the encoded JPEG. */
fun scorePageJpeg(context: Context, uri: Uri): ByteArray = prepareScorePage(context, uri).jpeg

private fun exifMatrix(orientation: Int) = Matrix().apply {
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> { setRotate(90f); postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> { setRotate(270f); postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(270f)
    }
}
