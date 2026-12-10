package com.vaasudhawale.lifelens.visual

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.vaasudhawale.lifelens.embeddings.ClipTokenizer
import com.vaasudhawale.lifelens.embeddings.ModelManager
import com.vaasudhawale.lifelens.embeddings.VisualModelManifest
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.withLock
import kotlin.math.sqrt

/**
 * On-device multimodal CLIP inference engine using ONNX Runtime.
 * Lazily loads vision and text encoders and coordinates session lifecycle.
 */
class VisualEmbeddingEngine private constructor(
    val manifest: VisualModelManifest,
    private val modelDir: File,
    val preprocessConfig: PreprocessConfig,
    private val tokenizer: ClipTokenizer,
) : AutoCloseable {

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val visionLock = Any()
    private val textLock = Any()

    @Volatile
    private var visionSession: OrtSession? = null

    @Volatile
    private var textSession: OrtSession? = null

    private fun buildSessionOptions(): OrtSession.SessionOptions {
        return OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
    }

    private fun getOrLoadVisionSession(): OrtSession {
        visionSession?.let { return it }
        synchronized(visionLock) {
            visionSession?.let { return it }
            runCatching { com.vaasudhawale.lifelens.embeddings.EmbeddingEngine.resetCache() }
            val path = File(modelDir, manifest.visionOnnxFile).absolutePath
            return env.createSession(path, buildSessionOptions()).also { visionSession = it }
        }
    }

    private fun getOrLoadTextSession(): OrtSession {
        textSession?.let { return it }
        synchronized(textLock) {
            textSession?.let { return it }
            runCatching { com.vaasudhawale.lifelens.embeddings.EmbeddingEngine.resetCache() }
            val path = File(modelDir, manifest.textOnnxFile).absolutePath
            return env.createSession(path, buildSessionOptions()).also { textSession = it }
        }
    }

    fun embedImageUri(
        context: Context,
        uri: Uri,
        cancellation: AtomicBoolean = AtomicBoolean(false),
    ): FloatArray {
        val pre = ImagePreprocessor.preprocessUri(context, uri, preprocessConfig, cancellation)
        return when (pre) {
            is PreprocessResult.Success -> embedNormalizedNchw(pre.nchwTensor)
            is PreprocessResult.UnsupportedFormat -> throw IllegalArgumentException("Unsupported image format: ${pre.mimeType ?: "unknown"}")
            is PreprocessResult.Failure -> throw IllegalStateException(pre.reason)
        }
    }

    fun embedBitmap(bitmap: Bitmap): FloatArray {
        val tensor = ImagePreprocessor.preprocessBitmapToNchw(bitmap, preprocessConfig)
        return embedNormalizedNchw(tensor)
    }

    fun embedNormalizedNchw(nchwTensor: FloatArray): FloatArray {
        val size = preprocessConfig.imageSize
        require(nchwTensor.size == 3 * size * size) {
            "Expected ${3 * size * size} floats, got ${nchwTensor.size}"
        }
        return com.vaasudhawale.lifelens.embeddings.OnnxSessionLifecycleLock.lock.withLock {
            val session = getOrLoadVisionSession()
            val shape = longArrayOf(1L, 3L, size.toLong(), size.toLong())
            val inputName = session.inputNames.first()
            OnnxTensor.createTensor(env, FloatBuffer.wrap(nchwTensor), shape).use { tensor ->
                session.run(mapOf(inputName to tensor)).use { results ->
                    val raw = extractVector(results[0].value, manifest.dimension)
                    validateAndNormalize(raw)
                }
            }
        }
    }

    fun embedText(query: String): FloatArray {
        val trimmed = query.trim()
        require(trimmed.isNotEmpty()) { "Visual query must not be empty." }
        val encoded = tokenizer.encode(trimmed, manifest.maxSeqLength)
        return com.vaasudhawale.lifelens.embeddings.OnnxSessionLifecycleLock.lock.withLock {
            val session = getOrLoadTextSession()
            val shape = longArrayOf(1L, manifest.maxSeqLength.toLong())
            OnnxTensor.createTensor(env, LongBuffer.wrap(encoded.inputIds), shape).use { idsTensor ->
                OnnxTensor.createTensor(env, LongBuffer.wrap(encoded.attentionMask), shape).use { maskTensor ->
                    val inputs = mapOf(
                        "input_ids" to idsTensor,
                        "attention_mask" to maskTensor,
                    )
                    session.run(inputs).use { results ->
                        val raw = extractVector(results[0].value, manifest.dimension)
                        validateAndNormalize(raw)
                    }
                }
            }
        }
    }

    private fun extractVector(value: Any?, expectedDim: Int): FloatArray {
        val vec = when (value) {
            is Array<*> -> (value.firstOrNull() as? FloatArray)
            is FloatArray -> value
            else -> null
        } ?: throw IllegalStateException("Unexpected ONNX output tensor type.")
        require(vec.size == expectedDim) {
            "Expected vector dimension $expectedDim, got ${vec.size}."
        }
        return vec
    }

    private fun validateAndNormalize(vec: FloatArray): FloatArray {
        var sumSq = 0.0
        for (v in vec) {
            require(v.isFinite()) { "ONNX output contains non-finite value." }
            sumSq += v.toDouble() * v.toDouble()
        }
        val norm = sqrt(sumSq).toFloat()
        require(norm > 0f) { "ONNX output vector has zero norm." }
        return FloatArray(vec.size) { i -> vec[i] / norm }
    }

    fun releaseUnusedEncoders() {
        synchronized(visionLock) {
            visionSession?.close()
            visionSession = null
        }
        synchronized(textLock) {
            textSession?.close()
            textSession = null
        }
    }

    override fun close() {
        releaseUnusedEncoders()
    }

    companion object {
        @Volatile
        private var cachedEngine: VisualEmbeddingEngine? = null

        fun getOrCreate(
            context: Context,
            modelId: String = ModelManager.DEFAULT_VISUAL_MODEL_ID,
        ): VisualEmbeddingEngine? {
            val state = ModelManager.getVisualInstalledState(context, modelId)
            if (!state.installed || !state.compatible || state.manifest == null || state.modelDir == null) {
                return null
            }
            val manifest = state.manifest
            val existing = cachedEngine
            if (existing != null &&
                existing.manifest.modelId == manifest.modelId &&
                existing.manifest.modelRevision == manifest.modelRevision &&
                existing.manifest.visionOnnxSha256 == manifest.visionOnnxSha256
            ) {
                return existing
            }
            synchronized(this) {
                val again = cachedEngine
                if (again != null &&
                    again.manifest.modelId == manifest.modelId &&
                    again.manifest.modelRevision == manifest.modelRevision &&
                    again.manifest.visionOnnxSha256 == manifest.visionOnnxSha256
                ) {
                    return again
                }
                again?.close()
                val preCfg = PreprocessConfig.fromFile(File(state.modelDir, manifest.preprocessorFile))
                val tokenizer = ClipTokenizer.fromFile(File(state.modelDir, manifest.tokenizerFile), manifest.maxSeqLength)
                return VisualEmbeddingEngine(manifest, state.modelDir, preCfg, tokenizer).also {
                    cachedEngine = it
                }
            }
        }

        fun invalidateCache() {
            com.vaasudhawale.lifelens.embeddings.OnnxSessionLifecycleLock.lock.withLock {
                synchronized(this) {
                    cachedEngine?.close()
                    cachedEngine = null
                }
            }
        }
    }
}
