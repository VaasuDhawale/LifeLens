package com.vaasudhawale.lifelens.extraction

import android.content.Context
import android.net.Uri
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.vaasudhawale.lifelens.database.ContentEntity
import com.vaasudhawale.lifelens.database.DocumentChunkEntity
import com.vaasudhawale.lifelens.database.FileEntity
import com.vaasudhawale.lifelens.database.IndexingErrorEntity
import com.vaasudhawale.lifelens.database.IndexingJobEntity
import com.vaasudhawale.lifelens.database.LifeLensDatabase
import com.vaasudhawale.lifelens.indexing.IndexingState
import com.vaasudhawale.lifelens.ocr.MultilingualLanguageDetector
import com.vaasudhawale.lifelens.ocr.OfflineOcrEngine
import com.vaasudhawale.lifelens.search.SearchIndexRepository
import com.vaasudhawale.lifelens.visual.VisualEmbeddingPipeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

data class ExtractionBatchSummary(
    val processedFiles: Int,
    val reusedFiles: Int,
    val ocrPagesProcessed: Int,
    val failedFiles: Int,
    val partialFiles: Int,
    val cancelled: Boolean,
)

data class ExtractionStatistics(
    val totalFiles: Int,
    val extractedDocuments: Int,
    val ocrIndexedImages: Int,
    val partialFiles: Int,
    val failedFiles: Int,
    val pendingFiles: Int,
)

object DocumentExtractionPipeline {
    const val PROCESSING_VERSION = 2
    const val MAX_OCR_PAGES_PER_PDF = 25
    private const val CHUNK_SIZE = 900
    private const val CHUNK_OVERLAP = 120

    private val PLAIN_TEXT_EXTS = setOf("txt", "md", "markdown", "csv", "json", "xml", "log", "html", "htm")

    fun supportedFormats(): List<String> = listOf("pdf", "docx", "pptx", "xlsx") + PLAIN_TEXT_EXTS.sorted()

    fun getStatistics(db: LifeLensDatabase): ExtractionStatistics {
        val granted = db.sourceDao().listAll()
            .filter { it.permissionStatus == "granted" && it.available }
            .map { it.sourceId }
            .toHashSet()
        var total = 0
        var extractedDocs = 0
        var ocrImages = 0
        var partial = 0
        var failed = 0
        var pending = 0
        var offset = 0
        while (true) {
            val batch = db.fileDao().listAll(200, offset)
            if (batch.isEmpty()) break
            for (f in batch) {
                if (f.accessStatus != "accessible" || f.sourceId !in granted) continue
                total++
                when (f.extractionStatus) {
                    ExtractionProcessStatus.COMPLETED.wireName -> {
                        if (VisualEmbeddingPipeline.isImageFile(f)) ocrImages++ else extractedDocs++
                    }
                    ExtractionProcessStatus.PARTIALLY_EXTRACTED.wireName,
                    ExtractionProcessStatus.OCR_REQUIRED.wireName -> partial++
                    ExtractionProcessStatus.FAILED.wireName,
                    ExtractionProcessStatus.PASSWORD_REQUIRED.wireName -> failed++
                    else -> pending++
                }
            }
            offset += batch.size
        }
        return ExtractionStatistics(total, extractedDocs, ocrImages, partial, failed, pending)
    }

    fun processPendingFiles(
        context: Context,
        db: LifeLensDatabase,
        includeDocuments: Boolean = true,
        includeImageOcr: Boolean = true,
        scriptHint: String = "auto",
        retryFailed: Boolean = false,
        cancellation: AtomicBoolean = AtomicBoolean(false),
        onProgress: ((processed: Int, total: Int) -> Unit)? = null,
    ): ExtractionBatchSummary {
        val granted = db.sourceDao().listAll()
            .filter { it.permissionStatus == "granted" && it.available }
            .map { it.sourceId }
            .toHashSet()

        val candidates = mutableListOf<FileEntity>()
        var offset = 0
        while (true) {
            val batch = db.fileDao().listAll(200, offset)
            if (batch.isEmpty()) break
            for (f in batch) {
                if (f.accessStatus != "accessible" || f.sourceId !in granted) continue
                val isImg = VisualEmbeddingPipeline.isImageFile(f)
                if (isImg && !includeImageOcr) continue
                if (!isImg && !includeDocuments) continue
                if (!retryFailed && f.extractionStatus in setOf(
                        ExtractionProcessStatus.FAILED.wireName,
                        ExtractionProcessStatus.UNSUPPORTED.wireName,
                        ExtractionProcessStatus.PASSWORD_REQUIRED.wireName,
                    )
                ) {
                    continue
                }
                candidates.add(f)
            }
            offset += batch.size
        }

        val jobId = "ext_${UUID.randomUUID().toString().take(8)}"
        val startMs = System.currentTimeMillis()
        db.indexingJobDao().upsert(
            IndexingJobEntity(
                jobId = jobId,
                sourceId = null,
                jobType = "document_ocr_extraction",
                jobState = "running",
                progress = 0,
                filesDiscovered = candidates.size,
                filesProcessed = 0,
                filesSkipped = 0,
                filesFailed = 0,
                retryCount = 0,
                createdAt = startMs,
                startedAt = startMs,
                completedAt = null,
                cancelled = false,
            ),
        )

        val lexRepo = SearchIndexRepository(db)
        var processed = 0
        var reused = 0
        var ocrPages = 0
        var failed = 0
        var partial = 0

        for ((idx, file) in candidates.withIndex()) {
            if (cancellation.get()) {
                db.indexingJobDao().upsert(
                    IndexingJobEntity(
                        jobId, null, "document_ocr_extraction", "cancelled",
                        if (candidates.isEmpty()) 100 else (idx * 100) / candidates.size,
                        candidates.size, idx, reused, failed, 0, startMs, startMs, System.currentTimeMillis(), true,
                    ),
                )
                return ExtractionBatchSummary(processed, reused, ocrPages, failed, partial, cancelled = true)
            }

            val cid = file.contentId ?: "cnt_${file.fileId}"
            val existingContent = db.contentDao().getById(cid)
            val existingChunks = db.chunkDao().listByContentId(cid)
            if (existingContent != null &&
                existingContent.processingState == ExtractionProcessStatus.COMPLETED.wireName &&
                existingContent.extractionVersion >= PROCESSING_VERSION &&
                existingChunks.isNotEmpty()
            ) {
                if (file.extractionStatus != ExtractionProcessStatus.COMPLETED.wireName) {
                    db.fileDao().updateExtractionMetadata(
                        file.fileId,
                        cid,
                        IndexingState.CONTENT_EXTRACTED,
                        ExtractionProcessStatus.COMPLETED.wireName,
                        PROCESSING_VERSION,
                    )
                    val updated = file.copy(
                        contentId = cid,
                        indexingStatus = IndexingState.CONTENT_EXTRACTED,
                        extractionStatus = ExtractionProcessStatus.COMPLETED.wireName,
                    )
                    lexRepo.indexFile(updated)
                }
                reused++
                onProgress?.invoke(idx + 1, candidates.size)
                continue
            }

            val result = extractSingleFile(context, file, cid, scriptHint, cancellation) { ocrPages++ }
            persistExtractionResult(db, lexRepo, jobId, file, cid, result)

            when (result.status) {
                ExtractionProcessStatus.COMPLETED -> processed++
                ExtractionProcessStatus.PARTIALLY_EXTRACTED,
                ExtractionProcessStatus.OCR_REQUIRED -> partial++
                ExtractionProcessStatus.FAILED,
                ExtractionProcessStatus.PASSWORD_REQUIRED -> failed++
                ExtractionProcessStatus.CANCELLED -> {
                    return ExtractionBatchSummary(processed, reused, ocrPages, failed, partial, cancelled = true)
                }
                else -> Unit
            }
            onProgress?.invoke(idx + 1, candidates.size)
        }

        val endMs = System.currentTimeMillis()
        db.indexingJobDao().upsert(
            IndexingJobEntity(
                jobId, null, "document_ocr_extraction", "completed",
                100, candidates.size, candidates.size, reused, failed, 0, startMs, startMs, endMs, false,
            ),
        )
        return ExtractionBatchSummary(processed, reused, ocrPages, failed, partial, cancelled = false)
    }

    fun extractSingleFile(
        context: Context,
        file: FileEntity,
        contentId: String,
        scriptHint: String = "auto",
        cancellation: AtomicBoolean = AtomicBoolean(false),
        onOcrPage: (() -> Unit)? = null,
    ): DocumentExtractionResult {
        val uri = Uri.parse(file.uriString)
        val ext = file.extension.lowercase().ifBlank {
            file.displayName.substringAfterLast('.', "").lowercase()
        }

        if (VisualEmbeddingPipeline.isImageFile(file)) {
            val ocr = OfflineOcrEngine.recognizeImageUri(context, uri, scriptHint, cancellation)
            if (!ocr.success) {
                return DocumentExtractionResult(
                    file.fileId, contentId, ext, ocr.ocrEngine,
                    if (ocr.error == "Cancelled") ExtractionProcessStatus.CANCELLED else ExtractionProcessStatus.FAILED,
                    emptyList(), 1, 0, error = ocr.error,
                )
            }
            onOcrPage?.invoke()
            val section = ExtractedSection(
                index = 1,
                referenceLabel = "Image OCR",
                rawText = ocr.rawText,
                normalizedText = ocr.normalizedText,
                needsOcr = false,
                languageHint = ocr.languageCode,
                ocrEngine = "${ocr.ocrEngine}:${ocr.modelVersion}",
            )
            return DocumentExtractionResult(
                fileId = file.fileId,
                contentId = contentId,
                format = ext,
                extractionMethod = ocr.ocrEngine,
                status = ExtractionProcessStatus.COMPLETED,
                sections = listOf(section),
                totalSections = 1,
                extractedSections = 1,
                detectedLanguage = ocr.languageCode,
            )
        }

        if (ext == "pdf") {
            val base = PdfTextExtractor.extract(context, uri, file.fileId, contentId, cancellation = cancellation)
            if (base.status != ExtractionProcessStatus.OCR_REQUIRED || base.ocrRequiredSections.isEmpty()) {
                val lang = MultilingualLanguageDetector.detect(base.fullText(), scriptHint.takeIf { it != "auto" }).languageCode
                return base.copy(detectedLanguage = lang)
            }

            // Run offline OCR ONLY on scanned/missing-text pages, bounded by MAX_OCR_PAGES_PER_PDF
            val updatedSections = base.sections.toMutableList()
            val warnings = base.warnings.toMutableList()
            var ocrCount = 0
            val remainingOcrPages = mutableListOf<Int>()

            for (pageNum in base.ocrRequiredSections) {
                if (cancellation.get()) {
                    return base.copy(status = ExtractionProcessStatus.CANCELLED, sections = updatedSections)
                }
                if (ocrCount >= MAX_OCR_PAGES_PER_PDF) {
                    remainingOcrPages.add(pageNum)
                    continue
                }
                val bmp = PdfTextExtractor.renderPageForOcr(context, uri, pageNum)
                if (bmp == null) {
                    remainingOcrPages.add(pageNum)
                    continue
                }
                val ocr = try {
                    OfflineOcrEngine.recognizeBitmap(bmp, scriptHint, cancellation)
                } finally {
                    if (!bmp.isRecycled) bmp.recycle()
                }
                if (ocr.success) {
                    ocrCount++
                    onOcrPage?.invoke()
                    val idx = updatedSections.indexOfFirst { it.index == pageNum }
                    if (idx >= 0) {
                        updatedSections[idx] = updatedSections[idx].copy(
                            rawText = ocr.rawText,
                            normalizedText = ocr.normalizedText,
                            needsOcr = false,
                            languageHint = ocr.languageCode,
                            ocrEngine = "${ocr.ocrEngine}:${ocr.modelVersion}",
                        )
                    }
                } else {
                    remainingOcrPages.add(pageNum)
                }
            }

            if (remainingOcrPages.isNotEmpty()) {
                warnings.add("${remainingOcrPages.size} scanned page(s) pending OCR.")
            }
            val finalStatus = if (remainingOcrPages.isEmpty() && base.warnings.isEmpty()) {
                ExtractionProcessStatus.COMPLETED
            } else {
                ExtractionProcessStatus.PARTIALLY_EXTRACTED
            }
            val combinedText = updatedSections.joinToString("\n") { it.rawText }
            val lang = MultilingualLanguageDetector.detect(combinedText, scriptHint.takeIf { it != "auto" }).languageCode
            return base.copy(
                extractionMethod = if (ocrCount > 0) "pdfbox_android+mlkit_ocr" else base.extractionMethod,
                status = finalStatus,
                sections = updatedSections,
                extractedSections = updatedSections.count { !it.needsOcr },
                ocrRequiredSections = remainingOcrPages,
                detectedLanguage = lang,
                warnings = warnings,
            )
        }

        val docRes = when (ext) {
            "docx" -> DocxExtractor.extract(context, uri, file.fileId, contentId, cancellation)
            "pptx" -> PptxExtractor.extract(context, uri, file.fileId, contentId, cancellation)
            "xlsx" -> XlsxExtractor.extract(context, uri, file.fileId, contentId, cancellation)
            in PLAIN_TEXT_EXTS -> PlainTextExtractor.extract(context, uri, file.fileId, contentId, ext, cancellation)
            else -> DocumentExtractionResult(
                file.fileId, contentId, ext, "none", ExtractionProcessStatus.UNSUPPORTED,
                emptyList(), 0, 0, error = "Unsupported document format: $ext",
            )
        }
        val lang = MultilingualLanguageDetector.detect(docRes.fullText(), scriptHint.takeIf { it != "auto" }).languageCode
        return docRes.copy(detectedLanguage = lang)
    }

    private fun persistExtractionResult(
        db: LifeLensDatabase,
        lexRepo: SearchIndexRepository,
        jobId: String,
        file: FileEntity,
        contentId: String,
        result: DocumentExtractionResult,
    ) {
        val now = System.currentTimeMillis()
        val metaJson = JSONObject().apply {
            put("format", result.format)
            put("extractionMethod", result.extractionMethod)
            put("totalSections", result.totalSections)
            put("extractedSections", result.extractedSections)
            put("detectedLanguage", result.detectedLanguage ?: "unknown")
            put("ocrPendingCount", result.ocrRequiredSections.size)
            if (result.warnings.isNotEmpty()) put("warnings", result.warnings.joinToString("; "))
        }.toString()

        val existingContent = db.contentDao().getById(contentId)
        db.contentDao().upsert(
            ContentEntity(
                contentId = contentId,
                sha256 = existingContent?.sha256 ?: file.contentHash ?: "hash_${file.fileId}",
                sizeBytes = existingContent?.sizeBytes ?: file.sizeBytes,
                processingState = result.status.wireName,
                extractionVersion = PROCESSING_VERSION,
                metadataJson = metaJson,
                createdAt = existingContent?.createdAt ?: now,
                updatedAt = now,
            ),
        )

        val chunks = buildChunks(contentId, result, now)
        if (chunks.isNotEmpty()) {
            db.chunkDao().deleteByContentId(contentId)
            db.chunkDao().upsertAll(chunks)
        }

        val nextIndexingStatus = when (result.status) {
            ExtractionProcessStatus.COMPLETED,
            ExtractionProcessStatus.PARTIALLY_EXTRACTED -> IndexingState.CONTENT_EXTRACTED
            ExtractionProcessStatus.UNSUPPORTED -> IndexingState.UNSUPPORTED
            ExtractionProcessStatus.CANCELLED -> file.indexingStatus
            else -> IndexingState.FAILED
        }
        db.fileDao().updateExtractionMetadata(
            file.fileId,
            contentId,
            nextIndexingStatus,
            result.status.wireName,
            PROCESSING_VERSION,
        )
        val updatedFile = file.copy(
            contentId = contentId,
            indexingStatus = nextIndexingStatus,
            extractionStatus = result.status.wireName,
            processingVersion = PROCESSING_VERSION,
        )

        if (chunks.isNotEmpty()) {
            lexRepo.indexFile(updatedFile)
        }

        if (result.error != null && result.status in setOf(ExtractionProcessStatus.FAILED, ExtractionProcessStatus.PASSWORD_REQUIRED)) {
            db.indexingErrorDao().insert(
                IndexingErrorEntity(
                    jobId = jobId,
                    sourceId = file.sourceId,
                    fileId = file.fileId,
                    errorCode = result.status.wireName,
                    safeMessage = result.error.take(200),
                    retryable = result.status == ExtractionProcessStatus.FAILED,
                    createdAt = now,
                ),
            )
        }
    }

    private fun buildChunks(
        contentId: String,
        result: DocumentExtractionResult,
        now: Long,
    ): List<DocumentChunkEntity> {
        val out = mutableListOf<DocumentChunkEntity>()
        var seq = 0
        for (section in result.sections) {
            val raw = section.rawText.trim()
            if (raw.isEmpty()) continue
            val prefix = if (section.referenceLabel.startsWith("Page ") || section.referenceLabel == "Document" || section.referenceLabel == "Image OCR") {
                ""
            } else {
                "[${section.referenceLabel}] "
            }
            var start = 0
            while (start < raw.length) {
                val end = (start + CHUNK_SIZE).coerceAtMost(raw.length)
                val slice = prefix + raw.substring(start, end)
                val lang = section.languageHint ?: result.detectedLanguage ?: MultilingualLanguageDetector.detect(slice).languageCode
                out.add(
                    DocumentChunkEntity(
                        chunkId = "${contentId}_c$seq",
                        contentId = contentId,
                        chunkSequence = seq,
                        pageNumber = section.index,
                        unicodeText = slice,
                        startOffset = start,
                        endOffset = end,
                        languageMetadata = lang,
                        chunkingVersion = PROCESSING_VERSION,
                        extractedAt = now,
                    ),
                )
                seq++
                if (end >= raw.length) break
                start = (end - CHUNK_OVERLAP).coerceAtLeast(start + 1)
            }
        }
        return out
    }
}

class ExtractionWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    private val cancelled = AtomicBoolean(false)

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val db = LifeLensDatabase.getInstance(applicationContext)
        val includeDocs = inputData.getBoolean("includeDocuments", true)
        val includeOcr = inputData.getBoolean("includeImageOcr", true)
        val scriptHint = inputData.getString("scriptHint") ?: "auto"
        val retryFailed = inputData.getBoolean("retryFailed", false)

        val summary = DocumentExtractionPipeline.processPendingFiles(
            context = applicationContext,
            db = db,
            includeDocuments = includeDocs,
            includeImageOcr = includeOcr,
            scriptHint = scriptHint,
            retryFailed = retryFailed,
            cancellation = cancelled,
        )
        if (summary.cancelled) {
            Result.failure(Data.Builder().putString("status", "cancelled").build())
        } else {
            Result.success(
                Data.Builder()
                    .putInt("processedFiles", summary.processedFiles)
                    .putInt("reusedFiles", summary.reusedFiles)
                    .putInt("ocrPagesProcessed", summary.ocrPagesProcessed)
                    .putInt("failedFiles", summary.failedFiles)
                    .build(),
            )
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "lifelens_extraction_ocr_job"

        fun enqueue(
            context: Context,
            includeDocuments: Boolean = true,
            includeImageOcr: Boolean = true,
            scriptHint: String = "auto",
            retryFailed: Boolean = false,
            chargingOnly: Boolean = false,
        ) {
            val constraints = Constraints.Builder()
                .setRequiresBatteryNotLow(true)
                .setRequiresCharging(chargingOnly)
                .build()
            val data = Data.Builder()
                .putBoolean("includeDocuments", includeDocuments)
                .putBoolean("includeImageOcr", includeImageOcr)
                .putString("scriptHint", scriptHint)
                .putBoolean("retryFailed", retryFailed)
                .build()
            val req = OneTimeWorkRequestBuilder<ExtractionWorker>()
                .setConstraints(constraints)
                .setInputData(data)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.REPLACE, req)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
        }
    }
}
