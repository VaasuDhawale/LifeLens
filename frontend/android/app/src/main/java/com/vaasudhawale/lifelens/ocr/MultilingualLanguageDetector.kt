package com.vaasudhawale.lifelens.ocr

import com.vaasudhawale.lifelens.search.UnicodeNormalizer

data class LanguageDetectionResult(
    val languageCode: String,
    val script: String,
    val isMixedScript: Boolean,
)

/**
 * Offline Unicode script and language detector.
 * Distinguishes Marathi vs Hindi within Devanagari rather than relying on script alone.
 */
object MultilingualLanguageDetector {
    private val MARATHI_MARKERS = setOf(
        "आणि", "आहे", "आहेत", "मध्ये", "साठी", "किंवा", "मराठी", "नाही", "होते", "करून", "येथे", "गोव्याची",
    )
    private val HINDI_MARKERS = setOf(
        "और", "है", "हैं", "में", "के", "लिए", "का", "की", "नहीं", "था", "गाड़ी", "पेंसिल",
    )

    fun detect(rawText: String, userHint: String? = null): LanguageDetectionResult {
        val text = UnicodeNormalizer.normalizeNfc(rawText).trim()
        if (text.length < 6) {
            return LanguageDetectionResult(userHint ?: "unknown", detectPrimaryScript(text).first, false)
        }

        val (primaryScript, isMixed) = detectPrimaryScript(text)
        if (primaryScript == "devanagari") {
            // Marathi uses 'ळ' (\u0933) which does not occur in standard Hindi.
            if (text.contains('\u0933')) {
                return LanguageDetectionResult("mr", primaryScript, isMixed)
            }
            val words = text.split(Regex("\\s+")).toSet()
            val mrHits = words.count { w -> w in MARATHI_MARKERS }
            val hiHits = words.count { w -> w in HINDI_MARKERS }
            val lang = when {
                mrHits > hiHits -> "mr"
                hiHits > mrHits -> "hi"
                userHint == "mr" || userHint == "hi" -> userHint
                else -> "hi/mr"
            }
            return LanguageDetectionResult(lang, primaryScript, isMixed)
        }

        val lang = when (primaryScript) {
            "latin" -> userHint?.takeIf { it in setOf("en", "es", "fr", "de", "pt", "it") } ?: "en"
            "arabic" -> "ar"
            "cjk" -> "cjk"
            "tamil" -> "ta"
            "bengali" -> "bn"
            "gujarati" -> "gu"
            "telugu" -> "te"
            "kannada" -> "kn"
            "malayalam" -> "ml"
            "gurmukhi" -> "pa"
            else -> "unknown"
        }
        return LanguageDetectionResult(lang, primaryScript, isMixed)
    }

    fun detectPrimaryScript(text: String): Pair<String, Boolean> {
        val counts = linkedMapOf<String, Int>()
        for (ch in text) {
            if (!ch.isLetter()) continue
            val script = when (Character.UnicodeBlock.of(ch)) {
                Character.UnicodeBlock.DEVANAGARI -> "devanagari"
                Character.UnicodeBlock.BASIC_LATIN,
                Character.UnicodeBlock.LATIN_1_SUPPLEMENT,
                Character.UnicodeBlock.LATIN_EXTENDED_A,
                Character.UnicodeBlock.LATIN_EXTENDED_B -> "latin"
                Character.UnicodeBlock.ARABIC -> "arabic"
                Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS -> "cjk"
                Character.UnicodeBlock.TAMIL -> "tamil"
                Character.UnicodeBlock.BENGALI -> "bengali"
                Character.UnicodeBlock.GUJARATI -> "gujarati"
                Character.UnicodeBlock.TELUGU -> "telugu"
                Character.UnicodeBlock.KANNADA -> "kannada"
                Character.UnicodeBlock.MALAYALAM -> "malayalam"
                Character.UnicodeBlock.GURMUKHI -> "gurmukhi"
                else -> "other"
            }
            counts[script] = (counts[script] ?: 0) + 1
        }
        if (counts.isEmpty()) return "unknown" to false
        val total = counts.values.sum().coerceAtLeast(1)
        val sorted = counts.entries.sortedByDescending { it.value }
        val primary = sorted.first().key
        val secondaryRatio = if (sorted.size > 1) sorted[1].value.toDouble() / total.toDouble() else 0.0
        return primary to (secondaryRatio >= 0.15)
    }
}
