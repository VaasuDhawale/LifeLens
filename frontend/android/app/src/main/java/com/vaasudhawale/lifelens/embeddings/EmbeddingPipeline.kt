package com.vaasudhawale.lifelens.embeddings

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.vaasudhawale.lifelens.database.LifeLensDatabase
import com.vaasudhawale.lifelens.indexing.IndexingState
import com.vaasudhawale.lifelens.vectorsearch.SqliteEmbeddingStore
import com.vaasudhawale.lifelens.vectorsearch.VectorRecord
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class EmbeddingJobSummary(
    val modelId: String,
    val processedFiles: Int,
    val reusedFiles: Int,
    val failedFiles: Int,
    val cancelled: Boolean,
    val error: String? = null,
)

object EmbeddingPipeline {

    fun generatePendingEmbeddings(
        context: Context,
        db: LifeLensDatabase,
        modelId: String = ModelManager.DEFAULT_MODEL_ID,
        batchSize: Int = 4,
        cancellation: AtomicBoolean = AtomicBoolean(false),
        onProgress: ((processed: Int, total: Int) -> Unit)? = null,
    ): EmbeddingJobSummary {
        val engine = EmbeddingEngine.getOrCreate(context, modelId)
            ?: return EmbeddingJobSummary(modelId, 0, 0, 0, false, "No compatible AI model is installed.")

        val profile = engine.manifest.toProfile()
        val store = SqliteEmbeddingStore(db)
        store.validateModelProfile(profile)

        val candidates = mutableListOf<com.vaasudhawale.lifelens.database.FileEntity>()
        var offset = 0
        while (true) {
            val batch = db.fileDao().listAll(200, offset)
            if (batch.isEmpty()) break
            for (f in batch) {
                if (f.accessStatus == "accessible" &&
                    f.contentId != null &&
                    f.indexingStatus in setOf(IndexingState.CONTENT_EXTRACTED, IndexingState.READY_FOR_EMBEDDING)
                ) {
                    candidates.add(f)
                }
            }
            offset += batch.size
        }

        var processed = 0
        var reused = 0
        var failed = 0

        for ((idx, file) in candidates.withIndex()) {
            if (cancellation.get()) {
                return EmbeddingJobSummary(modelId, processed, reused, failed, cancelled = true)
            }
            val contentId = file.contentId ?: continue
            val existingVectors = db.embeddingDao().listForContentAndModel(
                contentId,
                profile.modelId,
                profile.modelRevision,
            )
            if (existingVectors.isNotEmpty()) {
                if (file.indexingStatus != IndexingState.READY_FOR_EMBEDDING) {
                    db.fileDao().updateIndexingStatus(file.fileId, IndexingState.READY_FOR_EMBEDDING)
                }
                reused++
                onProgress?.invoke(idx + 1, candidates.size)
                continue
            }

            val chunks = db.chunkDao().listByContentId(contentId)
            if (chunks.isEmpty()) continue

            try {
                val vectors = engine.embedPassages(
                    passages = chunks.map { it.unicodeText },
                    batchSize = batchSize,
                    cancellation = cancellation,
                )
                if (cancellation.get() || vectors.size != chunks.size) {
                    return EmbeddingJobSummary(modelId, processed, reused, failed, cancelled = true)
                }
                val records = chunks.zip(vectors).map { (chunk, vec) ->
                    VectorRecord(
                        embeddingId = "emb_${chunk.chunkId}_${profile.modelRevision.take(8)}",
                        contentId = contentId,
                        chunkId = chunk.chunkId,
                        vector = vec,
                        modelProfile = profile,
                    )
                }
                store.upsertBatch(records)
                db.fileDao().updateIndexingStatus(file.fileId, IndexingState.READY_FOR_EMBEDDING)
                processed++
            } catch (_: Exception) {
                failed++
            }
            onProgress?.invoke(idx + 1, candidates.size)
        }

        return EmbeddingJobSummary(modelId, processed, reused, failed, cancelled = false)
    }
}

class EmbeddingWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : Worker(appContext, workerParams) {

    private val cancellation = AtomicBoolean(false)

    override fun onStopped() {
        cancellation.set(true)
        super.onStopped()
    }

    override fun doWork(): Result {
        val modelId = inputData.getString(KEY_MODEL_ID) ?: ModelManager.DEFAULT_MODEL_ID
        val db = LifeLensDatabase.getInstance(applicationContext)
        val summary = EmbeddingPipeline.generatePendingEmbeddings(
            context = applicationContext,
            db = db,
            modelId = modelId,
            cancellation = cancellation,
        )
        return if (summary.error != null && summary.processedFiles == 0) Result.failure() else Result.success()
    }

    companion object {
        const val KEY_MODEL_ID = "model_id"
        private const val WORK_NAME = "lifelens_embed_pending"

        fun enqueue(context: Context, requiresCharging: Boolean = false, modelId: String = ModelManager.DEFAULT_MODEL_ID) {
            val constraints = Constraints.Builder()
                .setRequiresBatteryNotLow(true)
                .setRequiresCharging(requiresCharging)
                .build()
            val req = OneTimeWorkRequestBuilder<EmbeddingWorker>()
                .setConstraints(constraints)
                .setInputData(workDataOf(KEY_MODEL_ID to modelId))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, req)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        }
    }
}
