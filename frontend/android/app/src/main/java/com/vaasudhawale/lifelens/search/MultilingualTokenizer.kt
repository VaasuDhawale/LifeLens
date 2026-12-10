package com.vaasudhawale.lifelens.search

/**
 * Unicode-aware lexical tokenizer preserving accents, Devanagari vowel signs/conjuncts,
 * technical identifiers (C++, COVID-19), and overlapping bigrams for unspaced Han/Kana scripts.
 */
object MultilingualTokenizer {
    private val UNSPACED_CHAR = Regex("[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}]")
    private val UNSPACED_RUN = Regex("[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}]+")
    private val WORD_CHAR = Regex("[\\p{L}\\p{M}\\p{N}]")

    // Preserves technical tokens like c++, c#, covid-19 while splitting snake_case and file.ext cleanly.
    private val TOKEN_REGEX = Regex(
        "[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}]+|" +
            "(?:[\\p{L}\\p{M}\\p{N}]+(?:[+#-][\\p{L}\\p{M}\\p{N}+#]+)*)|" +
            "(?:[\\p{L}\\p{M}\\p{N}]+\\+{1,2})",
    )

    fun isWordChar(ch: Char): Boolean = WORD_CHAR.matches(ch.toString())

    fun isUnspacedChar(ch: Char): Boolean = UNSPACED_CHAR.matches(ch.toString())

    fun tokenize(text: String): List<String> {
        val normalized = UnicodeNormalizer.caseFold(text)
        if (normalized.isEmpty()) return emptyList()
        val tokens = mutableListOf<String>()
        for (match in TOKEN_REGEX.findAll(normalized)) {
            val token = match.value
            if (token.length > 1 && UNSPACED_RUN.matches(token)) {
                for (i in 0 until token.length - 1) {
                    tokens.add(token.substring(i, i + 2))
                }
            } else {
                tokens.add(token)
            }
        }
        return tokens
    }

    fun termFrequencies(text: String): Map<String, Int> {
        val counts = linkedMapOf<String, Int>()
        for (tok in tokenize(text)) {
            counts[tok] = (counts[tok] ?: 0) + 1
        }
        return counts
    }
}
