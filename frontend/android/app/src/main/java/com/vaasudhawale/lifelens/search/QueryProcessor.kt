package com.vaasudhawale.lifelens.search

enum class LocalSearchMode(val wireName: String) {
    EXACT("exact"),
    KEYWORD("keyword"),
    SEMANTIC("semantic"),
    HYBRID("hybrid"),
    VISUAL("visual");

    companion object {
        fun fromWireName(value: String?): LocalSearchMode? =
            entries.firstOrNull { it.wireName == value?.lowercase() }
    }
}

enum class SearchSortOrder(val wireName: String) {
    RELEVANCE("relevance"),
    NAME("name"),
    RECENTLY_MODIFIED("recent"),
    OLDEST("oldest"),
    SIZE("size");

    companion object {
        fun fromWireName(value: String?): SearchSortOrder =
            entries.firstOrNull { it.wireName == value?.lowercase() } ?: RELEVANCE
    }
}

data class ProcessedQuery(
    val rawQuery: String,
    val normalizedQuery: String,
    val terms: List<String>,
    val uniqueTerms: Set<String>,
)

object QueryProcessor {
    const val MAX_QUERY_LENGTH = 500
    const val MAX_QUERY_TERMS = 32

    fun process(rawQuery: String): ProcessedQuery {
        val normalized = UnicodeNormalizer.normalizeQuery(rawQuery, MAX_QUERY_LENGTH)
        if (normalized.isEmpty()) {
            return ProcessedQuery(rawQuery, "", emptyList(), emptySet())
        }
        val tokens = MultilingualTokenizer.tokenize(normalized).take(MAX_QUERY_TERMS)
        return ProcessedQuery(
            rawQuery = rawQuery,
            normalizedQuery = normalized,
            terms = tokens,
            uniqueTerms = tokens.toSet(),
        )
    }
}
