package com.vaasudhawale.lifelens.extraction

import android.content.Context
import android.net.Uri
import com.vaasudhawale.lifelens.search.UnicodeNormalizer
import org.xmlpull.v1.XmlPullParser
import java.util.concurrent.atomic.AtomicBoolean

object DocxExtractor {
    fun extract(
        context: Context,
        uri: Uri,
        fileId: String,
        contentId: String?,
        cancellation: AtomicBoolean = AtomicBoolean(false),
    ): DocumentExtractionResult {
        val stream = context.contentResolver.openInputStream(uri)
            ?: return failResult(fileId, contentId, "docx", "Cannot open DOCX stream.")
        return try {
            val entries = stream.use {
                SafeOoxmlReader.readEntries(it) { name ->
                    name == "word/document.xml" ||
                        (name.startsWith("word/header") && name.endsWith(".xml")) ||
                        (name.startsWith("word/footer") && name.endsWith(".xml"))
                }
            }
            if (cancellation.get()) return cancelledResult(fileId, contentId, "docx")
            val docBytes = entries["word/document.xml"]
                ?: return failResult(fileId, contentId, "docx", "Missing word/document.xml")

            val parts = mutableListOf<String>()
            entries.keys.filter { it.startsWith("word/header") }.sorted().forEach { k ->
                parseWordText(entries[k]!!).takeIf { it.isNotBlank() }?.let { parts.add(it) }
            }
            parts.add(parseWordText(docBytes))
            entries.keys.filter { it.startsWith("word/footer") }.sorted().forEach { k ->
                parseWordText(entries[k]!!).takeIf { it.isNotBlank() }?.let { parts.add(it) }
            }

            val raw = UnicodeNormalizer.normalizeNfc(parts.filter { it.isNotBlank() }.joinToString("\n\n")).trim()
            val section = ExtractedSection(
                index = 1,
                referenceLabel = "Document",
                rawText = raw,
                normalizedText = UnicodeNormalizer.normalizeQuery(raw, 40_000),
                needsOcr = false,
            )
            DocumentExtractionResult(
                fileId = fileId,
                contentId = contentId,
                format = "docx",
                extractionMethod = "ooxml_streaming",
                status = ExtractionProcessStatus.COMPLETED,
                sections = listOf(section),
                totalSections = 1,
                extractedSections = 1,
            )
        } catch (exc: Exception) {
            failResult(fileId, contentId, "docx", exc.message ?: "DOCX extraction failed.")
        }
    }

    private fun parseWordText(bytes: ByteArray): String {
        val parser = SafeOoxmlReader.newSafeXmlParser(bytes)
        val out = StringBuilder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "t" -> out.append(parser.nextText())
                        "tab" -> out.append('\t')
                        "br" -> out.append('\n')
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "p" || parser.name == "tr") {
                        out.append('\n')
                    }
                }
            }
            event = parser.next()
        }
        return out.toString().trim()
    }
}

object PptxExtractor {
    private val SLIDE_REGEX = Regex("""^ppt/slides/slide(\d+)\.xml$""")
    private val NOTES_REGEX = Regex("""^ppt/notesSlides/notesSlide(\d+)\.xml$""")

    fun extract(
        context: Context,
        uri: Uri,
        fileId: String,
        contentId: String?,
        cancellation: AtomicBoolean = AtomicBoolean(false),
    ): DocumentExtractionResult {
        val stream = context.contentResolver.openInputStream(uri)
            ?: return failResult(fileId, contentId, "pptx", "Cannot open PPTX stream.")
        return try {
            val entries = stream.use {
                SafeOoxmlReader.readEntries(it) { name ->
                    SLIDE_REGEX.matches(name) || NOTES_REGEX.matches(name)
                }
            }
            val slideNums = entries.keys.mapNotNull { SLIDE_REGEX.matchEntire(it)?.groupValues?.get(1)?.toIntOrNull() }.sorted()
            val sections = ArrayList<ExtractedSection>(slideNums.size)
            for (num in slideNums) {
                if (cancellation.get()) return cancelledResult(fileId, contentId, "pptx")
                val slideXml = entries["ppt/slides/slide$num.xml"] ?: continue
                val notesXml = entries["ppt/notesSlides/notesSlide$num.xml"]
                val slideText = parseDrawingText(slideXml)
                val notesText = notesXml?.let { parseDrawingText(it) }?.takeIf { it.isNotBlank() }
                val combined = buildString {
                    append(slideText)
                    if (notesText != null) {
                        if (isNotEmpty()) append("\n")
                        append("[Notes] ").append(notesText)
                    }
                }.trim()
                val norm = UnicodeNormalizer.normalizeNfc(combined)
                sections.add(
                    ExtractedSection(
                        index = num,
                        referenceLabel = "Slide $num",
                        rawText = norm,
                        normalizedText = UnicodeNormalizer.normalizeQuery(norm, 20_000),
                    ),
                )
            }
            DocumentExtractionResult(
                fileId = fileId,
                contentId = contentId,
                format = "pptx",
                extractionMethod = "ooxml_streaming",
                status = ExtractionProcessStatus.COMPLETED,
                sections = sections,
                totalSections = sections.size,
                extractedSections = sections.size,
            )
        } catch (exc: Exception) {
            failResult(fileId, contentId, "pptx", exc.message ?: "PPTX extraction failed.")
        }
    }

    private fun parseDrawingText(bytes: ByteArray): String {
        val parser = SafeOoxmlReader.newSafeXmlParser(bytes)
        val out = StringBuilder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> if (parser.name == "t") out.append(parser.nextText())
                XmlPullParser.END_TAG -> if (parser.name == "p") out.append('\n')
            }
            event = parser.next()
        }
        return out.toString().trim()
    }
}

object XlsxExtractor {
    private const val MAX_CELLS_PER_SHEET = 50_000
    private val SHEET_REGEX = Regex("""^xl/worksheets/sheet(\d+)\.xml$""")

    fun extract(
        context: Context,
        uri: Uri,
        fileId: String,
        contentId: String?,
        cancellation: AtomicBoolean = AtomicBoolean(false),
    ): DocumentExtractionResult {
        val stream = context.contentResolver.openInputStream(uri)
            ?: return failResult(fileId, contentId, "xlsx", "Cannot open XLSX stream.")
        return try {
            val entries = stream.use {
                SafeOoxmlReader.readEntries(it) { name ->
                    name == "xl/sharedStrings.xml" || name == "xl/workbook.xml" || SHEET_REGEX.matches(name)
                }
            }
            val sharedStrings = entries["xl/sharedStrings.xml"]?.let { parseSharedStrings(it) }.orEmpty()
            val sheetNames = entries["xl/workbook.xml"]?.let { parseSheetNames(it) }.orEmpty()
            val sheetNums = entries.keys.mapNotNull { SHEET_REGEX.matchEntire(it)?.groupValues?.get(1)?.toIntOrNull() }.sorted()

            val sections = ArrayList<ExtractedSection>(sheetNums.size)
            val warnings = mutableListOf<String>()
            for ((idx, num) in sheetNums.withIndex()) {
                if (cancellation.get()) return cancelledResult(fileId, contentId, "xlsx")
                val bytes = entries["xl/worksheets/sheet$num.xml"] ?: continue
                val label = sheetNames.getOrNull(idx) ?: "Sheet$num"
                val (text, truncated) = parseWorksheet(bytes, sharedStrings, MAX_CELLS_PER_SHEET)
                if (truncated) warnings.add("Worksheet '$label' truncated at $MAX_CELLS_PER_SHEET cells.")
                val norm = UnicodeNormalizer.normalizeNfc(text)
                sections.add(
                    ExtractedSection(
                        index = num,
                        referenceLabel = label,
                        rawText = norm,
                        normalizedText = UnicodeNormalizer.normalizeQuery(norm, 30_000),
                    ),
                )
            }
            DocumentExtractionResult(
                fileId = fileId,
                contentId = contentId,
                format = "xlsx",
                extractionMethod = "ooxml_streaming",
                status = if (warnings.isEmpty()) ExtractionProcessStatus.COMPLETED else ExtractionProcessStatus.PARTIALLY_EXTRACTED,
                sections = sections,
                totalSections = sections.size,
                extractedSections = sections.size,
                warnings = warnings,
            )
        } catch (exc: Exception) {
            failResult(fileId, contentId, "xlsx", exc.message ?: "XLSX extraction failed.")
        }
    }

    private fun parseSharedStrings(bytes: ByteArray): List<String> {
        val parser = SafeOoxmlReader.newSafeXmlParser(bytes)
        val strings = mutableListOf<String>()
        var current: StringBuilder? = null
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "si" -> current = StringBuilder()
                    "t" -> current?.append(parser.nextText())
                }
                XmlPullParser.END_TAG -> if (parser.name == "si") {
                    strings.add(current?.toString().orEmpty())
                    current = null
                }
            }
            event = parser.next()
        }
        return strings
    }

    private fun parseSheetNames(bytes: ByteArray): List<String> {
        val parser = SafeOoxmlReader.newSafeXmlParser(bytes)
        val names = mutableListOf<String>()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name == "sheet") {
                parser.getAttributeValue(null, "name")?.let { names.add(it) }
            }
            event = parser.next()
        }
        return names
    }

    private fun parseWorksheet(bytes: ByteArray, sharedStrings: List<String>, maxCells: Int): Pair<String, Boolean> {
        val parser = SafeOoxmlReader.newSafeXmlParser(bytes)
        val out = StringBuilder()
        var cellCount = 0
        var truncated = false
        var cellRef = ""
        var cellType = ""
        var cellValue = ""
        var cellFormula = ""

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "c" -> {
                        cellCount++
                        if (cellCount > maxCells) {
                            truncated = true
                            break
                        }
                        cellRef = parser.getAttributeValue(null, "r").orEmpty()
                        cellType = parser.getAttributeValue(null, "t").orEmpty()
                        cellValue = ""
                        cellFormula = ""
                    }
                    "v" -> cellValue = parser.nextText()
                    "f" -> cellFormula = parser.nextText()
                    "t" -> if (cellType == "inlineStr") cellValue += parser.nextText()
                }
                XmlPullParser.END_TAG -> when (parser.name) {
                    "c" -> {
                        val resolved = when (cellType) {
                            "s" -> cellValue.toIntOrNull()?.let { sharedStrings.getOrNull(it) }.orEmpty()
                            "b" -> if (cellValue == "1") "TRUE" else "FALSE"
                            else -> cellValue
                        }
                        if (resolved.isNotBlank() || cellFormula.isNotBlank()) {
                            if (cellRef.isNotEmpty()) out.append(cellRef).append(": ")
                            if (resolved.isNotBlank()) out.append(resolved)
                            if (cellFormula.isNotBlank()) out.append(" [=").append(cellFormula).append("]")
                            out.append("  ")
                        }
                    }
                    "row" -> out.append('\n')
                }
            }
            if (truncated) break
            event = parser.next()
        }
        return out.toString().trim() to truncated
    }
}

private fun failResult(fileId: String, contentId: String?, format: String, err: String) =
    DocumentExtractionResult(
        fileId = fileId,
        contentId = contentId,
        format = format,
        extractionMethod = "ooxml_streaming",
        status = ExtractionProcessStatus.FAILED,
        sections = emptyList(),
        totalSections = 0,
        extractedSections = 0,
        error = err,
    )

private fun cancelledResult(fileId: String, contentId: String?, format: String) =
    DocumentExtractionResult(
        fileId = fileId,
        contentId = contentId,
        format = format,
        extractionMethod = "ooxml_streaming",
        status = ExtractionProcessStatus.CANCELLED,
        sections = emptyList(),
        totalSections = 0,
        extractedSections = 0,
    )
