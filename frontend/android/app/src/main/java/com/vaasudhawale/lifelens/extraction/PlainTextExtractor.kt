package com.vaasudhawale.lifelens.extraction

import android.content.Context
import android.net.Uri
import com.vaasudhawale.lifelens.search.UnicodeNormalizer
import java.nio.charset.Charset
import java.util.concurrent.atomic.AtomicBoolean

object PlainTextExtractor {
    private const val MAX_TEXT_BYTES = 8 * 1024 * 1024
    private val SCRIPT_STYLE_REGEX = Regex("""(?is)<(script|style)[^>]*>.*?</\1>""")
    private val HTML_TAG_REGEX = Regex("""<[^>]+>""")

    fun extract(
        context: Context,
        uri: Uri,
        fileId: String,
        contentId: String?,
        extension: String,
        cancellation: AtomicBoolean = AtomicBoolean(false),
    ): DocumentExtractionResult {
        val ext = extension.lowercase()
        val stream = context.contentResolver.openInputStream(uri)
            ?: return DocumentExtractionResult(
                fileId, contentId, ext, "stream_text", ExtractionProcessStatus.FAILED,
                emptyList(), 0, 0, error = "Cannot open text stream.",
            )

        return try {
            val bytes = stream.use { it.readBytes() }
            if (cancellation.get()) {
                return DocumentExtractionResult(
                    fileId, contentId, ext, "stream_text", ExtractionProcessStatus.CANCELLED,
                    emptyList(), 0, 0,
                )
            }
            val truncated = bytes.size > MAX_TEXT_BYTES
            val slice = if (truncated) bytes.copyOf(MAX_TEXT_BYTES) else bytes
            val decoded = decodeUnicode(slice)
            val cleaned = if (ext == "html" || ext == "htm") {
                decoded.replace(SCRIPT_STYLE_REGEX, " ").replace(HTML_TAG_REGEX, " ")
            } else {
                decoded
            }
            val norm = UnicodeNormalizer.normalizeNfc(cleaned).trim()
            DocumentExtractionResult(
                fileId = fileId,
                contentId = contentId,
                format = ext.ifBlank { "txt" },
                extractionMethod = "stream_text",
                status = if (truncated) ExtractionProcessStatus.PARTIALLY_EXTRACTED else ExtractionProcessStatus.COMPLETED,
                sections = listOf(
                    ExtractedSection(
                        index = 1,
                        referenceLabel = "Document",
                        rawText = norm,
                        normalizedText = UnicodeNormalizer.normalizeQuery(norm, 40_000),
                    ),
                ),
                totalSections = 1,
                extractedSections = 1,
                warnings = if (truncated) listOf("Truncated at ${MAX_TEXT_BYTES / (1024 * 1024)} MB.") else emptyList(),
            )
        } catch (exc: Exception) {
            DocumentExtractionResult(
                fileId, contentId, ext, "stream_text", ExtractionProcessStatus.FAILED,
                emptyList(), 0, 0, error = exc.message ?: "Text extraction failed.",
            )
        }
    }

    private fun decodeUnicode(bytes: ByteArray): String {
        return when {
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
                String(bytes, 2, bytes.size - 2, Charset.forName("UTF-16LE"))
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
                String(bytes, 2, bytes.size - 2, Charset.forName("UTF-16BE"))
            bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() ->
                String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            else -> String(bytes, Charsets.UTF_8)
        }
    }
}
