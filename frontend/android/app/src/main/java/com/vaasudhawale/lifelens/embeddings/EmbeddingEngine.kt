package com.vaasudhawale.lifelens.embeddings

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import java.io.File
import java.nio.LongBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.withLock
import kotlin.math.sqrt

class EmbeddingEngine(
    private val modelDir: File,
    val manifest: ModelManifest,
) : AutoCloseable {

    private val lock = Any()
    private var env: OrtEnvironment? = null
    private var session: OrtSession? = null
    private var tokenizer: TokenizerService? = null

    fun ensureInitialized() {
        synchronized(lock) {
            if (session != null && tokenizer != null) return
            runCatching { com.vaasudhawale.lifelens.visual.VisualEmbeddingEngine.invalidateCache() }
            val onnxFile = File(modelDir, manifest.onnxFile)
            val tokFile = File(modelDir, manifest.tokenizerFile)
            require(onnxFile.exists() && tokFile.exists()) { "Model files are missing." }

            val ortEnv = env ?: OrtEnvironment.getEnvironment().also { env = it }
            val opts = OrtSession.SessionOptions().apply {
                val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
                setIntraOpNumThreads(threads)
                setInterOpNumThreads(1)
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
            }
            session = ortEnv.createSession(onnxFile.absolutePath, opts)
            tokenizer = TokenizerService(tokFile)
        }
    }

    fun embedQuery(query: String, maxLength: Int = 256): FloatArray {
        val prefixed = "${manifest.queryPrefix}${query.trim()}"
        return embedBatchRaw(listOf(prefixed), maxLength).single()
    }

    fun embedPassages(
        passages: List<String>,
        batchSize: Int = 8,
        maxLength: Int = 256,
        cancellation: AtomicBoolean? = null,
    ): List<FloatArray> {
        if (passages.isEmpty()) return emptyList()
        val out = ArrayList<FloatArray>(passages.size)
        val prefixed = passages.map { "${manifest.passagePrefix}${it.trim()}" }
        for (chunk in prefixed.chunked(batchSize.coerceIn(1, 16))) {
            if (cancellation?.get() == true) break
            out.addAll(embedBatchRaw(chunk, maxLength))
        }
        return out
    }

    fun embedBatchRaw(texts: List<String>, maxLength: Int = 256): List<FloatArray> {
        return OnnxSessionLifecycleLock.lock.withLock {
            ensureInitialized()
            val ortEnv = env!!
            val ortSession = session!!
            val tok = tokenizer!!

            val batch = tok.encodeBatch(texts, maxLength.coerceIn(8, manifest.maxSeqLength))
            val shape = longArrayOf(batch.inputIds.size.toLong(), batch.seqLength.toLong())

            val flatIds = LongArray(batch.inputIds.size * batch.seqLength)
            val flatMask = LongArray(batch.attentionMask.size * batch.seqLength)
            for (r in batch.inputIds.indices) {
                System.arraycopy(batch.inputIds[r], 0, flatIds, r * batch.seqLength, batch.seqLength)
                System.arraycopy(batch.attentionMask[r], 0, flatMask, r * batch.seqLength, batch.seqLength)
            }

            val idsTensor = OnnxTensor.createTensor(ortEnv, LongBuffer.wrap(flatIds), shape)
            val maskTensor = OnnxTensor.createTensor(ortEnv, LongBuffer.wrap(flatMask), shape)
            idsTensor.use { idT ->
                maskTensor.use { maskT ->
                    ortSession.run(mapOf("input_ids" to idT, "attention_mask" to maskT)).use { results ->
                        @Suppress("UNCHECKED_CAST")
                        val hidden = results[0].value as Array<Array<FloatArray>>
                        meanPoolAndNormalize(hidden, batch.attentionMask, manifest.dimension)
                    }
                }
            }
        }
    }

    private fun meanPoolAndNormalize(
        hidden: Array<Array<FloatArray>>,
        attentionMask: Array<LongArray>,
        dim: Int,
    ): List<FloatArray> {
        return hidden.indices.map { b ->
            val pooled = FloatArray(dim)
            var count = 0f
            val seq = hidden[b]
            val mask = attentionMask[b]
            for (t in seq.indices) {
                if (mask[t] == 0L) continue
                count += 1f
                val vec = seq[t]
                for (d in 0 until dim) {
                    pooled[d] += vec[d]
                }
            }
            val denom = count.coerceAtLeast(1f)
            var sumSq = 0.0
            for (d in 0 until dim) {
                pooled[d] /= denom
                sumSq += pooled[d].toDouble() * pooled[d].toDouble()
            }
            val norm = sqrt(sumSq).toFloat().coerceAtLeast(1e-12f)
            for (d in 0 until dim) {
                pooled[d] /= norm
            }
            pooled
        }
    }

    override fun close() {
        synchronized(lock) {
            runCatching { session?.close() }
            session = null
            tokenizer = null
        }
    }

    companion object {
        @Volatile
        private var cached: EmbeddingEngine? = null

        fun getOrCreate(context: Context, modelId: String = ModelManager.DEFAULT_MODEL_ID): EmbeddingEngine? {
            val existing = cached
            if (existing != null && existing.manifest.modelId == modelId) return existing
            val state = ModelManager.getInstalledState(context, modelId)
            if (!state.installed || !state.compatible || state.manifest == null || state.modelDir == null) {
                return null
            }
            return synchronized(this) {
                cached?.close()
                EmbeddingEngine(state.modelDir, state.manifest).also { cached = it }
            }
        }

        fun resetCache() {
            OnnxSessionLifecycleLock.lock.withLock {
                synchronized(this) {
                    cached?.close()
                    cached = null
                }
            }
        }
    }
}
