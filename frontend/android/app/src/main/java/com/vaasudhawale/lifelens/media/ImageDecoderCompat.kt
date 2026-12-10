package com.vaasudhawale.lifelens.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri

data class ImageBounds(
    val width: Int,
    val height: Int,
    val mimeType: String?,
)

object ImageDecoderCompat {
    const val MAX_IMAGE_PIXELS = 32_000_000L
    const val MAX_IMAGE_DIMENSION = 8_192

    fun isSafeDimensions(width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        if (width > MAX_IMAGE_DIMENSION || height > MAX_IMAGE_DIMENSION) return false
        return width.toLong() * height.toLong() <= MAX_IMAGE_PIXELS
    }

    fun calculateInSampleSize(width: Int, height: Int, reqWidth: Int, reqHeight: Int): Int {
        var inSampleSize = 1
        if (height > reqHeight || width > reqWidth) {
            val halfHeight = height / 2
            val halfWidth = width / 2
            while ((halfHeight / inSampleSize) >= reqHeight && (halfWidth / inSampleSize) >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize.coerceAtLeast(1)
    }

    fun readImageBounds(context: Context, uri: Uri): ImageBounds? {
        return try {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, options)
            }
            if (options.outWidth > 0 && options.outHeight > 0) {
                ImageBounds(options.outWidth, options.outHeight, options.outMimeType)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun decodeSubsampledBitmap(
        context: Context,
        uri: Uri,
        maxWidth: Int,
        maxHeight: Int,
    ): Bitmap? {
        val bounds = readImageBounds(context, uri) ?: return null
        if (!isSafeDimensions(bounds.width, bounds.height)) {
            return null
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds.width, bounds.height, maxWidth, maxHeight)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, options)
            }
        } catch (_: Exception) {
            null
        }
    }
}
