package com.vaasudhawale.lifelens.search

import android.content.Context
import com.vaasudhawale.lifelens.database.FileEntity
import com.vaasudhawale.lifelens.database.LifeLensDatabase
import com.vaasudhawale.lifelens.embeddings.EmbeddingEngine
import com.vaasudhawale.lifelens.vectorsearch.SqliteEmbeddingStore
import java.util.concurrent.atomic.AtomicBoolean

object SemanticSearchEngine {
    // Default calibrated cosine floor for E5-small normalized embeddings (distinct from raw probability).
    const val DEFAULT_SEMANTIC_THRESHOLD = 0.72

    fun search(
        context: Context,
        db: LifeLensDatabase,
        processed: ProcessedQuery,
        candidateFilesById: Map<String, FileEntity>,
        threshold: Double,
        topK: Int = 50,
        cancellation: AtomicBoolean = AtomicBoolean(false),
    ): List<LocalSearchCandidate> {
        if (processed.normalizedQuery.isEmpty() || candidateFilesById.isEmpty()) return emptyList()
        val engine = EmbeddingEngine.getOrCreate(context) ?: return emptyList()
        if (cancellation.get()) return emptyList()

        val queryVec = engine.embedQuery(processed.normalizedQuery)
        if (cancellation.get()) return emptyList()

        val profile = engine.manifest.toProfile()
        val store = SqliteEmbeddingStore(db)
        val rawMatches = store.search(queryVec, profile, topK = (topK * 3).coerceAtLeast(60))

        // Aggregate chunk matches to content level (max chunk similarity per contentId)
        val bestByContent = linkedMapOf<String, Pair<Double, String?>>()
        for (m in rawMatches) {
            if (cancellation.get()) break
            val sim = m.score.toDouble().coerceIn(0.0, 1.0)
            if (sim < threshold) continue
            val current = bestByContent[m.contentId]
            if (current == null || sim > current.first) {
                bestByContent[m.contentId] = sim to m.chunkId
            }
        }
        if (bestByContent.isEmpty()) return emptyList()

        val results = mutableListOf<LocalSearchCandidate>()
        for (file in candidateFilesById.values) {
            if (cancellation.get()) break
            val cid = file.contentId ?: continue
            val match = bestByContent[cid] ?: continue
            val (sim, chunkId) = match

            val chunks = db.chunkDao().listByContentId(cid)
            val matchedChunk = chunks.firstOrNull { it.chunkId == chunkId } ?: chunks.firstOrNull()
            val snippet = matchedChunk?.let { SnippetGenerator.generate(it.unicodeText, emptyList()) }

            results.add(
                LocalSearchCandidate(
                    file = file,
                    score = sim,
                    matchedKeywords = emptyList(),
                    filenameMatch = false,
                    contentMatch = true,
                    phraseMatch = false,
                    occurrenceCount = 0,
                    snippet = snippet?.text,
                    snippetHighlights = emptyList(),
                    semanticSimilarity = sim,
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
