package com.vaasudhawale.lifelens.search

import android.content.Context
import com.vaasudhawale.lifelens.database.FileEntity
import com.vaasudhawale.lifelens.database.LifeLensDatabase
import com.vaasudhawale.lifelens.storage.AccessStatus
import java.util.concurrent.atomic.AtomicBoolean

data class LocalSearchFilters(
    val fileTypes: Set<String> = emptySet(),
    val sourceId: String? = null,
    val modifiedAfter: Long? = null,
    val modifiedBefore: Long? = null,
    val minSizeBytes: Long? = null,
    val maxSizeBytes: Long? = null,
)

data class LocalSearchRequest(
    val query: String,
    val mode: LocalSearchMode = LocalSearchMode.KEYWORD,
    val threshold: Double = 0.25,
    val limit: Int = 24,
    val offset: Int = 0,
    val sort: SearchSortOrder = SearchSortOrder.RELEVANCE,
    val caseSensitive: Boolean = false,
    val filters: LocalSearchFilters = LocalSearchFilters(),
)

data class LocalSearchCandidate(
    val file: FileEntity,
    val score: Double,
    val matchedKeywords: List<String>,
    val filenameMatch: Boolean,
    val contentMatch: Boolean,
    val phraseMatch: Boolean,
    val occurrenceCount: Int,
    val snippet: String?,
    val snippetHighlights: List<SnippetHighlight>,
    val semanticSimilarity: Double? = null,
    val lexicalScore: Double? = null,
    val visualSimilarity: Double? = null,
    val visualMatchKind: String? = null,
)

data class LocalSearchResponse(
    val query: String,
    val mode: LocalSearchMode,
    val results: List<LocalSearchCandidate>,
    val total: Int,
    val offset: Int,
    val limit: Int,
    val cancelled: Boolean = false,
    val notice: String? = null,
)

object LocalSearchEngine {

    fun search(
        db: LifeLensDatabase,
        request: LocalSearchRequest,
        cancellation: AtomicBoolean = AtomicBoolean(false),
        context: Context? = null,
    ): LocalSearchResponse {
        val processed = QueryProcessor.process(request.query)
        val safeLimit = request.limit.coerceIn(1, 100)
        val safeOffset = request.offset.coerceAtLeast(0)

        if (processed.normalizedQuery.isEmpty()) {
            return LocalSearchResponse("", request.mode, emptyList(), 0, safeOffset, safeLimit)
        }

        // Only search accessible files belonging to authorized, non-revoked sources
        val authorizedSourceIds = db.sourceDao().listAll()
            .filter { it.available && it.permissionStatus !in setOf("revoked", "denied") }
            .map { it.sourceId }
            .toHashSet()

        val allAccessible = loadEligibleFiles(db, authorizedSourceIds, request.filters)
        if (allAccessible.isEmpty() || cancellation.get()) {
            return LocalSearchResponse(
                processed.normalizedQuery,
                request.mode,
                emptyList(),
                0,
                safeOffset,
                safeLimit,
                cancelled = cancellation.get(),
            )
        }

        var responseNotice: String? = null
        val candidates = when (request.mode) {
            LocalSearchMode.EXACT -> ExactSearchEngine.search(
                db = db,
                processed = processed,
                candidateFiles = allAccessible,
                caseSensitive = request.caseSensitive,
                cancellation = cancellation,
            )
            LocalSearchMode.KEYWORD -> KeywordSearchEngine.search(
                db = db,
                processed = processed,
                candidateFilesById = allAccessible.associateBy { it.fileId },
                threshold = request.threshold.coerceIn(0.0, 1.0),
                cancellation = cancellation,
            )
            LocalSearchMode.SEMANTIC -> {
                if (context == null) emptyList()
                else SemanticSearchEngine.search(
                    context = context,
                    db = db,
                    processed = processed,
                    candidateFilesById = allAccessible.associateBy { it.fileId },
                    threshold = request.threshold.coerceIn(0.0, 1.0),
                    cancellation = cancellation,
                )
            }
            LocalSearchMode.VISUAL -> {
                if (context == null) emptyList()
                else {
                    val outcome = VisualSearchEngine.searchByText(
                        context = context,
                        db = db,
                        processed = processed,
                        candidateFilesById = allAccessible.associateBy { it.fileId },
                        threshold = request.threshold.coerceIn(0.0, 1.0),
                        cancellation = cancellation,
                    )
                    responseNotice = outcome.notice
                    outcome.candidates
                }
            }
            LocalSearchMode.HYBRID -> {
                if (context == null) emptyList()
                else HybridSearchEngine.search(
                    context = context,
                    db = db,
                    processed = processed,
                    candidateFilesById = allAccessible.associateBy { it.fileId },
                    lexicalThreshold = 0.20,
                    semanticThreshold = request.threshold.coerceIn(0.0, 1.0),
                    visualThreshold = VisualSearchEngine.DEFAULT_VISUAL_THRESHOLD,
                    cancellation = cancellation,
                )
            }
        }

        if (cancellation.get()) {
            return LocalSearchResponse(
                processed.normalizedQuery,
                request.mode,
                emptyList(),
                0,
                safeOffset,
                safeLimit,
                cancelled = true,
            )
        }

        val sorted = sortCandidates(candidates, request.sort)
        val page = if (safeOffset >= sorted.size) {
            emptyList()
        } else {
            sorted.subList(safeOffset, (safeOffset + safeLimit).coerceAtMost(sorted.size))
        }

        return LocalSearchResponse(
            query = processed.normalizedQuery,
            mode = request.mode,
            results = page,
            total = sorted.size,
            offset = safeOffset,
            limit = safeLimit,
            cancelled = false,
            notice = responseNotice,
        )
    }

    private fun loadEligibleFiles(
        db: LifeLensDatabase,
        authorizedSourceIds: Set<String>,
        filters: LocalSearchFilters,
    ): List<FileEntity> {
        val out = mutableListOf<FileEntity>()
        var offset = 0
        while (true) {
            val batch = db.fileDao().listAll(500, offset)
            if (batch.isEmpty()) break
            for (file in batch) {
                if (file.sourceId !in authorizedSourceIds) continue
                if (file.accessStatus != AccessStatus.ACCESSIBLE.wireName) continue
                if (filters.sourceId != null && file.sourceId != filters.sourceId) continue
                if (filters.modifiedAfter != null && file.modifiedAt < filters.modifiedAfter) continue
                if (filters.modifiedBefore != null && file.modifiedAt > filters.modifiedBefore) continue
                if (filters.minSizeBytes != null && file.sizeBytes < filters.minSizeBytes) continue
                if (filters.maxSizeBytes != null && file.sizeBytes > filters.maxSizeBytes) continue
                if (!matchesTypeFilter(file, filters.fileTypes)) continue
                out.add(file)
            }
            offset += batch.size
        }
        return out
    }

    private fun matchesTypeFilter(file: FileEntity, fileTypes: Set<String>): Boolean {
        if (fileTypes.isEmpty() || "all" in fileTypes) return true
        val ext = file.extension.lowercase()
        val mime = file.mimeType.lowercase()
        val isImage = mime.startsWith("image/")
        val isPdf = ext == "pdf" || mime == "application/pdf"
        val isText = ext in setOf("txt", "md", "markdown", "csv", "json", "log", "tsv") || mime.startsWith("text/")
        val isDoc = isPdf || ext == "docx" || isText

        return fileTypes.any { filter ->
            when (filter.lowercase()) {
                "document", "documents" -> isDoc
                "photo", "photos", "image", "images" -> isImage
                "pdf" -> isPdf
                "text" -> isText
                "other" -> !isDoc && !isImage
                else -> ext == filter.lowercase()
            }
        }
    }

    private fun sortCandidates(
        items: List<LocalSearchCandidate>,
        sort: SearchSortOrder,
    ): List<LocalSearchCandidate> {
        return when (sort) {
            SearchSortOrder.RELEVANCE -> items.sortedWith(
                compareByDescending<LocalSearchCandidate> { it.score }
                    .thenByDescending { it.occurrenceCount }
                    .thenBy { it.file.displayName.lowercase() }
                    .thenBy { it.file.fileId },
            )
            SearchSortOrder.NAME -> items.sortedWith(
                compareBy<LocalSearchCandidate> { it.file.displayName.lowercase() }
                    .thenBy { it.file.fileId },
            )
            SearchSortOrder.RECENTLY_MODIFIED -> items.sortedWith(
                compareByDescending<LocalSearchCandidate> { it.file.modifiedAt }
                    .thenBy { it.file.displayName.lowercase() },
            )
            SearchSortOrder.OLDEST -> items.sortedWith(
                compareBy<LocalSearchCandidate> { it.file.modifiedAt }
                    .thenBy { it.file.displayName.lowercase() },
            )
            SearchSortOrder.SIZE -> items.sortedWith(
                compareByDescending<LocalSearchCandidate> { it.file.sizeBytes }
                    .thenBy { it.file.displayName.lowercase() },
            )
        }
    }
}
