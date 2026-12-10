package com.vaasudhawale.lifelens.visual

import android.content.Context
import android.net.Uri
import com.vaasudhawale.lifelens.database.FileEntity
import com.vaasudhawale.lifelens.database.IndexingErrorEntity
import com.vaasudhawale.lifelens.database.IndexingJobEntity
import com.vaasudhawale.lifelens.database.LifeLensDatabase
import com.vaasudhawale.lifelens.embeddings.ModelManager
import com.vaasudhawale.lifelens.indexing.IndexingState
import com.vaasudhawale.lifelens.vectorsearch.SqliteEmbeddingStore
import com.vaasudhawale.lifelens.vectorsearch.VectorRecord
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

data class VisualIndexingSummary(
    val modelId: String,
    val processedImages: Int,
    val reusedImages: Int,
    val failedImages: Int,
    val unsupportedImages: Int,
    val cancelled: Boolean,
    val error: String? = null,
)

data class VisualIndexStatistics(
    val totalImages: Int,
    val indexedImages: Int,
    val pendingImages: Int,
    val failedImages: Int,
    val storedVisualVectors: Int,
    val modelId: String,
    val modelRevision: String?,
)

object VisualEmbeddingPipeline {
    const val STAGE_VISUAL_EMBEDDED = "VISUAL_EMBEDDED"

    fun isImageFile(file: FileEntity): Boolean {
        val mime = file.mimeType.lowercase()
        if (mime.startsWith("image/")) return true
        val ext = file.extension.lowercase()
        return ext in setOf("jpg", "jpeg", "png", "webp", "bmp", "heic", "heif", "gif")
    }

    fun getStatistics(
        db: LifeLensDatabase,
        modelId: String = ModelManager.DEFAULT_VISUAL_MODEL_ID,
    ): VisualIndexStatistics {
        val reg = db.modelRegistryDao().getById(modelId)
        val revision = reg?.modelRevision
        val vectors = if (revision != null) {
            db.embeddingDao().listByModelAndModality(modelId, revision, "visual")
        } else {
            emptyList()
        }
        val embeddedContentIds = vectors.map { it.contentId }.toHashSet()
        val grantedSources = db.sourceDao().listAll()
            .filter { it.permissionStatus == "granted" && it.available }
            .map { it.sourceId }
            .toHashSet()

        var total = 0
        var indexed = 0
        var pending = 0
        var failed = 0
        var offset = 0
        while (true) {
            val batch = db.fileDao().listAll(200, offset)
            if (batch.isEmpty()) break
            for (f in batch) {
                if (!isImageFile(f) || f.accessStatus != "accessible" || f.sourceId !in grantedSources) continue
                total++
                when {
                    f.contentId != null && f.contentId in embeddedContentIds -> indexed++
                    f.indexingStatus == IndexingState.FAILED -> failed++
                    f.indexingStatus == IndexingState.UNSUPPORTED -> Unit
                    else -> pending++
                }
            }
            offset += batch.size
        }
        return VisualIndexStatistics(
            totalImages = total,
            indexedImages = indexed,
            pendingImages = pending,
            failedImages = failed,
            storedVisualVectors = vectors.size,
            modelId = modelId,
            modelRevision = revision,
        )
    }

    fun generatePendingVisualEmbeddings(
        context: Context,
        db: LifeLensDatabase,
        modelId: String = ModelManager.DEFAULT_VISUAL_MODEL_ID,
        batchSize: Int = 8,
        retryFailed: Boolean = false,
        cancellation: AtomicBoolean = AtomicBoolean(false),
        onProgress: ((processed: Int, total: Int) -> Unit)? = null,
    ): VisualIndexingSummary {
        val engine = VisualEmbeddingEngine.getOrCreate(context, modelId)
            ?: return VisualIndexingSummary(modelId, 0, 0, 0, 0, false, "No compatible visual AI model is installed.")

        val profile = engine.manifest.toProfile()
        val store = SqliteEmbeddingStore(db)
        store.validateModelProfile(profile)

        val grantedSources = db.sourceDao().listAll()
            .filter { it.permissionStatus == "granted" && it.available }
            .map { it.sourceId }
            .toHashSet()

        val candidates = mutableListOf<FileEntity>()
        var offset = 0
        while (true) {
            val batch = db.fileDao().listAll(200, offset)
            if (batch.isEmpty()) break
            for (f in batch) {
                if (!isImageFile(f)) continue
                if (f.accessStatus != "accessible" || f.sourceId !in grantedSources) continue
                if (f.contentId == null) continue
                if (!retryFailed && f.indexingStatus == IndexingState.FAILED) continue
                if (f.indexingStatus == IndexingState.UNSUPPORTED) continue
                candidates.add(f)
            }
            offset += batch.size
        }

        val jobId = "vis_${UUID.randomUUID().toString().take(8)}"
        val startedAt = System.currentTimeMillis()
        db.indexingJobDao().upsert(
            IndexingJobEntity(
                jobId = jobId,
                sourceId = null,
                jobType = "visual_embedding",
                jobState = "running",
                progress = 0,
                filesDiscovered = candidates.size,
                filesProcessed = 0,
                filesSkipped = 0,
                filesFailed = 0,
                retryCount = 0,
                createdAt = startedAt,
                startedAt = startedAt,
                completedAt = null,
                cancelled = false,
            ),
        )

        var processed = 0
        var reused = 0
        var failed = 0
        var unsupported = 0
        val pendingRecords = ArrayList<VectorRecord>(batchSize)
        val inBatchContentIds = HashSet<String>()

        fun flushBatch() {
            if (pendingRecords.isNotEmpty()) {
                store.upsertBatch(pendingRecords)
                pendingRecords.clear()
            }
        }

        for ((idx, file) in candidates.withIndex()) {
            if (cancellation.get()) {
                flushBatch()
                db.indexingJobDao().upsert(
                    IndexingJobEntity(
                        jobId = jobId,
                        sourceId = null,
                        jobType = "visual_embedding",
                        jobState = "cancelled",
                        progress = if (candidates.isEmpty()) 100 else (idx * 100) / candidates.size,
                        filesDiscovered = candidates.size,
                        filesProcessed = idx,
                        filesSkipped = reused + unsupported,
                        filesFailed = failed,
                        retryCount = 0,
                        createdAt = startedAt,
                        startedAt = startedAt,
                        completedAt = System.currentTimeMillis(),
                        cancelled = true,
                    ),
                )
                return VisualIndexingSummary(modelId, processed, reused, failed, unsupported, cancelled = true)
            }

            val contentId = file.contentId ?: continue
            val existing = if (contentId in inBatchContentIds) {
                true
            } else {
                db.embeddingDao().listForContentAndModel(contentId, profile.modelId, profile.modelRevision).isNotEmpty()
            }
            if (existing) {
                if (file.indexingStatus != IndexingState.READY_FOR_EMBEDDING || file.extractionStatus != STAGE_VISUAL_EMBEDDED) {
                    db.fileDao().updateIndexingAndExtractionStatus(
                        file.fileId,
                        IndexingState.READY_FOR_EMBEDDING,
                        STAGE_VISUAL_EMBEDDED,
                    )
                }
                reused++
                onProgress?.invoke(idx + 1, candidates.size)
                continue
            }

            try {
                val uri = Uri.parse(file.uriString)
                when (val pre = ImagePreprocessor.preprocessUri(context, uri, engine.preprocessConfig, cancellation)) {
                    is PreprocessResult.Success -> {
                        val vector = engine.embedNormalizedNchw(pre.nchwTensor)
                        val embId = "${contentId}_${profile.modelId}_${profile.modelRevision}_visual"
                        pendingRecords.add(
                            VectorRecord(
                                embeddingId = embId,
                                contentId = contentId,
                                chunkId = null,
                                vector = vector,
                                modelProfile = profile,
                            ),
                        )
                        inBatchContentIds.add(contentId)
                        if (pendingRecords.size >= batchSize) flushBatch()

                        db.fileDao().updateIndexingAndExtractionStatus(
                            file.fileId,
                            IndexingState.READY_FOR_EMBEDDING,
                            STAGE_VISUAL_EMBEDDED,
                        )
                        processed++
                    }
                    is PreprocessResult.UnsupportedFormat -> {
                        unsupported++
                        db.fileDao().updateIndexingAndExtractionStatus(
                            file.fileId,
                            IndexingState.UNSUPPORTED,
                            "UNSUPPORTED",
                        )
                    }
                    is PreprocessResult.Failure -> {
                        failed++
                        db.fileDao().updateIndexingAndExtractionStatus(
                            file.fileId,
                            IndexingState.FAILED,
                            "FAILED",
                        )
                        db.indexingErrorDao().insert(
                            IndexingErrorEntity(
                                jobId = jobId,
                                sourceId = file.sourceId,
                                fileId = file.fileId,
                                errorCode = "PREPROCESS_FAILED",
                                safeMessage = pre.reason.take(200),
                                retryable = true,
                                createdAt = System.currentTimeMillis(),
                            ),
                        )
                    }
                }
            } catch (exc: Exception) {
                failed++
                val msg = (exc.message ?: "Visual inference failed").take(200)
                db.fileDao().updateIndexingAndExtractionStatus(
                    file.fileId,
                    IndexingState.FAILED,
                    "FAILED",
                )
                db.indexingErrorDao().insert(
                    IndexingErrorEntity(
                        jobId = jobId,
                        sourceId = file.sourceId,
                        fileId = file.fileId,
                        errorCode = "INFERENCE_FAILED",
                        safeMessage = msg,
                        retryable = true,
                        createdAt = System.currentTimeMillis(),
                    ),
                )
            }

            if ((idx + 1) % batchSize == 0) {
                db.indexingJobDao().upsert(
                    IndexingJobEntity(
                        jobId = jobId,
                        sourceId = null,
                        jobType = "visual_embedding",
                        jobState = "running",
                        progress = ((idx + 1) * 100) / candidates.size,
                        filesDiscovered = candidates.size,
                        filesProcessed = idx + 1,
                        filesSkipped = reused + unsupported,
                        filesFailed = failed,
                        retryCount = 0,
                        createdAt = startedAt,
                        startedAt = startedAt,
                        completedAt = null,
                        cancelled = false,
                    ),
                )
            }
            onProgress?.invoke(idx + 1, candidates.size)
        }

        flushBatch()
        val end = System.currentTimeMillis()
        db.indexingJobDao().upsert(
            IndexingJobEntity(
                jobId = jobId,
                sourceId = null,
                jobType = "visual_embedding",
                jobState = "completed",
                progress = 100,
                filesDiscovered = candidates.size,
                filesProcessed = candidates.size,
                filesSkipped = reused + unsupported,
                filesFailed = failed,
                retryCount = 0,
                createdAt = startedAt,
                startedAt = startedAt,
                completedAt = end,
                cancelled = false,
            ),
        )
        return VisualIndexingSummary(modelId, processed, reused, failed, unsupported, cancelled = false)
    }
}
