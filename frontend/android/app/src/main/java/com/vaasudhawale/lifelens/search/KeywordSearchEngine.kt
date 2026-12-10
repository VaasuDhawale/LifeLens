package com.vaasudhawale.lifelens.search

import com.vaasudhawale.lifelens.database.FileEntity
import com.vaasudhawale.lifelens.database.LexicalPostingEntity
import com.vaasudhawale.lifelens.database.LifeLensDatabase
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.ln

object KeywordSearchEngine {
    private const val BM25_K1 = 1.2
    private const val BM25_B = 0.75
    private const val FILENAME_WEIGHT = 2.5

    fun search(
        db: LifeLensDatabase,
        processed: ProcessedQuery,
        candidateFilesById: Map<String, FileEntity>,
        threshold: Double,
        cancellation: AtomicBoolean = AtomicBoolean(false),
    ): List<LocalSearchCandidate> {
        val terms = processed.uniqueTerms.toList()
        if (terms.isEmpty() || candidateFilesById.isEmpty()) return emptyList()

        val postings = db.lexicalDao().getPostingsForTerms(terms)
        if (postings.isEmpty()) return emptyList()

        val totalDocs = db.lexicalDao().countIndexedDocs().coerceAtLeast(1)
        val avgDocLen = (db.lexicalDao().averageDocLength() ?: 10.0).coerceAtLeast(1.0)
        val docStats = db.lexicalDao().listAllDocStats().associateBy { it.fileId }
        val dfMap = db.lexicalDao().getDocFrequencies(terms).associate { it.term to it.df }

        val byFile = postings.groupBy { it.fileId }
        val phrasePattern = if (processed.terms.size > 1) {
            ExactSearchEngine.buildLiteralPattern(processed.normalizedQuery, caseSensitive = false)
        } else {
            null
        }

        val rawScored = mutableListOf<Pair<Double, LocalSearchCandidate>>()
        for ((fileId, filePostings) in byFile) {
            if (cancellation.get()) break
            val file = candidateFilesById[fileId] ?: continue
            val docLen = (docStats[fileId]?.totalLength ?: 10).toDouble()

            var bm25 = 0.0
            var filenameMatch = false
            var contentMatch = false
            var occurrenceCount = 0
            val matched = mutableSetOf<String>()

            for (p: LexicalPostingEntity in filePostings) {
                matched.add(p.term)
                if (p.filenameTf > 0) filenameMatch = true
                if (p.contentTf > 0) contentMatch = true
                occurrenceCount += p.totalTf

                val df = (dfMap[p.term] ?: 1).coerceAtLeast(1)
                val idf = ln(1.0 + (totalDocs - df + 0.5) / (df + 0.5))
                val weightedTf = FILENAME_WEIGHT * p.filenameTf + p.contentTf.toDouble()
                val denom = weightedTf + BM25_K1 * (1.0 - BM25_B + BM25_B * (docLen / avgDocLen))
                bm25 += idf * (weightedTf * (BM25_K1 + 1.0)) / denom.coerceAtLeast(1e-6)
            }

            if (matched.isEmpty()) continue
            val coverage = matched.size.toDouble() / terms.size.toDouble()

            var phraseMatch = false
            var snippet: GeneratedSnippet? = null
            val chunks = file.contentId?.let { db.chunkDao().listByContentId(it) }.orEmpty()
            for (chunk in chunks) {
                val textNfc = UnicodeNormalizer.normalizeNfc(chunk.unicodeText)
                if (phrasePattern != null && phrasePattern.containsMatchIn(textNfc)) {
                    phraseMatch = true
                }
                if (snippet == null && contentMatch) {
                    val termPatterns = matched.map { ExactSearchEngine.buildLiteralPattern(it) }
                    val ranges = termPatterns.flatMap { pat -> pat.findAll(textNfc).map { it.range }.toList() }
                    if (ranges.isNotEmpty()) {
                        snippet = SnippetGenerator.generate(textNfc, ranges)
                    }
                }
            }
            if (!phraseMatch && phrasePattern != null) {
                phraseMatch = phrasePattern.containsMatchIn(UnicodeNormalizer.normalizeNfc(file.displayName))
            }

            // Normalized lexical relevance score (0..1) combining coverage, saturating BM25, filename & phrase evidence.
            val bm25Norm = bm25 / (bm25 + 2.2)
            val relevance = (
                0.55 * coverage +
                    0.30 * bm25Norm +
                    (if (filenameMatch) 0.08 else 0.0) +
                    (if (phraseMatch) 0.07 else 0.0)
                ).coerceIn(0.0, 1.0)

            if (relevance < threshold) continue

            rawScored.add(
                bm25 to LocalSearchCandidate(
                    file = file,
                    score = relevance,
                    matchedKeywords = matched.sorted(),
                    filenameMatch = filenameMatch,
                    contentMatch = contentMatch,
                    phraseMatch = phraseMatch,
                    occurrenceCount = occurrenceCount,
                    snippet = snippet?.text,
                    snippetHighlights = snippet?.highlights.orEmpty(),
                ),
            )
        }

        return rawScored
            .sortedWith(
                compareByDescending<Pair<Double, LocalSearchCandidate>> { it.second.phraseMatch }
                    .thenByDescending { it.second.matchedKeywords.size }
                    .thenByDescending { it.first }
                    .thenBy { it.second.file.displayName.lowercase() }
                    .thenBy { it.second.file.fileId },
            )
            .map { it.second }
    }
}
