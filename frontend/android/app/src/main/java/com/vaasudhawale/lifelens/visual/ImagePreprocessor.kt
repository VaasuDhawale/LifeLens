package com.vaasudhawale.lifelens.visual

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.vaasudhawale.lifelens.media.ImageDecoderCompat
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

data class PreprocessConfig(
    val imageSize: Int = 224,
    val imageMean: FloatArray = floatArrayOf(0.48145466f, 0.4578275f, 0.40821073f),
    val imageStd: FloatArray = floatArrayOf(0.26862954f, 0.26130258f, 0.27577711f),
) {
    companion object {
        fun fromFile(file: File): PreprocessConfig {
            if (!file.exists()) return PreprocessConfig()
            val json = JSONObject(file.readText(Charsets.UTF_8))
            val size = json.optInt("imageSize", 224)
            val meanArr = json.optJSONArray("imageMean")
            val stdArr = json.optJSONArray("imageStd")
            val mean = if (meanArr != null && meanArr.length() == 3) {
                floatArrayOf(meanArr.getDouble(0).toFloat(), meanArr.getDouble(1).toFloat(), meanArr.getDouble(2).toFloat())
            } else {
                PreprocessConfig().imageMean
            }
            val std = if (stdArr != null && stdArr.length() == 3) {
                floatArrayOf(stdArr.getDouble(0).toFloat(), stdArr.getDouble(1).toFloat(), stdArr.getDouble(2).toFloat())
            } else {
                PreprocessConfig().imageStd
            }
            return PreprocessConfig(imageSize = size, imageMean = mean, imageStd = std)
        }
    }
}

sealed class PreprocessResult {
    data class Success(val nchwTensor: FloatArray, val width: Int, val height: Int) : PreprocessResult()
    data class UnsupportedFormat(val mimeType: String?) : PreprocessResult()
    data class Failure(val reason: String) : PreprocessResult()
}

object ImagePreprocessor {
    private val SUPPORTED_MIME_TYPES = setOf(
        "image/jpeg",
        "image/jpg",
        "image/png",
        "image/webp",
        "image/bmp",
        "image/x-ms-bmp",
        "image/heic",
        "image/heif",
        "image/gif",
    )

    fun preprocessUri(
        context: Context,
        uri: Uri,
        config: PreprocessConfig = PreprocessConfig(),
        cancellation: AtomicBoolean = AtomicBoolean(false),
    ): PreprocessResult {
        if (cancellation.get()) return PreprocessResult.Failure("Cancelled")

        val bounds = ImageDecoderCompat.readImageBounds(context, uri)
            ?: return PreprocessResult.Failure("Unable to decode image bounds.")

        val mime = bounds.mimeType?.lowercase()
        if (mime != null && mime !in SUPPORTED_MIME_TYPES) {
            return PreprocessResult.UnsupportedFormat(mime)
        }
        if (!ImageDecoderCompat.isSafeDimensions(bounds.width, bounds.height)) {
            return PreprocessResult.Failure("Image dimensions exceed safety limits (${bounds.width}x${bounds.height}).")
        }
        if (cancellation.get()) return PreprocessResult.Failure("Cancelled")

        // Read ONLY EXIF orientation tag (never read GPS or location metadata).
        val orientation = readOrientationOnly(context, uri)

        val target = config.imageSize
        val sampleSize = ImageDecoderCompat.calculateInSampleSize(bounds.width, bounds.height, target * 2, target * 2)
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }

        val decoded = try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, options)
            }
        } catch (exc: Exception) {
            return PreprocessResult.Failure("Image decode error: ${exc.message ?: "unknown"}")
        } ?: return PreprocessResult.Failure("Corrupted or undecodable image stream.")

        if (cancellation.get()) {
            decoded.recycle()
            return PreprocessResult.Failure("Cancelled")
        }

        return try {
            val oriented = applyExifOrientation(decoded, orientation)
            if (oriented !== decoded) decoded.recycle()
            try {
                val tensor = preprocessBitmapToNchw(oriented, config)
                PreprocessResult.Success(tensor, bounds.width, bounds.height)
            } finally {
                if (!oriented.isRecycled) oriented.recycle()
            }
        } catch (exc: Exception) {
            PreprocessResult.Failure("Preprocessing failed: ${exc.message ?: "unknown"}")
        }
    }

    fun preprocessBitmapToNchw(
        bitmap: Bitmap,
        config: PreprocessConfig = PreprocessConfig(),
    ): FloatArray {
        val target = config.imageSize
        val srcW = bitmap.width
        val srcH = bitmap.height
        require(srcW > 0 && srcH > 0) { "Bitmap dimensions must be positive." }

        // Shortest-edge resize + center crop to target x target (matching CLIPProcessor)
        val scale = if (srcW < srcH) {
            target.toFloat() / srcW.toFloat()
        } else {
            target.toFloat() / srcH.toFloat()
        }
        val scaledW = (srcW * scale).roundToInt().coerceAtLeast(target)
        val scaledH = (srcH * scale).roundToInt().coerceAtLeast(target)

        val resized = Bitmap.createScaledBitmap(bitmap, scaledW, scaledH, true)
        val cropX = ((scaledW - target) / 2).coerceAtLeast(0)
        val cropY = ((scaledH - target) / 2).coerceAtLeast(0)
        val cropped = Bitmap.createBitmap(resized, cropX, cropY, target, target)
        if (resized !== bitmap && resized !== cropped) resized.recycle()

        val pixels = IntArray(target * target)
        cropped.getPixels(pixels, 0, target, 0, 0, target, target)
        if (cropped !== bitmap) cropped.recycle()

        val planeSize = target * target
        val tensor = FloatArray(3 * planeSize)
        val meanR = config.imageMean[0]
        val meanG = config.imageMean[1]
        val meanB = config.imageMean[2]
        val stdR = config.imageStd[0]
        val stdG = config.imageStd[1]
        val stdB = config.imageStd[2]

        for (i in 0 until planeSize) {
            val px = pixels[i]
            val a = ((px ushr 24) and 0xFF) / 255.0f
            val r = (((px ushr 16) and 0xFF) / 255.0f) * a + (1.0f - a)
            val g = (((px ushr 8) and 0xFF) / 255.0f) * a + (1.0f - a)
            val b = ((px and 0xFF) / 255.0f) * a + (1.0f - a)
            tensor[i] = (r - meanR) / stdR
            tensor[planeSize + i] = (g - meanG) / stdG
            tensor[2 * planeSize + i] = (b - meanB) / stdB
        }
        return tensor
    }

    private fun readOrientationOnly(context: Context, uri: Uri): Int {
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }
}
