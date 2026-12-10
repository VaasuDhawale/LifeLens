package com.vaasudhawale.lifelens.indexing

import android.content.Context
import android.net.Uri
import com.vaasudhawale.lifelens.database.ContentEntity
import com.vaasudhawale.lifelens.database.DocumentChunkEntity
import com.vaasudhawale.lifelens.database.FileEntity
import com.vaasudhawale.lifelens.database.IndexingErrorEntity
import com.vaasudhawale.lifelens.database.IndexingJobEntity
import com.vaasudhawale.lifelens.database.LifeLensDatabase
import com.vaasudhawale.lifelens.database.SourceEntity
import com.vaasudhawale.lifelens.documents.DocumentScanner
import com.vaasudhawale.lifelens.media.PhotoLibraryScanner
import com.vaasudhawale.lifelens.permissions.PermissionManager
import com.vaasudhawale.lifelens.previews.PreviewManager
import com.vaasudhawale.lifelens.search.SearchIndexRepository
import com.vaasudhawale.lifelens.storage.AccessStatus
import com.vaasudhawale.lifelens.storage.AppPrivateStorage
import com.vaasudhawale.lifelens.storage.DiscoveredFileRecord
import com.vaasudhawale.lifelens.storage.FileSupportClassifier
import com.vaasudhawale.lifelens.storage.PermissionStatus
import com.vaasudhawale.lifelens.storage.ScanStatus
import com.vaasudhawale.lifelens.storage.SecureStreamReader
import com.vaasudhawale.lifelens.storage.SourceCategory
import com.vaasudhawale.lifelens.storage.SourceRecord
import com.vaasudhawale.lifelens.storage.SourceRegistry
import com.vaasudhawale.lifelens.storage.StreamReadResult
import java.io.File
import java.text.Normalizer
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

object IndexingState {
    const val DISCOVERED = "DISCOVERED"
    const val QUEUED = "QUEUED"
    const val PROCESSING = "PROCESSING"
    const val METADATA_INDEXED = "METADATA_INDEXED"
    const val CONTENT_EXTRACTED = "CONTENT_EXTRACTED"
    const val READY_FOR_EMBEDDING = "READY_FOR_EMBEDDING"
    const val FAILED = "FAILED"
    const val CANCELLED = "CANCELLED"
    const val UNAVAILABLE = "UNAVAILABLE"
    const val PERMISSION_REVOKED = "PERMISSION_REVOKED"
    const val UNSUPPORTED = "UNSUPPORTED"
}

data class LibraryStatistics(
    val totalSources: Int,
    val totalDiscoveredFiles: Int,
    val totalIndexedMetadata: Int,
    val totalDocuments: Int,
    val totalImages: Int,
    val duplicateContentGroups: Int,
    val pendingFiles: Int,
    val processedFiles: Int,
    val failedFiles: Int,
    val unavailableFiles: Int,
    val lastSuccessfulScanAt: Long?,
)

class IndexingRepository(
    private val context: Context,
    private val db: LifeLensDatabase = LifeLensDatabase.getInstance(context),
) {
    private val legacyMigrationDone = AtomicBoolean(false)
    private val searchIndexRepo = SearchIndexRepository(db)

    fun ensureInitialized() {
        if (legacyMigrationDone.compareAndSet(false, true)) {
            migrateLegacyRegistryIfNeeded()
            recoverInterruptedJobs()
            searchIndexRepo.reconcileMissingFiles()
        }
    }

    private fun migrateLegacyRegistryIfNeeded() {
        val legacyFile = AppPrivateStorage.sourceRegistryFile(context)
        if (!legacyFile.exists()) return
        val legacy = SourceRegistry(legacyFile)
        val existingSources = legacy.listSources()
        if (existingSources.isEmpty()) return

        db.runInTransaction {
            val now = System.currentTimeMillis()
            for (src in existingSources) {
                if (db.sourceDao().getById(src.sourceId) == null) {
                    db.sourceDao().upsert(
                        SourceEntity(
                            sourceId = src.sourceId,
                            displayName = src.displayName,
                            category = src.category.wireName,
                            uriString = src.uriString,
                            grantedFlags = src.grantedFlags,
                            permissionStatus = src.permissionStatus.wireName,
                            createdAt = src.createdAt,
                            lastSuccessfulScanAt = if (src.scanStatus == ScanStatus.COMPLETED) src.lastAccessAt else null,
                            lastAttemptedScanAt = src.lastAccessAt,
                            scanStatus = src.scanStatus.wireName,
                            available = src.permissionStatus != PermissionStatus.REVOKED && src.permissionStatus != PermissionStatus.DENIED,
                            fileCount = src.fileCount,
                            lastError = src.lastError,
                        ),
                    )
                    val (files, _) = legacy.listSourceFiles(src.sourceId, 0, 5_000)
                    if (files.isNotEmpty()) {
                        db.fileDao().upsertAll(files.map { f ->
                            FileEntity(
                                fileId = f.fileId,
                                sourceId = f.sourceId,
                                nativeDocumentId = null,
                                uriString = f.uriString,
                                displayName = f.displayName,
                                extension = f.extension,
                                mimeType = f.mimeType,
                                category = f.sourceCategory.wireName,
                                sizeBytes = f.sizeBytes,
                                modifiedAt = f.modifiedAt,
                                firstDiscoveredAt = now,
                                lastObservedAt = now,
                                contentHash = null,
                                contentId = null,
                                accessStatus = f.accessStatus.wireName,
                                indexingStatus = IndexingState.DISCOVERED,
                                processingVersion = 1,
                                extractionStatus = "PENDING",
                                width = f.width,
                                height = f.height,
                                orientation = f.orientation,
                                albumName = f.albumName,
                                isCloudOnly = f.isCloudOnly,
                            )
                        })
                    }
                }
            }
        }
    }

    fun recoverInterruptedJobs(): Int {
        val active = db.indexingJobDao().listActiveOrInterrupted()
        if (active.isEmpty()) return 0
        val now = System.currentTimeMillis()
        db.runInTransaction {
            for (job in active) {
                db.indexingJobDao().update(
                    job.copy(
                        jobState = "CANCELLED",
                        completedAt = now,
                        cancelled = true,
                    ),
                )
                job.sourceId?.let { sid ->
                    val src = db.sourceDao().getById(sid)
                    if (src != null && src.scanStatus == ScanStatus.SCANNING.wireName) {
                        db.sourceDao().upsert(
                            src.copy(
                                scanStatus = ScanStatus.CANCELLED.wireName,
                                lastError = "Recovered from interrupted background scan.",
                            ),
                        )
                    }
                }
            }
        }
        return active.size
    }

    fun addOrUpdateSource(
        displayName: String,
        category: SourceCategory,
        uriString: String,
        grantedFlags: Int,
        permissionStatus: PermissionStatus,
        nowMs: Long = System.currentTimeMillis(),
    ): Pair<SourceEntity, Boolean> {
        ensureInitialized()
        val existing = db.sourceDao().findByCategoryAndUri(category.wireName, uriString)
        if (existing != null) {
            val updated = existing.copy(
                displayName = displayName.ifBlank { existing.displayName },
                grantedFlags = grantedFlags,
                permissionStatus = permissionStatus.wireName,
                available = permissionStatus != PermissionStatus.REVOKED && permissionStatus != PermissionStatus.DENIED,
            )
            db.sourceDao().upsert(updated)
            return updated to false
        }
        val sourceId = FileSupportClassifier.opaqueId("src", "${category.wireName}:$uriString")
        val created = SourceEntity(
            sourceId = sourceId,
            displayName = displayName.ifBlank { "Authorized Source" },
            category = category.wireName,
            uriString = uriString,
            grantedFlags = grantedFlags,
            permissionStatus = permissionStatus.wireName,
            createdAt = nowMs,
            lastSuccessfulScanAt = null,
            lastAttemptedScanAt = null,
            scanStatus = ScanStatus.IDLE.wireName,
            available = permissionStatus != PermissionStatus.REVOKED && permissionStatus != PermissionStatus.DENIED,
            fileCount = 0,
        )
        db.sourceDao().upsert(created)
        return created to true
    }

    fun listSources(): List<SourceEntity> {
        ensureInitialized()
        return db.sourceDao().listAll()
    }

    fun getSource(sourceId: String): SourceEntity? {
        ensureInitialized()
        return db.sourceDao().getById(sourceId)
    }

    fun indexSource(
        sourceId: String,
        jobType: String = "INCREMENTAL",
        cancellation: AtomicBoolean = AtomicBoolean(false),
        onProgress: ((job: IndexingJobEntity) -> Unit)? = null,
    ): IndexingJobEntity {
        ensureInitialized()
        val source = db.sourceDao().getById(sourceId)
            ?: throw IllegalArgumentException("Source not found: $sourceId")

        val jobId = "job_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val startMs = System.currentTimeMillis()
        var job = IndexingJobEntity(
            jobId = jobId,
            sourceId = sourceId,
            jobType = jobType,
            jobState = "RUNNING",
            progress = 0,
            filesDiscovered = 0,
            filesProcessed = 0,
            filesSkipped = 0,
            filesFailed = 0,
            retryCount = 0,
            createdAt = startMs,
            startedAt = startMs,
            completedAt = null,
            cancelled = false,
        )
        db.indexingJobDao().upsert(job)
        db.sourceDao().upsert(source.copy(scanStatus = ScanStatus.SCANNING.wireName, lastAttemptedScanAt = startMs))
        onProgress?.invoke(job)

        val category = SourceCategory.fromWireName(source.category) ?: SourceCategory.DOCUMENT
        val sourceRecord = SourceRecord(
            sourceId = source.sourceId,
            displayName = source.displayName,
            category = category,
            uriString = source.uriString,
            grantedFlags = source.grantedFlags,
            permissionStatus = PermissionStatus.fromWireName(source.permissionStatus),
            createdAt = source.createdAt,
            lastAccessAt = startMs,
            scanStatus = ScanStatus.SCANNING,
            fileCount = source.fileCount,
        )
        val perm = PermissionManager.verifySourcePermission(context, sourceRecord)
        if (perm == PermissionStatus.REVOKED || perm == PermissionStatus.DENIED) {
            db.runInTransaction {
                db.sourceDao().upsert(
                    source.copy(
                        permissionStatus = perm.wireName,
                        scanStatus = ScanStatus.FAILED.wireName,
                        available = false,
                        lastError = "Permission revoked or denied.",
                    ),
                )
                db.fileDao().markSourceFilesStatus(
                    sourceId,
                    IndexingState.PERMISSION_REVOKED,
                    AccessStatus.PERMISSION_REVOKED.wireName,
                )
                db.indexingErrorDao().insert(
                    IndexingErrorEntity(
                        jobId = jobId,
                        sourceId = sourceId,
                        fileId = null,
                        errorCode = "PERMISSION_REVOKED",
                        safeMessage = "Source permission was revoked.",
                        retryable = true,
                        createdAt = System.currentTimeMillis(),
                    ),
                )
                job = job.copy(jobState = "FAILED", completedAt = System.currentTimeMillis())
                db.indexingJobDao().update(job)
            }
            return job
        }

        val discovered = mutableListOf<DiscoveredFileRecord>()
        var scanCancelled = false
        when (category) {
            SourceCategory.FOLDER -> {
                val res = DocumentScanner.scanTreeUri(
                    context = context,
                    treeUri = Uri.parse(source.uriString),
                    sourceId = sourceId,
                    cancellation = cancellation,
                )
                discovered.addAll(res.files)
                scanCancelled = res.cancelled
            }
            SourceCategory.PHOTO_LIBRARY -> {
                val photos = PhotoLibraryScanner.scanMediaStoreImages(
                    context = context,
                    sourceId = sourceId,
                    permissionStatus = perm,
                    cancellation = cancellation,
                )
                discovered.addAll(photos)
                scanCancelled = cancellation.get()
            }
            SourceCategory.DOCUMENT -> {
                discovered.add(
                    DocumentScanner.inspectDocumentUri(
                        context = context,
                        uri = Uri.parse(source.uriString),
                        sourceId = sourceId,
                        category = SourceCategory.DOCUMENT,
                    ),
                )
            }
            SourceCategory.PHOTO_SELECTION -> {
                val existing = db.fileDao().listAllForSource(sourceId)
                for (item in existing) {
                    discovered.add(
                        DocumentScanner.inspectDocumentUri(
                            context = context,
                            uri = Uri.parse(item.uriString),
                            sourceId = sourceId,
                            category = SourceCategory.PHOTO_SELECTION,
                        ),
                    )
                }
            }
        }

        if (scanCancelled || cancellation.get()) {
            job = job.copy(
                jobState = "CANCELLED",
                filesDiscovered = discovered.size,
                completedAt = System.currentTimeMillis(),
                cancelled = true,
            )
            db.indexingJobDao().update(job)
            db.sourceDao().upsert(source.copy(scanStatus = ScanStatus.CANCELLED.wireName))
            return job
        }

        job = job.copy(filesDiscovered = discovered.size)
        db.indexingJobDao().update(job)
        onProgress?.invoke(job)

        val existingById = db.fileDao().listAllForSource(sourceId).associateBy { it.fileId }
        val seenIds = hashSetOf<String>()
        var processed = 0
        var skipped = 0
        var failed = 0
        val now = System.currentTimeMillis()

        for ((idx, item) in discovered.withIndex()) {
            if (cancellation.get()) {
                job = job.copy(
                    jobState = "CANCELLED",
                    filesProcessed = processed,
                    filesSkipped = skipped,
                    filesFailed = failed,
                    completedAt = System.currentTimeMillis(),
                    cancelled = true,
                )
                db.indexingJobDao().update(job)
                db.sourceDao().upsert(source.copy(scanStatus = ScanStatus.CANCELLED.wireName))
                return job
            }
            seenIds.add(item.fileId)
            val prev = existingById[item.fileId]

            if (item.isCloudOnly || item.accessStatus == AccessStatus.CLOUD_ONLY) {
                upsertFileEntity(item, prev, null, null, IndexingState.UNAVAILABLE, "CLOUD_ONLY", now)
                skipped++
                continue
            }
            if (item.accessStatus == AccessStatus.MISSING || item.accessStatus == AccessStatus.PERMISSION_REVOKED) {
                val state = if (item.accessStatus == AccessStatus.MISSING) IndexingState.UNAVAILABLE else IndexingState.PERMISSION_REVOKED
                upsertFileEntity(item, prev, null, null, state, item.accessStatus.wireName, now)
                failed++
                continue
            }

            // Unchanged fast-path when size + modifiedAt match and hash already recorded
            val unchangedSignal = prev != null &&
                prev.sizeBytes == item.sizeBytes &&
                prev.modifiedAt == item.modifiedAt &&
                item.modifiedAt > 0L &&
                prev.contentHash != null &&
                prev.indexingStatus in setOf(
                    IndexingState.METADATA_INDEXED,
                    IndexingState.CONTENT_EXTRACTED,
                    IndexingState.READY_FOR_EMBEDDING,
                )

            if (unchangedSignal && prev != null) {
                val updatedPrev = prev.copy(lastObservedAt = now, displayName = item.displayName)
                db.fileDao().upsert(updatedPrev)
                if (prev.displayName != item.displayName) {
                    searchIndexRepo.indexFile(updatedPrev)
                }
                skipped++
            } else {
                when (val hashRes = ContentHasher.hashContentUri(
                    context = context,
                    uri = Uri.parse(item.uriString),
                    expectedSizeBytes = item.sizeBytes,
                    cancellation = cancellation,
                )) {
                    is HashResult.Success -> {
                        val sha = hashRes.sha256
                        if (prev?.contentHash != null && prev.contentHash != sha) {
                            PreviewManager.invalidateFile(context, item.fileId)
                        }
                        val contentId = "cnt_${sha.take(24)}"
                        val existingContent = db.contentDao().findByHash(sha)
                        if (existingContent == null) {
                            db.contentDao().insertIfAbsent(
                                ContentEntity(
                                    contentId = contentId,
                                    sha256 = sha,
                                    sizeBytes = hashRes.bytesRead,
                                    processingState = IndexingState.METADATA_INDEXED,
                                    extractionVersion = 1,
                                    metadataJson = "{}",
                                    createdAt = now,
                                    updatedAt = now,
                                ),
                            )
                        }
                        var indexingStatus = IndexingState.METADATA_INDEXED
                        var extractionStatus = "METADATA_ONLY"
                        if (item.extension.lowercase() in setOf("txt", "md", "markdown", "csv", "json", "log", "tsv") && hashRes.bytesRead <= 256 * 1024) {
                            val extracted = extractBasicTextChunksIfNeeded(item, contentId, now)
                            if (extracted) {
                                indexingStatus = IndexingState.CONTENT_EXTRACTED
                                extractionStatus = "CHUNKS_EXTRACTED"
                            }
                        }
                        val savedEntity = upsertFileEntity(item, prev, sha, contentId, indexingStatus, extractionStatus, now)
                        searchIndexRepo.indexFile(savedEntity)
                        processed++
                    }
                    is HashResult.Failure -> {
                        if (hashRes.code == "CANCELLED") {
                            job = job.copy(
                                jobState = "CANCELLED",
                                filesProcessed = processed,
                                filesSkipped = skipped,
                                filesFailed = failed,
                                completedAt = System.currentTimeMillis(),
                                cancelled = true,
                            )
                            db.indexingJobDao().update(job)
                            return job
                        }
                        upsertFileEntity(item, prev, prev?.contentHash, prev?.contentId, IndexingState.FAILED, "FAILED", now, hashRes.code)
                        db.indexingErrorDao().insert(
                            IndexingErrorEntity(
                                jobId = jobId,
                                sourceId = sourceId,
                                fileId = item.fileId,
                                errorCode = hashRes.code,
                                safeMessage = hashRes.message,
                                retryable = hashRes.retryable,
                                createdAt = System.currentTimeMillis(),
                            ),
                        )
                        failed++
                    }
                }
            }

            if ((idx + 1) % 20 == 0 || idx + 1 == discovered.size) {
                val pct = if (discovered.isEmpty()) 100 else ((idx + 1) * 100) / discovered.size
                job = job.copy(progress = pct, filesProcessed = processed, filesSkipped = skipped, filesFailed = failed)
                db.indexingJobDao().update(job)
                onProgress?.invoke(job)
            }
        }

        // Only delete missing files when full scan completed without cancellation
        val deletedIds = existingById.keys.filter { it !in seenIds }
        db.runInTransaction {
            if (deletedIds.isNotEmpty()) {
                deletedIds.forEach { PreviewManager.invalidateFile(context, it) }
                deletedIds.chunked(200).forEach { batch -> db.fileDao().deleteByIds(batch) }
                db.contentDao().deleteOrphanedContents()
            }
            val doneMs = System.currentTimeMillis()
            db.sourceDao().upsert(
                source.copy(
                    permissionStatus = perm.wireName,
                    lastSuccessfulScanAt = doneMs,
                    lastAttemptedScanAt = doneMs,
                    scanStatus = ScanStatus.COMPLETED.wireName,
                    available = true,
                    fileCount = discovered.size,
                    lastError = null,
                    lastReconciledAt = doneMs,
                ),
            )
            job = job.copy(
                jobState = "COMPLETED",
                progress = 100,
                filesDiscovered = discovered.size,
                filesProcessed = processed,
                filesSkipped = skipped,
                filesFailed = failed,
                completedAt = doneMs,
            )
            db.indexingJobDao().update(job)
        }
        onProgress?.invoke(job)
        return job
    }

    private fun extractBasicTextChunksIfNeeded(
        item: DiscoveredFileRecord,
        contentId: String,
        now: Long,
    ): Boolean {
        if (db.chunkDao().listByContentId(contentId).isNotEmpty()) return true
        val uri = runCatching { Uri.parse(item.uriString) }.getOrNull() ?: return false
        return try {
            val stream = context.contentResolver.openInputStream(uri) ?: return false
            val text = stream.use { it.readBytes().toString(Charsets.UTF_8) }
            val normalized = Normalizer.normalize(text, Normalizer.Form.NFC).trim()
            if (normalized.isEmpty()) return false
            val chunkSize = 850
            val chunks = mutableListOf<DocumentChunkEntity>()
            var offset = 0
            var seq = 0
            while (offset < normalized.length && seq < 50) {
                val end = (offset + chunkSize).coerceAtMost(normalized.length)
                val slice = normalized.substring(offset, end)
                chunks.add(
                    DocumentChunkEntity(
                        chunkId = "${contentId}_$seq",
                        contentId = contentId,
                        chunkSequence = seq,
                        pageNumber = null,
                        unicodeText = slice,
                        startOffset = offset,
                        endOffset = end,
                        languageMetadata = null,
                        chunkingVersion = 1,
                        extractedAt = now,
                    ),
                )
                offset = end
                seq++
            }
            if (chunks.isNotEmpty()) {
                db.chunkDao().upsertAll(chunks)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun upsertFileEntity(
        item: DiscoveredFileRecord,
        prev: FileEntity?,
        contentHash: String?,
        contentId: String?,
        indexingStatus: String,
        extractionStatus: String,
        now: Long,
        errorStatus: String? = null,
    ): FileEntity {
        val entity = FileEntity(
            fileId = item.fileId,
            sourceId = item.sourceId,
            nativeDocumentId = null,
            uriString = item.uriString,
            displayName = item.displayName,
            extension = item.extension,
            mimeType = item.mimeType,
            category = item.sourceCategory.wireName,
            sizeBytes = item.sizeBytes,
            modifiedAt = item.modifiedAt,
            firstDiscoveredAt = prev?.firstDiscoveredAt ?: now,
            lastObservedAt = now,
            contentHash = contentHash,
            contentId = contentId,
            accessStatus = item.accessStatus.wireName,
            indexingStatus = indexingStatus,
            processingVersion = 1,
            extractionStatus = extractionStatus,
            errorStatus = errorStatus,
            width = item.width,
            height = item.height,
            orientation = item.orientation,
            albumName = item.albumName,
            isCloudOnly = item.isCloudOnly,
        )
        db.fileDao().upsert(entity)
        return entity
    }

    fun removeSource(sourceId: String): SourceEntity? {
        ensureInitialized()
        val source = db.sourceDao().getById(sourceId) ?: return null
        val files = db.fileDao().listAllForSource(sourceId)
        files.forEach { PreviewManager.invalidateFile(context, it.fileId) }
        db.runInTransaction {
            db.sourceDao().deleteById(sourceId)
            db.contentDao().deleteOrphanedContents()
            db.indexingErrorDao().deleteBySource(sourceId)
        }
        val otherRefs = db.sourceDao().countOtherSourcesForUri(source.uriString, sourceId)
        if (otherRefs == 0) {
            runCatching {
                val uri = Uri.parse(source.uriString)
                context.contentResolver.releasePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        }
        return source
    }

    fun getLibraryStatistics(): LibraryStatistics {
        ensureInitialized()
        val sources = db.sourceDao().listAll()
        val lastScan = sources.mapNotNull { it.lastSuccessfulScanAt }.maxOrNull()
        val processed = db.fileDao().countByIndexingStatus(IndexingState.METADATA_INDEXED) +
            db.fileDao().countByIndexingStatus(IndexingState.CONTENT_EXTRACTED) +
            db.fileDao().countByIndexingStatus(IndexingState.READY_FOR_EMBEDDING)
        val pending = db.fileDao().countByIndexingStatus(IndexingState.DISCOVERED) +
            db.fileDao().countByIndexingStatus(IndexingState.QUEUED) +
            db.fileDao().countByIndexingStatus(IndexingState.PROCESSING)
        val unavailable = db.fileDao().countByIndexingStatus(IndexingState.UNAVAILABLE) +
            db.fileDao().countByIndexingStatus(IndexingState.PERMISSION_REVOKED)
        return LibraryStatistics(
            totalSources = sources.size,
            totalDiscoveredFiles = db.fileDao().countAll(),
            totalIndexedMetadata = processed,
            totalDocuments = db.fileDao().countDocuments(),
            totalImages = db.fileDao().countImages(),
            duplicateContentGroups = db.fileDao().countDuplicateHashGroups(),
            pendingFiles = pending,
            processedFiles = processed,
            failedFiles = db.fileDao().countByIndexingStatus(IndexingState.FAILED),
            unavailableFiles = unavailable,
            lastSuccessfulScanAt = lastScan,
        )
    }

    fun getDatabaseSizeBytes(): Long {
        val dbFile: File = context.getDatabasePath(LifeLensDatabase.DATABASE_NAME)
        val walFile = File("${dbFile.path}-wal")
        val shmFile = File("${dbFile.path}-shm")
        return (if (dbFile.exists()) dbFile.length() else 0L) +
            (if (walFile.exists()) walFile.length() else 0L) +
            (if (shmFile.exists()) shmFile.length() else 0L)
    }
}
