package com.vaasudhawale.lifelens.search

import android.content.Context
import com.vaasudhawale.lifelens.database.FileEntity
import com.vaasudhawale.lifelens.database.LifeLensDatabase
import java.util.concurrent.atomic.AtomicBoolean

object HybridSearchEngine {
    private const val RRF_K = 20.0
    private const val LEXICAL_WEIGHT = 1.2
    private const val SEMANTIC_WEIGHT = 1.0
    private const val VISUAL_WEIGHT = 0.9

    fun search(
        context: Context,
        db: LifeLensDatabase,
        processed: ProcessedQuery,
        candidateFilesById: Map<String, FileEntity>,
        lexicalThreshold: Double,
        semanticThreshold: Double,
        visualThreshold: Double = VisualSearchEngine.DEFAULT_VISUAL_THRESHOLD,
        cancellation: AtomicBoolean = AtomicBoolean(false),
    ): List<LocalSearchCandidate> {
        if (processed.normalizedQuery.isEmpty() || candidateFilesById.isEmpty()) return emptyList()

        val lexical = KeywordSearchEngine.search(
            db = db,
            processed = processed,
            candidateFilesById = candidateFilesById,
            threshold = lexicalThreshold,
            cancellation = cancellation,
        )
        if (cancellation.get()) return emptyList()

        val semantic = SemanticSearchEngine.search(
            context = context,
            db = db,
            processed = processed,
            candidateFilesById = candidateFilesById,
            threshold = semanticThreshold,
            topK = 50,
            cancellation = cancellation,
        )
        if (cancellation.get()) return emptyList()

        val visual = VisualSearchEngine.searchByText(
            context = context,
            db = db,
            processed = processed,
            candidateFilesById = candidateFilesById,
            threshold = visualThreshold,
            topK = 50,
            cancellation = cancellation,
        ).candidates
        if (cancellation.get()) return emptyList()

        val lexRank = lexical.mapIndexed { idx, item -> item.file.fileId to (idx + 1) }.toMap()
        val lexMap = lexical.associateBy { it.file.fileId }
        val semRank = semantic.mapIndexed { idx, item -> item.file.fileId to (idx + 1) }.toMap()
        val semMap = semantic.associateBy { it.file.fileId }
        val visRank = visual.mapIndexed { idx, item -> item.file.fileId to (idx + 1) }.toMap()
        val visMap = visual.associateBy { it.file.fileId }

        val allIds = (lexMap.keys + semMap.keys + visMap.keys).distinct()
        val maxRrf = (LEXICAL_WEIGHT / (RRF_K + 1.0)) +
            (SEMANTIC_WEIGHT / (RRF_K + 1.0)) +
            (if (visual.isNotEmpty()) (VISUAL_WEIGHT / (RRF_K + 1.0)) else 0.0)

        val fused = allIds.mapNotNull { fid ->
            val lItem = lexMap[fid]
            val sItem = semMap[fid]
            val vItem = visMap[fid]
            val base = lItem ?: sItem ?: vItem ?: return@mapNotNull null

            val rrf = (lexRank[fid]?.let { LEXICAL_WEIGHT / (RRF_K + it) } ?: 0.0) +
                (semRank[fid]?.let { SEMANTIC_WEIGHT / (RRF_K + it) } ?: 0.0) +
                (visRank[fid]?.let { VISUAL_WEIGHT / (RRF_K + it) } ?: 0.0)
            val normalizedRrf = (rrf / maxRrf).coerceIn(0.0, 1.0)

            LocalSearchCandidate(
                file = base.file,
                score = normalizedRrf,
                matchedKeywords = lItem?.matchedKeywords.orEmpty(),
                filenameMatch = lItem?.filenameMatch ?: false,
                contentMatch = (lItem?.contentMatch ?: false) || (sItem?.contentMatch ?: false) || (vItem?.contentMatch ?: false),
                phraseMatch = lItem?.phraseMatch ?: false,
                occurrenceCount = lItem?.occurrenceCount ?: 0,
                snippet = lItem?.snippet ?: sItem?.snippet ?: vItem?.snippet,
                snippetHighlights = lItem?.snippetHighlights.orEmpty(),
                semanticSimilarity = sItem?.semanticSimilarity,
                lexicalScore = lItem?.score,
                visualSimilarity = vItem?.visualSimilarity,
                visualMatchKind = vItem?.visualMatchKind,
            )
        }

        return fused.sortedWith(
            compareByDescending<LocalSearchCandidate> { it.score }
                .thenByDescending { it.matchedKeywords.size }
                .thenBy { it.file.displayName.lowercase() }
                .thenBy { it.file.fileId },
        )
    }
}
