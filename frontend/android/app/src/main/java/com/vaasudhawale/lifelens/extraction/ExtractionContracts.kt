package com.vaasudhawale.lifelens.extraction

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

enum class ExtractionProcessStatus(val wireName: String) {
    NOT_PROCESSED("NOT_PROCESSED"),
    QUEUED("QUEUED"),
    EXTRACTING("EXTRACTING"),
    OCR_REQUIRED("OCR_REQUIRED"),
    OCR_PROCESSING("OCR_PROCESSING"),
    PARTIALLY_EXTRACTED("PARTIALLY_EXTRACTED"),
    COMPLETED("COMPLETED"),
    PASSWORD_REQUIRED("PASSWORD_REQUIRED"),
    UNSUPPORTED("UNSUPPORTED"),
    FAILED("FAILED"),
    CANCELLED("CANCELLED"),
    PERMISSION_REVOKED("PERMISSION_REVOKED");
}

data class ExtractedSection(
    val index: Int,
    val referenceLabel: String,
    val rawText: String,
    val normalizedText: String,
    val needsOcr: Boolean = false,
    val languageHint: String? = null,
    val ocrEngine: String? = null,
    val confidence: Float? = null,
)

data class DocumentExtractionResult(
    val fileId: String,
    val contentId: String?,
    val format: String,
    val extractionMethod: String,
    val status: ExtractionProcessStatus,
    val sections: List<ExtractedSection>,
    val totalSections: Int,
    val extractedSections: Int,
    val ocrRequiredSections: List<Int> = emptyList(),
    val detectedLanguage: String? = null,
    val warnings: List<String> = emptyList(),
    val error: String? = null,
    val processingVersion: Int = 2,
) {
    fun fullText(): String = sections.mapNotNull { s ->
        s.rawText.trim().takeIf { it.isNotEmpty() }
    }.joinToString("\n\n")
}

/**
 * Hardened streaming ZIP + XML reader for OOXML (DOCX, PPTX, XLSX).
 * Enforces entry count, uncompressed size (ZIP bomb), path traversal, and XXE guards.
 */
object SafeOoxmlReader {
    const val MAX_ZIP_ENTRIES = 2_000
    const val MAX_UNCOMPRESSED_BYTES = 80L * 1024L * 1024L
    const val MAX_ENTRY_BYTES = 16L * 1024L * 1024L

    fun readEntries(
        input: InputStream,
        entryFilter: (String) -> Boolean,
    ): Map<String, ByteArray> {
        val entries = linkedMapOf<String, ByteArray>()
        var entryCount = 0
        var totalBytes = 0L

        ZipInputStream(input).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                entryCount++
                if (entryCount > MAX_ZIP_ENTRIES) {
                    throw IllegalStateException("Archive exceeds maximum entry limit ($MAX_ZIP_ENTRIES).")
                }
                if (entry.isDirectory) continue
                val name = entry.name.replace('\\', '/')
                if (name.startsWith("/") || name.contains("..")) {
                    throw SecurityException("Unsafe archive path: $name")
                }
                if (!entryFilter(name)) continue

                val baos = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var entryBytes = 0L
                while (true) {
                    val r = zis.read(buf)
                    if (r <= 0) break
                    entryBytes += r
                    totalBytes += r
                    if (entryBytes > MAX_ENTRY_BYTES || totalBytes > MAX_UNCOMPRESSED_BYTES) {
                        throw IllegalStateException("Archive exceeds safe decompression limit (ZIP bomb guard).")
                    }
                    baos.write(buf, 0, r)
                }
                entries[name] = baos.toByteArray()
            }
        }
        return entries
    }

    fun newSafeXmlParser(bytes: ByteArray): XmlPullParser {
        val factory = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        return factory.newPullParser().apply {
            setInput(ByteArrayInputStream(bytes), "UTF-8")
        }
    }
}
