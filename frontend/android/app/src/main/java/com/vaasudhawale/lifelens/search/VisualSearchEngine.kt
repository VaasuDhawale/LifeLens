package com.vaasudhawale.lifelens.search

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.vaasudhawale.lifelens.database.FileEntity
import com.vaasudhawale.lifelens.database.LifeLensDatabase
import com.vaasudhawale.lifelens.indexing.ContentHasher
import com.vaasudhawale.lifelens.indexing.HashResult
import com.vaasudhawale.lifelens.storage.AccessStatus
import com.vaasudhawale.lifelens.vectorsearch.SqliteEmbeddingStore
import com.vaasudhawale.lifelens.visual.VisualEmbeddingEngine
import com.vaasudhawale.lifelens.visual.VisualEmbeddingPipeline
import java.util.concurrent.atomic.AtomicBoolean

data class VisualSearchOutcome(
    val candidates: List<LocalSearchCandidate>,
    val notice: String? = null,
)

object VisualSearchEngine {
    // Calibrated cosine floor for LAION CLIP ViT-B/32 normalized embeddings (not a probability).
    const val DEFAULT_VISUAL_THRESHOLD = 0.21
    const val NEAR_DUPLICATE_THRESHOLD = 0.97

    fun hasUnsupportedNonLatinScript(query: String): Boolean {
        return query.any { ch ->
            val block = Character.UnicodeBlock.of(ch)
            block == Character.UnicodeBlock.DEVANAGARI ||
                block == Character.UnicodeBlock.ARABIC ||
                block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS ||
                block == Character.UnicodeBlock.TAMIL ||
                block == Character.UnicodeBlock.BENGALI
        }
    }

    fun searchByText(
        context: Context,
        db: LifeLensDatabase,
        processed: ProcessedQuery,
        candidateFilesById: Map<String, FileEntity>,
        threshold: Double = DEFAULT_VISUAL_THRESHOLD,
        topK: Int = 50,
        cancellation: AtomicBoolean = AtomicBoolean(false),
    ): VisualSearchOutcome {
        if (processed.normalizedQuery.isEmpty() || candidateFilesById.isEmpty()) {
            return VisualSearchOutcome(emptyList())
        }
        val engine = VisualEmbeddingEngine.getOrCreate(context)
            ?: return VisualSearchOutcome(emptyList(), "Visual AI model is not installed.")
        if (cancellation.get()) return VisualSearchOutcome(emptyList())

        val notice = if (hasUnsupportedNonLatinScript(processed.rawQuery)) {
            "Current on-device visual model (CLIP ViT-B/32) is English-trained; non-Latin queries are not reliably supported for visual retrieval."
        } else {
            null
        }

        val queryVec = engine.embedText(processed.normalizedQuery)
        if (cancellation.get()) return VisualSearchOutcome(emptyList(), notice)

        val candidates = searchByVector(
            db = db,
            engine = engine,
            queryVec = queryVec,
            candidateFilesById = candidateFilesById,
            threshold = threshold,
            topK = topK,
            referenceHash = null,
            excludeFileId = null,
            matchKindLabel = "TEXT_TO_IMAGE",
            cancellation = cancellation,
        )
        return VisualSearchOutcome(candidates, notice)
    }

    fun searchSimilarByUri(
        context: Context,
        db: LifeLensDatabase,
        referenceUri: Uri,
        threshold: Double = 0.65,
        topK: Int = 30,
        cancellation: AtomicBoolean = AtomicBoolean(false),
    ): VisualSearchOutcome {
        val engine = VisualEmbeddingEngine.getOrCreate(context)
            ?: return VisualSearchOutcome(emptyList(), "Visual AI model is not installed.")
        val refHash = context.contentResolver.openInputStream(referenceUri)?.use { stream ->
            (ContentHasher.hashStream(stream) as? HashResult.Success)?.sha256
        }
        val queryVec = engine.embedImageUri(context, referenceUri, cancellation)
        if (cancellation.get()) return VisualSearchOutcome(emptyList())

        val authorizedImages = loadAuthorizedImages(db)
        val candidates = searchByVector(
            db = db,
            engine = engine,
            queryVec = queryVec,
            candidateFilesById = authorizedImages,
            threshold = threshold,
            topK = topK,
            referenceHash = refHash,
            excludeFileId = null,
            matchKindLabel = "VISUAL_SIMILARITY",
            cancellation = cancellation,
        )
        return VisualSearchOutcome(candidates)
    }

    fun searchSimilarByBitmap(
        context: Context,
        db: LifeLensDatabase,
        bitmap: Bitmap,
        threshold: Double = 0.65,
        topK: Int = 30,
        referenceHash: String? = null,
        excludeFileId: String? = null,
        cancellation: AtomicBoolean = AtomicBoolean(false),
    ): VisualSearchOutcome {
        val engine = VisualEmbeddingEngine.getOrCreate(context)
            ?: return VisualSearchOutcome(emptyList(), "Visual AI model is not installed.")
        val queryVec = engine.embedBitmap(bitmap)
        val authorizedImages = loadAuthorizedImages(db)
        val candidates = searchByVector(
            db = db,
            engine = engine,
            queryVec = queryVec,
            candidateFilesById = authorizedImages,
            threshold = threshold,
            topK = topK,
            referenceHash = referenceHash,
            excludeFileId = excludeFileId,
            matchKindLabel = "VISUAL_SIMILARITY",
            cancellation = cancellation,
        )
        return VisualSearchOutcome(candidates)
    }

    fun searchSimilarByIndexedFile(
        context: Context,
        db: LifeLensDatabase,
        fileId: String,
        threshold: Double = 0.65,
        topK: Int = 30,
        cancellation: AtomicBoolean = AtomicBoolean(false),
    ): VisualSearchOutcome {
        val file = db.fileDao().getById(fileId)
            ?: return VisualSearchOutcome(emptyList(), "Reference photo not found.")
        val source = db.sourceDao().getById(file.sourceId)
        if (source == null || !source.available || source.permissionStatus in setOf("revoked", "denied") ||
            file.accessStatus != AccessStatus.ACCESSIBLE.wireName
        ) {
            return VisualSearchOutcome(emptyList(), "Reference photo is not accessible.")
        }
        val engine = VisualEmbeddingEngine.getOrCreate(context)
            ?: return VisualSearchOutcome(emptyList(), "Visual AI model is not installed.")
        val profile = engine.manifest.toProfile()

        val cid = file.contentId
        val storedVec = if (cid != null) {
            db.embeddingDao().listForContentAndModel(cid, profile.modelId, profile.modelRevision)
                .firstOrNull()?.let {
                    com.vaasudhawale.lifelens.vectorsearch.VectorCodec.decodeFloat32(it.vectorBlob, it.dimension)
                }
        } else {
            null
        }
        val queryVec = storedVec ?: engine.embedImageUri(context, Uri.parse(file.uriString), cancellation)
        val authorizedImages = loadAuthorizedImages(db)
        val candidates = searchByVector(
            db = db,
            engine = engine,
            queryVec = queryVec,
            candidateFilesById = authorizedImages,
            threshold = threshold,
            topK = topK,
            referenceHash = file.contentHash,
            excludeFileId = file.fileId,
            matchKindLabel = "VISUAL_SIMILARITY",
            cancellation = cancellation,
        )
        return VisualSearchOutcome(candidates)
    }

    private fun loadAuthorizedImages(db: LifeLensDatabase): Map<String, FileEntity> {
        val authorizedSources = db.sourceDao().listAll()
            .filter { it.available && it.permissionStatus !in setOf("revoked", "denied") }
            .map { it.sourceId }
            .toHashSet()
        val result = linkedMapOf<String, FileEntity>()
        var offset = 0
        while (true) {
            val batch = db.fileDao().listAll(200, offset)
            if (batch.isEmpty()) break
            for (f in batch) {
                if (f.sourceId in authorizedSources &&
                    f.accessStatus == AccessStatus.ACCESSIBLE.wireName &&
                    VisualEmbeddingPipeline.isImageFile(f)
                ) {
                    result[f.fileId] = f
                }
            }
            offset += batch.size
        }
        return result
    }

    private fun searchByVector(
        db: LifeLensDatabase,
        engine: VisualEmbeddingEngine,
        queryVec: FloatArray,
        candidateFilesById: Map<String, FileEntity>,
        threshold: Double,
        topK: Int,
        referenceHash: String?,
        excludeFileId: String?,
        matchKindLabel: String,
        cancellation: AtomicBoolean,
    ): List<LocalSearchCandidate> {
        val profile = engine.manifest.toProfile()
        val store = SqliteEmbeddingStore(db)
        val rawMatches = store.search(queryVec, profile, topK = (topK * 3).coerceAtLeast(60))

        val bestByContent = linkedMapOf<String, Double>()
        for (m in rawMatches) {
            if (cancellation.get()) break
            val sim = m.score.toDouble().coerceIn(-1.0, 1.0)
            if (sim < threshold) continue
            val current = bestByContent[m.contentId]
            if (current == null || sim > current) {
                bestByContent[m.contentId] = sim
            }
        }
        if (bestByContent.isEmpty()) return emptyList()

        val results = mutableListOf<LocalSearchCandidate>()
        for (file in candidateFilesById.values) {
            if (cancellation.get()) break
            if (!VisualEmbeddingPipeline.isImageFile(file)) continue
            if (excludeFileId != null && file.fileId == excludeFileId) continue
            val cid = file.contentId ?: continue
            val sim = bestByContent[cid] ?: continue

            val kind = when {
                referenceHash != null && file.contentHash != null && file.contentHash == referenceHash -> "EXACT_DUPLICATE"
                referenceHash != null && sim >= NEAR_DUPLICATE_THRESHOLD -> "NEAR_DUPLICATE"
                else -> matchKindLabel
            }
            val pct = (sim * 100.0).coerceIn(0.0, 100.0)
            val evidence = when (kind) {
                "EXACT_DUPLICATE" -> "Exact byte duplicate (SHA-256 match)"
                "NEAR_DUPLICATE" -> "Near-duplicate visual match (${"%.1f".format(pct)}%)"
                "VISUAL_SIMILARITY" -> "Visually similar (${"%.1f".format(pct)}%)"
                else -> "Visual content match (${"%.1f".format(pct)}%)"
            }

            results.add(
                LocalSearchCandidate(
                    file = file,
                    score = sim.coerceIn(0.0, 1.0),
                    matchedKeywords = emptyList(),
                    filenameMatch = false,
                    contentMatch = true,
                    phraseMatch = false,
                    occurrenceCount = 0,
                    snippet = evidence,
                    snippetHighlights = emptyList(),
                    visualSimilarity = sim,
                    visualMatchKind = kind,
                ),
            )
        }

        return results.sortedWith(
            compareByDescending<LocalSearchCandidate> { it.score }
                .thenBy { it.file.displayName.lowercase() }
                .thenBy { it.file.fileId },
        ).take(topK)
    }
}
