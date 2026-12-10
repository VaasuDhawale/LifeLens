package com.vaasudhawale.lifelens.search

import java.text.Normalizer
import java.util.Locale

object UnicodeNormalizer {
    fun normalizeNfc(text: String): String {
        if (text.isEmpty()) return ""
        return Normalizer.normalize(text, Normalizer.Form.NFC)
    }

    fun normalizeQuery(raw: String, maxLength: Int = 500): String {
        val trimmed = raw.trim().take(maxLength)
        if (trimmed.isEmpty()) return ""
        val nfc = normalizeNfc(trimmed)
        return nfc.replace(Regex("\\s+"), " ").trim()
    }

    fun caseFold(text: String): String = normalizeNfc(text).lowercase(Locale.ROOT)
}
