package com.vaasudhawale.lifelens.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Rect
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.vaasudhawale.lifelens.media.ImageDecoderCompat
import com.vaasudhawale.lifelens.search.UnicodeNormalizer
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class OcrTextBlock(
    val text: String,
    val boundingBox: Rect?,
)

data class OcrResult(
    val success: Boolean,
    val rawText: String,
    val normalizedText: String,
    val blocks: List<OcrTextBlock>,
    val script: String,
    val languageCode: String,
    val ocrEngine: String,
    val modelVersion: String,
    val error: String? = null,
)

data class OcrModelInfo(
    val engineId: String,
    val engineName: String,
    val version: String,
    val script: String,
    val languages: List<String>,
    val bundledOffline: Boolean,
    val installed: Boolean,
)

interface OcrBackend {
    fun recognize(bitmap: Bitmap, scriptHint: String): OcrResult
}

object MlKitOcrBackend : OcrBackend {
    const val ENGINE_ID = "mlkit_text_recognition_v2"
    const val MODEL_VERSION = "16.0.1"

    private val latinClient by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val devanagariClient by lazy {
        TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
    }

    override fun recognize(bitmap: Bitmap, scriptHint: String): OcrResult {
        val image = InputImage.fromBitmap(bitmap, 0)
        val useDevanagari = scriptHint == "devanagari" || scriptHint == "mr" || scriptHint == "hi"
        return try {
            val client = if (useDevanagari) devanagariClient else latinClient
            val visionText = Tasks.await(client.process(image), 30, TimeUnit.SECONDS)
            var raw = UnicodeNormalizer.normalizeNfc(visionText.text).trim()
            var blocks = visionText.textBlocks.map { OcrTextBlock(it.text, it.boundingBox) }

            // Bounded auto-fallback: if auto mode found nothing in Latin, try Devanagari once.
            if (raw.isEmpty() && scriptHint == "auto") {
                val devText = Tasks.await(devanagariClient.process(image), 30, TimeUnit.SECONDS)
                val devRaw = UnicodeNormalizer.normalizeNfc(devText.text).trim()
                if (devRaw.isNotEmpty()) {
                    raw = devRaw
                    blocks = devText.textBlocks.map { OcrTextBlock(it.text, it.boundingBox) }
                }
            }

            val lang = MultilingualLanguageDetector.detect(raw)
            OcrResult(
                success = true,
                rawText = raw,
                normalizedText = UnicodeNormalizer.normalizeQuery(raw, 40_000),
                blocks = blocks,
                script = lang.script,
                languageCode = lang.languageCode,
                ocrEngine = ENGINE_ID,
                modelVersion = MODEL_VERSION,
            )
        } catch (exc: Exception) {
            OcrResult(
                success = false,
                rawText = "",
                normalizedText = "",
                blocks = emptyList(),
                script = "unknown",
                languageCode = "unknown",
                ocrEngine = ENGINE_ID,
                modelVersion = MODEL_VERSION,
                error = exc.message ?: "ML Kit OCR failed.",
            )
        }
    }
}

object OfflineOcrEngine {
    const val MAX_OCR_IMAGE_DIM = 2048

    @Volatile
    var backend: OcrBackend = MlKitOcrBackend

    fun getInstalledModels(): List<OcrModelInfo> = listOf(
        OcrModelInfo(
            engineId = "${MlKitOcrBackend.ENGINE_ID}_latin",
            engineName = "ML Kit Text Recognition (Latin)",
            version = MlKitOcrBackend.MODEL_VERSION,
            script = "latin",
            languages = listOf("en", "fr", "de", "es", "pt", "it"),
            bundledOffline = true,
            installed = true,
        ),
        OcrModelInfo(
            engineId = "${MlKitOcrBackend.ENGINE_ID}_devanagari",
            engineName = "ML Kit Text Recognition (Devanagari)",
            version = MlKitOcrBackend.MODEL_VERSION,
            script = "devanagari",
            languages = listOf("mr", "hi", "sa"),
            bundledOffline = true,
            installed = true,
        ),
    )

    fun recognizeBitmap(
        bitmap: Bitmap,
        scriptHint: String = "auto",
        cancellation: AtomicBoolean = AtomicBoolean(false),
    ): OcrResult {
        if (cancellation.get()) {
            return OcrResult(false, "", "", emptyList(), "unknown", "unknown", MlKitOcrBackend.ENGINE_ID, MlKitOcrBackend.MODEL_VERSION, "Cancelled")
        }
        return backend.recognize(bitmap, scriptHint)
    }

    fun recognizeImageUri(
        context: Context,
        uri: Uri,
        scriptHint: String = "auto",
        cancellation: AtomicBoolean = AtomicBoolean(false),
    ): OcrResult {
        if (cancellation.get()) {
            return OcrResult(false, "", "", emptyList(), "unknown", "unknown", MlKitOcrBackend.ENGINE_ID, MlKitOcrBackend.MODEL_VERSION, "Cancelled")
        }
        val bounds = ImageDecoderCompat.readImageBounds(context, uri)
            ?: return OcrResult(false, "", "", emptyList(), "unknown", "unknown", MlKitOcrBackend.ENGINE_ID, MlKitOcrBackend.MODEL_VERSION, "Unable to decode image bounds.")

        if (!ImageDecoderCompat.isSafeDimensions(bounds.width, bounds.height)) {
            return OcrResult(false, "", "", emptyList(), "unknown", "unknown", MlKitOcrBackend.ENGINE_ID, MlKitOcrBackend.MODEL_VERSION, "Image dimensions exceed safety limits.")
        }

        val orientation = readOrientationOnly(context, uri)
        val options = BitmapFactory.Options().apply {
            inSampleSize = ImageDecoderCompat.calculateInSampleSize(bounds.width, bounds.height, MAX_OCR_IMAGE_DIM, MAX_OCR_IMAGE_DIM)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, options)
            }
        } catch (exc: Exception) {
            return OcrResult(false, "", "", emptyList(), "unknown", "unknown", MlKitOcrBackend.ENGINE_ID, MlKitOcrBackend.MODEL_VERSION, exc.message)
        } ?: return OcrResult(false, "", "", emptyList(), "unknown", "unknown", MlKitOcrBackend.ENGINE_ID, MlKitOcrBackend.MODEL_VERSION, "Corrupted or undecodable image.")

        val oriented = applyOrientation(decoded, orientation)
        if (oriented !== decoded) decoded.recycle()

        return try {
            recognizeBitmap(oriented, scriptHint, cancellation)
        } finally {
            if (!oriented.isRecycled) oriented.recycle()
        }
    }

    private fun readOrientationOnly(context: Context, uri: Uri): Int {
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
    }

    private fun applyOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
    }
}
