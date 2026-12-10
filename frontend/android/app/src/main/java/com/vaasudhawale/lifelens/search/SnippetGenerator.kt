package com.vaasudhawale.lifelens.search

data class SnippetHighlight(
    val start: Int,
    val end: Int,
)

data class GeneratedSnippet(
    val text: String,
    val highlights: List<SnippetHighlight>,
)

object SnippetGenerator {
    private const val MAX_SNIPPET_CHARS = 220
    private const val CONTEXT_BEFORE = 70

    fun generate(content: String, matchPositions: List<IntRange>): GeneratedSnippet? {
        if (content.isBlank()) return null
        val first = matchPositions.minByOrNull { it.first }
        val start = if (first != null) (first.first - CONTEXT_BEFORE).coerceAtLeast(0) else 0
        val end = (start + MAX_SNIPPET_CHARS).coerceAtMost(content.length)
        val prefix = if (start > 0) "…" else ""
        val suffix = if (end < content.length) "…" else ""
        val excerpt = content.substring(start, end).trim()
        if (excerpt.isEmpty()) return null

        val trimLead = content.substring(start, end).indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
        val baseOffset = start + trimLead
        val highlights = matchPositions.mapNotNull { range ->
            val relStart = range.first - baseOffset + prefix.length
            val relEnd = range.last + 1 - baseOffset + prefix.length
            if (relEnd > prefix.length && relStart < prefix.length + excerpt.length) {
                SnippetHighlight(
                    start = relStart.coerceAtLeast(prefix.length),
                    end = relEnd.coerceAtMost(prefix.length + excerpt.length),
                )
            } else {
                null
            }
        }
        return GeneratedSnippet(text = "$prefix$excerpt$suffix", highlights = highlights)
    }
}
