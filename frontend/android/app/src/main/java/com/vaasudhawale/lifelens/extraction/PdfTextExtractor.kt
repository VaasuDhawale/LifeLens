package com.vaasudhawale.lifelens.extraction

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.rendering.ImageType
import com.tom_roush.pdfbox.rendering.PDFRenderer
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.vaasudhawale.lifelens.search.UnicodeNormalizer
import java.util.concurrent.atomic.AtomicBoolean

object PdfTextExtractor {
    const val MAX_PDF_PAGES = 200
    private const val MIN_USABLE_CHARS_PER_PAGE = 24

    @Volatile
    private var initialized = false

    fun ensureInitialized(context: Context) {
        if (!initialized) {
            synchronized(this) {
                if (!initialized) {
                    PDFBoxResourceLoader.init(context.applicationContext)
                    initialized = true
                }
            }
        }
    }

    fun extract(
        context: Context,
        uri: Uri,
        fileId: String,
        contentId: String?,
        password: String? = null,
        maxPages: Int = MAX_PDF_PAGES,
        cancellation: AtomicBoolean = AtomicBoolean(false),
    ): DocumentExtractionResult {
        ensureInitialized(context)
        val stream = context.contentResolver.openInputStream(uri)
            ?: return DocumentExtractionResult(
                fileId = fileId,
                contentId = contentId,
                format = "pdf",
                extractionMethod = "pdfbox_android",
                status = ExtractionProcessStatus.FAILED,
                sections = emptyList(),
                totalSections = 0,
                extractedSections = 0,
                error = "Unable to open PDF stream.",
            )

        return try {
            stream.use { input ->
                val doc = if (password != null) PDDocument.load(input, password) else PDDocument.load(input)
                doc.use { pdDoc ->
                    if (pdDoc.isEncrypted && password == null) {
                        return DocumentExtractionResult(
                            fileId = fileId,
                            contentId = contentId,
                            format = "pdf",
                            extractionMethod = "pdfbox_android",
                            status = ExtractionProcessStatus.PASSWORD_REQUIRED,
                            sections = emptyList(),
                            totalSections = pdDoc.numberOfPages,
                            extractedSections = 0,
                            error = "PDF is password-protected.",
                        )
                    }

                    val totalPages = pdDoc.numberOfPages
                    val limit = totalPages.coerceAtMost(maxPages)
                    val sections = ArrayList<ExtractedSection>(limit)
                    val ocrNeeded = ArrayList<Int>()
                    val warnings = mutableListOf<String>()
                    val stripper = PDFTextStripper()

                    for (page in 1..limit) {
                        if (cancellation.get()) {
                            return DocumentExtractionResult(
                                fileId = fileId,
                                contentId = contentId,
                                format = "pdf",
                                extractionMethod = "pdfbox_android",
                                status = ExtractionProcessStatus.CANCELLED,
                                sections = sections,
                                totalSections = totalPages,
                                extractedSections = sections.count { !it.needsOcr },
                                ocrRequiredSections = ocrNeeded,
                                warnings = warnings,
                            )
                        }
                        stripper.startPage = page
                        stripper.endPage = page
                        val raw = UnicodeNormalizer.normalizeNfc(stripper.getText(pdDoc)).trim()
                        val usable = isUsableExtractedText(raw)
                        if (!usable) {
                            ocrNeeded.add(page)
                        }
                        sections.add(
                            ExtractedSection(
                                index = page,
                                referenceLabel = "Page $page",
                                rawText = if (usable) raw else "",
                                normalizedText = if (usable) UnicodeNormalizer.normalizeQuery(raw, 20_000) else "",
                                needsOcr = !usable,
                            ),
                        )
                    }

                    if (totalPages > maxPages) {
                        warnings.add("PDF exceeds page cap ($maxPages); ${totalPages - maxPages} page(s) deferred.")
                    }

                    val status = when {
                        ocrNeeded.isNotEmpty() && sections.any { !it.needsOcr } -> ExtractionProcessStatus.OCR_REQUIRED
                        ocrNeeded.isNotEmpty() -> ExtractionProcessStatus.OCR_REQUIRED
                        totalPages > maxPages -> ExtractionProcessStatus.PARTIALLY_EXTRACTED
                        else -> ExtractionProcessStatus.COMPLETED
                    }

                    DocumentExtractionResult(
                        fileId = fileId,
                        contentId = contentId,
                        format = "pdf",
                        extractionMethod = "pdfbox_android",
                        status = status,
                        sections = sections,
                        totalSections = totalPages,
                        extractedSections = sections.count { !it.needsOcr },
                        ocrRequiredSections = ocrNeeded,
                        warnings = warnings,
                    )
                }
            }
        } catch (_: InvalidPasswordException) {
            DocumentExtractionResult(
                fileId = fileId,
                contentId = contentId,
                format = "pdf",
                extractionMethod = "pdfbox_android",
                status = ExtractionProcessStatus.PASSWORD_REQUIRED,
                sections = emptyList(),
                totalSections = 0,
                extractedSections = 0,
                error = "PDF is encrypted or password is invalid.",
            )
        } catch (exc: Exception) {
            DocumentExtractionResult(
                fileId = fileId,
                contentId = contentId,
                format = "pdf",
                extractionMethod = "pdfbox_android",
                status = ExtractionProcessStatus.FAILED,
                sections = emptyList(),
                totalSections = 0,
                extractedSections = 0,
                error = exc.message ?: "PDF extraction failed.",
            )
        }
    }

    fun renderPageForOcr(
        context: Context,
        uri: Uri,
        pageIndex1Based: Int,
        dpi: Float = 150f,
    ): Bitmap? {
        ensureInitialized(context)
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                PDDocument.load(input).use { doc ->
                    if (doc.isEncrypted || pageIndex1Based < 1 || pageIndex1Based > doc.numberOfPages) {
                        return null
                    }
                    val renderer = PDFRenderer(doc)
                    renderer.renderImageWithDPI(pageIndex1Based - 1, dpi, ImageType.RGB)
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun isUsableExtractedText(text: String): Boolean {
        if (text.length < MIN_USABLE_CHARS_PER_PAGE) return false
        val replacementCount = text.count { it == '\uFFFD' }
        return replacementCount.toDouble() / text.length.toDouble() < 0.25
    }
}
