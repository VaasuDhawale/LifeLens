package com.vaasudhawale.lifelens.search

import com.vaasudhawale.lifelens.database.FileEntity
import com.vaasudhawale.lifelens.database.LifeLensDatabase
import java.util.concurrent.atomic.AtomicBoolean

object ExactSearchEngine {

    fun buildLiteralPattern(query: String, caseSensitive: Boolean = false): Regex {
        val parts = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val escaped = parts.joinToString("\\s+") { Regex.escape(it) }
        val first = query.first()
        val last = query.last()
        val leftBoundary = MultilingualTokenizer.isWordChar(first) && !MultilingualTokenizer.isUnspacedChar(first)
        val rightBoundary = MultilingualTokenizer.isWordChar(last) && !MultilingualTokenizer.isUnspacedChar(last)
        val prefix = if (leftBoundary) "(?<![\\p{L}\\p{M}\\p{N}])" else ""
        val suffix = if (rightBoundary) "(?![\\p{L}\\p{M}\\p{N}])" else ""
        val options = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
        return Regex("$prefix$escaped$suffix", options)
    }

    fun search(
        db: LifeLensDatabase,
        processed: ProcessedQuery,
        candidateFiles: List<FileEntity>,
        caseSensitive: Boolean = false,
        cancellation: AtomicBoolean = AtomicBoolean(false),
    ): List<LocalSearchCandidate> {
        if (processed.normalizedQuery.isEmpty()) return emptyList()
        val pattern = buildLiteralPattern(processed.normalizedQuery, caseSensitive)

        // Narrow candidates using lexical postings when query has >= 1 token
        val candidatePool = if (processed.uniqueTerms.isNotEmpty()) {
            val postings = db.lexicalDao().getPostingsForTerms(processed.uniqueTerms.toList())
            val matchingIds = postings.groupBy { it.fileId }
                .filterValues { list -> list.map { it.term }.toSet().containsAll(processed.uniqueTerms) }
                .keys
            if (matchingIds.isNotEmpty()) {
                candidateFiles.filter { it.fileId in matchingIds }
            } else {
                // Fallback scan for punctuation-heavy identifiers not split identically
                candidateFiles
            }
        } else {
            candidateFiles
        }

        val results = mutableListOf<LocalSearchCandidate>()
        for (file in candidatePool) {
            if (cancellation.get()) break
            val filenameNfc = UnicodeNormalizer.normalizeNfc(file.displayName)
            val filenameHits = pattern.findAll(filenameNfc).toList()

            val chunks = file.contentId?.let { db.chunkDao().listByContentId(it) }.orEmpty()
            var contentHitsCount = 0
            var bestSnippet: GeneratedSnippet? = null
            for (chunk in chunks) {
                val textNfc = UnicodeNormalizer.normalizeNfc(chunk.unicodeText)
                val hits = pattern.findAll(textNfc).toList()
                if (hits.isNotEmpty()) {
                    contentHitsCount += hits.size
                    if (bestSnippet == null) {
                        bestSnippet = SnippetGenerator.generate(textNfc, hits.map { it.range })
                    }
                }
            }

            if (filenameHits.isEmpty() && contentHitsCount == 0) continue

            val totalOccurrences = filenameHits.size + contentHitsCount
            val exactWholeFilename = filenameNfc.equals(processed.normalizedQuery, ignoreCase = !caseSensitive)
            val score = when {
                exactWholeFilename -> 1.0
                filenameHits.isNotEmpty() && contentHitsCount > 0 -> 0.96
                filenameHits.isNotEmpty() -> 0.92
                else -> (0.82 + 0.08 * (totalOccurrences.coerceAtMost(5) / 5.0)).coerceAtMost(0.90)
            }

            results.add(
                LocalSearchCandidate(
                    file = file,
                    score = score,
                    matchedKeywords = processed.uniqueTerms.toList().sorted(),
                    filenameMatch = filenameHits.isNotEmpty(),
                    contentMatch = contentHitsCount > 0,
                    phraseMatch = true,
                    occurrenceCount = totalOccurrences,
                    snippet = bestSnippet?.text,
                    snippetHighlights = bestSnippet?.highlights.orEmpty(),
                ),
            )
        }
        return results
    }
}
