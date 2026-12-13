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

/** Preserve the printed page and its orientation without sending file names or EXIF metadata. */
fun scorePageJpeg(context: Context, uri: Uri): ByteArray {
    val resolver = context.contentResolver
    val maxEdge = 3200
    val bitmap = if (Build.VERSION.SDK_INT >= 28) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val size = info.size
            val edge = maxOf(size.width, size.height)
            if (edge > maxEdge) decoder.setTargetSize(
                (size.width.toLong() * maxEdge / edge).toInt().coerceAtLeast(1),
                (size.height.toLong() * maxEdge / edge).toInt().coerceAtLeast(1)
            )
        }
    } else {
        fun open() = resolver.openInputStream(uri) ?: throw IOException("Could not open score image")
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, options) }
        require(options.outWidth > 0 && options.outHeight > 0)
        options.inJustDecodeBounds = false
        while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize.coerceAtLeast(1) > maxEdge) {
            options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
        }
        val rotation = open().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }
        val matrix = Matrix().apply {
            when (rotation) {
                2 -> setScale(-1f, 1f)
                3 -> setRotate(180f)
                4 -> setScale(1f, -1f)
                5 -> { setRotate(90f); postScale(-1f, 1f) }
                6 -> setRotate(90f)
                7 -> { setRotate(270f); postScale(-1f, 1f) }
                8 -> setRotate(270f)
            }
        }
        val original = open().use { BitmapFactory.decodeStream(it, null, options) } ?: throw IOException("Invalid score image")
        Bitmap.createBitmap(original, 0, 0, original.width, original.height, matrix, true).also {
            if (it !== original) original.recycle()
        }
    }
    try {
        val page = if (bitmap.hasAlpha()) {
            Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888).also {
                Canvas(it).apply { drawColor(Color.WHITE); drawBitmap(bitmap, 0f, 0f, null) }
            }
        } else bitmap
        try {
            return ByteArrayOutputStream().use { bytes ->
                check(page.compress(Bitmap.CompressFormat.JPEG, 92, bytes))
                bytes.toByteArray()
            }
        } finally {
            if (page !== bitmap) page.recycle()
        }
    } finally {
        bitmap.recycle()
    }
}
