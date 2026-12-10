package com.vaasudhawale.lifelens.federated

import com.vaasudhawale.lifelens.search.LocalSearchMode
import com.vaasudhawale.lifelens.search.SearchSortOrder

/**
 * Mode-aware federated ranker using Reciprocal Rank Fusion (RRF) across
 * incompatible per-provider scoring spaces (never sums raw phone/laptop/BM25/CLIP scores).
 */
object FederatedRankingService {
    private const val RRF_K = 60.0

    fun isEligibleForMode(candidate: FederatedSearchResult, mode: LocalSearchMode): Boolean {
        return when (mode) {
            LocalSearchMode.EXACT -> candidate.filenameMatch || candidate.phraseMatch
            LocalSearchMode.KEYWORD ->
                candidate.occurrenceCount > 0 ||
                    candidate.matchedKeywords.isNotEmpty() ||
                    candidate.filenameMatch ||
                    candidate.matchSources.any { it.equals("keyword", true) || it.equals("exact", true) }
            LocalSearchMode.SEMANTIC ->
                candidate.semanticSimilarity != null ||
                    candidate.matchSources.any { it.equals("semantic", true) } ||
                    (candidate.providerIdentity == ProviderIdentity.LAPTOP_REMOTE && candidate.rawProviderScore > 0.0)
            LocalSearchMode.VISUAL ->
                candidate.visualSimilarity != null ||
                    candidate.matchSources.any { it.equals("visual", true) } ||
                    (candidate.providerIdentity == ProviderIdentity.LAPTOP_REMOTE &&
                        candidate.fileType.equals("image", true) &&
                        candidate.rawProviderScore > 0.0)
            LocalSearchMode.HYBRID ->
                candidate.rawProviderScore > 0.0 ||
                    candidate.occurrenceCount > 0 ||
                    candidate.semanticSimilarity != null ||
                    candidate.visualSimilarity != null
        }
    }

    /**
     * Ranks candidates within each provider independently, applies mode eligibility,
     * and fuses via RRF with balanced weights so no single device dominates automatically.
     */
    fun fuseAndRank(
        candidatesByProvider: Map<ProviderIdentity, List<FederatedSearchResult>>,
        mode: LocalSearchMode,
        sort: SearchSortOrder = SearchSortOrder.RELEVANCE,
    ): List<FederatedSearchResult> {
        val eligiblePerProvider = LinkedHashMap<ProviderIdentity, List<FederatedSearchResult>>()
        for ((provider, items) in candidatesByProvider) {
            val filtered = items
                .filter { isEligibleForMode(it, mode) }
                .sortedWith(
                    compareByDescending<FederatedSearchResult> { it.rawProviderScore }
                        .thenBy { it.fileName.lowercase() }
                        .thenBy { it.compositeId },
                )
            if (filtered.isNotEmpty()) {
                eligiblePerProvider[provider] = filtered
            }
        }
        if (eligiblePerProvider.isEmpty()) return emptyList()

        val fusedMap = LinkedHashMap<String, FederatedSearchResult>()
        val rrfScores = HashMap<String, Double>()

        for ((_, list) in eligiblePerProvider) {
            list.forEachIndexed { idx, item ->
                val rank = idx + 1
                val contribution = 1.0 / (RRF_K + rank.toDouble())
                val current = rrfScores[item.compositeId] ?: 0.0
                rrfScores[item.compositeId] = current + contribution
                val existing = fusedMap[item.compositeId]
                if (existing == null || item.rawProviderScore > existing.rawProviderScore) {
                    fusedMap[item.compositeId] = item.copy(providerRank = rank)
                }
            }
        }

        val ranked = fusedMap.values.map { item ->
            val rrf = rrfScores[item.compositeId] ?: 0.0
            item.copy(fusedScore = rrf)
        }

        return when (sort) {
            SearchSortOrder.NAME -> ranked.sortedWith(compareBy<FederatedSearchResult> { it.fileName.lowercase() }.thenBy { it.compositeId })
            SearchSortOrder.RECENTLY_MODIFIED -> ranked.sortedWith(
                compareByDescending<FederatedSearchResult> { it.modifiedAt ?: 0L }
                    .thenByDescending { it.fusedScore }
                    .thenBy { it.compositeId },
            )
            SearchSortOrder.OLDEST -> ranked.sortedWith(
                compareBy<FederatedSearchResult> { it.modifiedAt ?: Long.MAX_VALUE }
                    .thenByDescending { it.fusedScore }
                    .thenBy { it.compositeId },
            )
            SearchSortOrder.SIZE -> ranked.sortedWith(
                compareByDescending<FederatedSearchResult> { it.fileSize ?: 0L }
                    .thenByDescending { it.fusedScore }
                    .thenBy { it.compositeId },
            )
            SearchSortOrder.RELEVANCE -> ranked.sortedWith(
                compareByDescending<FederatedSearchResult> { it.fusedScore }
                    .thenByDescending { it.rawProviderScore }
                    .thenBy { it.fileName.lowercase() }
                    .thenBy { it.compositeId },
            )
        }
    }
}
