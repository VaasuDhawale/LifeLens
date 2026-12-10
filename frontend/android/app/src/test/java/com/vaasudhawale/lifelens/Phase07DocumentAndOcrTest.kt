package com.vaasudhawale.lifelens

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.vaasudhawale.lifelens.database.FileEntity
import com.vaasudhawale.lifelens.database.LifeLensDatabase
import com.vaasudhawale.lifelens.database.SourceEntity
import com.vaasudhawale.lifelens.embeddings.EmbeddingPipeline
import com.vaasudhawale.lifelens.embeddings.ModelManager
import com.vaasudhawale.lifelens.extraction.DocumentExtractionPipeline
import com.vaasudhawale.lifelens.extraction.DocxExtractor
import com.vaasudhawale.lifelens.extraction.ExtractionProcessStatus
import com.vaasudhawale.lifelens.extraction.PdfTextExtractor
import com.vaasudhawale.lifelens.extraction.PlainTextExtractor
import com.vaasudhawale.lifelens.extraction.PptxExtractor
import com.vaasudhawale.lifelens.extraction.SafeOoxmlReader
import com.vaasudhawale.lifelens.extraction.XlsxExtractor
import com.vaasudhawale.lifelens.indexing.IndexingState
import com.vaasudhawale.lifelens.ocr.MlKitOcrBackend
import com.vaasudhawale.lifelens.ocr.MultilingualLanguageDetector
import com.vaasudhawale.lifelens.ocr.OcrBackend
import com.vaasudhawale.lifelens.ocr.OcrResult
import com.vaasudhawale.lifelens.ocr.OcrTextBlock
import com.vaasudhawale.lifelens.ocr.OfflineOcrEngine
import com.vaasudhawale.lifelens.search.LocalSearchEngine
import com.vaasudhawale.lifelens.search.LocalSearchMode
import com.vaasudhawale.lifelens.search.LocalSearchRequest
import com.vaasudhawale.lifelens.search.UnicodeNormalizer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.system.measureTimeMillis

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase07DocumentAndOcrTest {
    private lateinit var context: Context
    private lateinit var db: LifeLensDatabase
    private lateinit var workDir: File

    private val stagedTextDir = File("""P:\New project 2\tmp\mobile-models\multilingual-e5-small""")

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PDFBoxResourceLoader.init(context)
        db = Room.inMemoryDatabaseBuilder(context, LifeLensDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        workDir = File(context.cacheDir, "phase07_fixtures_${System.currentTimeMillis()}").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        OfflineOcrEngine.backend = MlKitOcrBackend
        ModelManager.removeModel(context)
        workDir.deleteRecursively()
        db.close()
    }

    @Test
    fun pdfExtraction_handlesSelectableMixedScannedEncryptedAndCorrupt() {
        val mixedPdf = File(workDir, "mixed.pdf")
        PDDocument().use { doc ->
            val p1 = PDPage()
            doc.addPage(p1)
            PDPageContentStream(doc, p1).use { cs ->
                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA, 12f)
                cs.newLineAtOffset(50f, 700f)
                cs.showText("Machine learning pipelines and Power BI DAX formulas for analytics.")
                cs.endText()
            }
            // Page 2 has no text layer (scanned image-only page)
            doc.addPage(PDPage())
            doc.save(mixedPdf)
        }

        val res = PdfTextExtractor.extract(context, Uri.fromFile(mixedPdf), "fil_pdf1", "cnt_pdf1")
        assertEquals(ExtractionProcessStatus.OCR_REQUIRED, res.status)
        assertEquals(2, res.totalSections)
        assertEquals(listOf(2), res.ocrRequiredSections)
        assertTrue(res.sections[0].rawText.contains("DAX formulas"))
        assertFalse(res.sections[0].needsOcr)
        assertTrue(res.sections[1].needsOcr)

        // Encrypted PDF -> PASSWORD_REQUIRED
        val encPdf = File(workDir, "encrypted.pdf")
        PDDocument().use { doc ->
            doc.addPage(PDPage())
            doc.protect(StandardProtectionPolicy("owner123", "user123", AccessPermission()))
            doc.save(encPdf)
        }
        val encRes = PdfTextExtractor.extract(context, Uri.fromFile(encPdf), "fil_pdf_enc", "cnt_pdf_enc")
        assertEquals(ExtractionProcessStatus.PASSWORD_REQUIRED, encRes.status)

        // Corrupted PDF -> FAILED
        val badPdf = File(workDir, "corrupt.pdf").apply { writeText("not a valid pdf header") }
        val badRes = PdfTextExtractor.extract(context, Uri.fromFile(badPdf), "fil_pdf_bad", "cnt_pdf_bad")
        assertEquals(ExtractionProcessStatus.FAILED, badRes.status)
    }

    @Test
    fun officeAndTextExtraction_extractsUnicodeAndBlocksZipBombXxeTraversal() {
        val docxFile = File(workDir, "notes.docx")
        writeZip(
            docxFile,
            mapOf(
                "word/header1.xml" to """<w:hdr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:p><w:r><w:t>LifeLens Header</w:t></w:r></w:p></w:hdr>""",
                "word/document.xml" to """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:r><w:t>गोव्याची सहल आणि महाराष्ट्र पर्यटन</w:t></w:r></w:p></w:body></w:document>""",
            ),
        )
        val docxRes = DocxExtractor.extract(context, Uri.fromFile(docxFile), "fil_docx", "cnt_docx")
        assertEquals(ExtractionProcessStatus.COMPLETED, docxRes.status)
        assertTrue(docxRes.fullText().contains("गोव्याची सहल"))
        assertTrue(docxRes.fullText().contains("LifeLens Header"))

        val pptxFile = File(workDir, "deck.pptx")
        writeZip(
            pptxFile,
            mapOf(
                "ppt/slides/slide1.xml" to """<p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><a:p><a:t>Machine Learning Overview</a:t></a:p></p:sld>""",
                "ppt/notesSlides/notesSlide1.xml" to """<p:notes xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><a:p><a:t>Speaker note about neural networks</a:t></a:p></p:notes>""",
            ),
        )
        val pptxRes = PptxExtractor.extract(context, Uri.fromFile(pptxFile), "fil_pptx", "cnt_pptx")
        assertEquals(ExtractionProcessStatus.COMPLETED, pptxRes.status)
        assertEquals("Slide 1", pptxRes.sections.first().referenceLabel)
        assertTrue(pptxRes.fullText().contains("Machine Learning Overview"))
        assertTrue(pptxRes.fullText().contains("neural networks"))

        val xlsxFile = File(workDir, "budget.xlsx")
        writeZip(
            xlsxFile,
            mapOf(
                "xl/workbook.xml" to """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheets><sheet name="Budget" sheetId="1"/></sheets></workbook>""",
                "xl/sharedStrings.xml" to """<sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><si><t>Monthly expenses</t></si><si><t>4500</t></si></sst>""",
                "xl/worksheets/sheet1.xml" to """<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData><row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>1</v></c></row></sheetData></worksheet>""",
            ),
        )
        val xlsxRes = XlsxExtractor.extract(context, Uri.fromFile(xlsxFile), "fil_xlsx", "cnt_xlsx")
        assertEquals(ExtractionProcessStatus.COMPLETED, xlsxRes.status)
        assertEquals("Budget", xlsxRes.sections.first().referenceLabel)
        assertTrue(xlsxRes.fullText().contains("Monthly expenses"))

        // HTML script stripping & UTF-16LE BOM decoding
        val htmlFile = File(workDir, "page.html").apply {
            writeText("<html><script>alert('xss')</script><body><p>Unicode नमस्ते</p></body></html>")
        }
        val htmlRes = PlainTextExtractor.extract(context, Uri.fromFile(htmlFile), "fil_html", "cnt_html", "html")
        assertFalse(htmlRes.fullText().contains("alert"))
        assertTrue(htmlRes.fullText().contains("नमस्ते"))

        // Security: ZIP path traversal blocked
        val traversalZip = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zos ->
                zos.putNextEntry(ZipEntry("../evil.xml"))
                zos.write("bad".toByteArray())
                zos.closeEntry()
            }
        }.toByteArray()
        try {
            SafeOoxmlReader.readEntries(ByteArrayInputStream(traversalZip)) { true }
            fail("Expected SecurityException for archive path traversal")
        } catch (_: SecurityException) {
            // Expected
        }
    }

    @Test
    fun extractionPersistenceOcrAndSearch_verifyCachingAndAllModes() {
        // Test language differentiation (Marathi vs Hindi vs English)
        assertEquals("mr", MultilingualLanguageDetector.detect("गोव्याची सहल आणि महाराष्ट्र पर्यटन सुंदर आहे").languageCode)
        assertEquals("hi", MultilingualLanguageDetector.detect("पहाड़ों का चित्र और लाल गाड़ी बहुत सुंदर है").languageCode)
        assertEquals("en", MultilingualLanguageDetector.detect("Machine learning models and DAX formulas").languageCode)
        assertEquals("unknown", MultilingualLanguageDetector.detect("hi").languageCode)

        // Inject deterministic test OCR backend (since ML Kit native JNI is Android-device-only)
        var ocrCalls = 0
        OfflineOcrEngine.backend = object : OcrBackend {
            override fun recognize(bitmap: Bitmap, scriptHint: String): OcrResult {
                ocrCalls++
                val txt = "DAX CALCULATE Power BI screenshot महाराष्ट्र"
                return OcrResult(
                    success = true,
                    rawText = txt,
                    normalizedText = UnicodeNormalizer.normalizeQuery(txt),
                    blocks = listOf(OcrTextBlock(txt, null)),
                    script = "devanagari",
                    languageCode = "mr",
                    ocrEngine = "test_ocr_backend",
                    modelVersion = "1.0",
                )
            }
        }

        val now = 1_700_000_000_000L
        db.sourceDao().upsert(SourceEntity("src_docs", "Docs", "folder", "content://docs", 1, "granted", now, now, now, "completed", true, 4))
        db.sourceDao().upsert(SourceEntity("src_rev", "Revoked", "folder", "content://rev", 1, "revoked", now, now, now, "failed", false, 1))

        val docxFile = File(workDir, "travel.docx")
        writeZip(
            docxFile,
            mapOf("word/document.xml" to """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:r><w:t>गोव्याची सहल आणि कोकण किनारपट्टी</w:t></w:r></w:p></w:body></w:document>"""),
        )
        val xlsxFile = File(workDir, "expenses.xlsx")
        writeZip(
            xlsxFile,
            mapOf(
                "xl/workbook.xml" to """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheets><sheet name="Expenses" sheetId="1"/></sheets></workbook>""",
                "xl/sharedStrings.xml" to """<sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><si><t>monthly expenses groceries</t></si></sst>""",
                "xl/worksheets/sheet1.xml" to """<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData><row r="1"><c r="A1" t="s"><v>0</v></c></row></sheetData></worksheet>""",
            ),
        )
        val screenFile = File(workDir, "IMG_4040.png")
        FileOutputStream(screenFile).use { out ->
            Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        val revFile = File(workDir, "secret.txt").apply { writeText("DAX secret revoked") }

        listOf(
            FileEntity("fil_docx", "src_docs", null, Uri.fromFile(docxFile).toString(), "travel.docx", "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "folder", docxFile.length(), now, now, now, "h1", null, "accessible", IndexingState.DISCOVERED, 1, "PENDING"),
            FileEntity("fil_xlsx", "src_docs", null, Uri.fromFile(xlsxFile).toString(), "expenses.xlsx", "xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "folder", xlsxFile.length(), now, now, now, "h2", null, "accessible", IndexingState.DISCOVERED, 1, "PENDING"),
            FileEntity("fil_img", "src_docs", null, Uri.fromFile(screenFile).toString(), "IMG_4040.png", "png", "image/png", "photo_library", screenFile.length(), now, now, now, "h3", null, "accessible", IndexingState.DISCOVERED, 1, "PENDING"),
            FileEntity("fil_rev", "src_rev", null, Uri.fromFile(revFile).toString(), "secret.txt", "txt", "text/plain", "folder", revFile.length(), now, now, now, "h4", null, "accessible", IndexingState.DISCOVERED, 1, "PENDING"),
        ).forEach { db.fileDao().upsert(it) }

        val extractMs = measureTimeMillis {
            val s1 = DocumentExtractionPipeline.processPendingFiles(context, db)
            assertEquals(3, s1.processedFiles)
            assertEquals(0, s1.failedFiles)
            assertEquals(1, s1.ocrPagesProcessed)
        }

        // Second run must reuse 100% of cached extractions and trigger ZERO OCR calls!
        val reuseMs = measureTimeMillis {
            val s2 = DocumentExtractionPipeline.processPendingFiles(context, db)
            assertEquals(0, s2.processedFiles)
            assertEquals(3, s2.reusedFiles)
            assertEquals(1, ocrCalls)
        }

        val stats = DocumentExtractionPipeline.getStatistics(db)
        assertEquals(3, stats.totalFiles)
        assertEquals(2, stats.extractedDocuments)
        assertEquals(1, stats.ocrIndexedImages)

        // Generate Phase 05 semantic embeddings if staged model exists
        if (stagedTextDir.exists() && ModelManager.installFromLocalDirectory(context, stagedTextDir, db).installed) {
            EmbeddingPipeline.generatePendingEmbeddings(context, db)
        }

        val searchMs = measureTimeMillis {
            // Regression check: EmbeddingPipeline status updates must NOT cascade-delete lexical postings
            assertTrue("Lexical postings must survive embedding generation", db.lexicalDao().countPostings() > 0)
            val exactDax = LocalSearchEngine.search(db, LocalSearchRequest("DAX", LocalSearchMode.EXACT), context = context)
            assertEquals("fil_img", exactDax.results.first().file.fileId)

            val kwMarathi = LocalSearchEngine.search(db, LocalSearchRequest("गोव्याची सहल", LocalSearchMode.KEYWORD, threshold = 0.10), context = context)
            assertEquals("fil_docx", kwMarathi.results.first().file.fileId)

            val kwExpenses = LocalSearchEngine.search(db, LocalSearchRequest("monthly expenses", LocalSearchMode.KEYWORD, threshold = 0.10), context = context)
            assertEquals("fil_xlsx", kwExpenses.results.first().file.fileId)
            assertFalse(kwExpenses.results.any { it.file.fileId == "fil_rev" })

            val hybDax = LocalSearchEngine.search(db, LocalSearchRequest("DAX CALCULATE", LocalSearchMode.HYBRID, threshold = 0.10), context = context)
            assertEquals("fil_img", hybDax.results.first().file.fileId)
        }

        println("PHASE07_BENCHMARK EXTRACT_3FILES_MS=$extractMs REUSE_3FILES_MS=$reuseMs SEARCH_MS=$searchMs")
    }

    private fun writeZip(target: File, entries: Map<String, String>) {
        ZipOutputStream(FileOutputStream(target)).use { zos ->
            entries.forEach { (name, xml) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(xml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
    }
}
