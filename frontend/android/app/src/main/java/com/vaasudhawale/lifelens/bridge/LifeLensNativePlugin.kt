package com.vaasudhawale.lifelens.bridge

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.result.ActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.getcapacitor.JSArray
import com.getcapacitor.JSObject
import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.annotation.ActivityCallback
import com.getcapacitor.annotation.CapacitorPlugin
import com.getcapacitor.annotation.Permission
import com.getcapacitor.annotation.PermissionCallback
import com.vaasudhawale.lifelens.database.FileEntity
import com.vaasudhawale.lifelens.database.IndexingJobEntity
import com.vaasudhawale.lifelens.database.LifeLensDatabase
import com.vaasudhawale.lifelens.database.SourceEntity
import com.vaasudhawale.lifelens.documents.DocumentScanner
import com.vaasudhawale.lifelens.embeddings.EmbeddingEngine
import com.vaasudhawale.lifelens.embeddings.EmbeddingPipeline
import com.vaasudhawale.lifelens.embeddings.EmbeddingWorker
import com.vaasudhawale.lifelens.embeddings.ModelManager
import com.vaasudhawale.lifelens.extraction.DocumentExtractionPipeline
import com.vaasudhawale.lifelens.extraction.ExtractionWorker
import com.vaasudhawale.lifelens.federated.FederatedSearchCoordinator
import com.vaasudhawale.lifelens.federated.FederatedSearchFilters
import com.vaasudhawale.lifelens.federated.FederatedSearchRequest
import com.vaasudhawale.lifelens.federated.FederatedSearchResponse
import com.vaasudhawale.lifelens.federated.FederatedSearchResult
import com.vaasudhawale.lifelens.federated.SearchScope
import com.vaasudhawale.lifelens.networking.CredentialStore
import com.vaasudhawale.lifelens.networking.LaptopConnectionState
import com.vaasudhawale.lifelens.networking.SecureLaptopClient
import com.vaasudhawale.lifelens.ocr.OfflineOcrEngine
import com.vaasudhawale.lifelens.offline.OfflineCacheManager
import com.vaasudhawale.lifelens.offline.OfflineSyncManager
import com.vaasudhawale.lifelens.offline.OfflineSyncSettings
import com.vaasudhawale.lifelens.indexing.IndexingRepository
import com.vaasudhawale.lifelens.indexing.IndexingState
import com.vaasudhawale.lifelens.indexing.IndexingWorker
import com.vaasudhawale.lifelens.media.PhotoLibraryScanner
import com.vaasudhawale.lifelens.permissions.PermissionManager
import com.vaasudhawale.lifelens.previews.PreviewManager
import com.vaasudhawale.lifelens.previews.PreviewPayload
import com.vaasudhawale.lifelens.search.LocalSearchEngine
import com.vaasudhawale.lifelens.search.LocalSearchFilters
import com.vaasudhawale.lifelens.search.LocalSearchMode
import com.vaasudhawale.lifelens.search.LocalSearchRequest
import com.vaasudhawale.lifelens.search.LocalSearchResponse
import com.vaasudhawale.lifelens.search.QueryProcessor
import com.vaasudhawale.lifelens.search.SearchSortOrder
import com.vaasudhawale.lifelens.search.VisualSearchEngine
import com.vaasudhawale.lifelens.visual.VisualEmbeddingEngine
import com.vaasudhawale.lifelens.visual.VisualEmbeddingPipeline
import com.vaasudhawale.lifelens.visual.VisualEmbeddingWorker
import com.vaasudhawale.lifelens.storage.AccessStatus
import com.vaasudhawale.lifelens.storage.AppPrivateStorage
import com.vaasudhawale.lifelens.storage.DiscoveredFileRecord
import com.vaasudhawale.lifelens.storage.FileSupportClassifier
import com.vaasudhawale.lifelens.storage.PermissionStatus
import com.vaasudhawale.lifelens.storage.ScanStatus
import com.vaasudhawale.lifelens.storage.SourceCategory
import com.vaasudhawale.lifelens.storage.SourceRecord
import com.vaasudhawale.lifelens.storage.SourceRegistry
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@CapacitorPlugin(
    name = "LifeLensNative",
    permissions = [
        Permission(strings = [Manifest.permission.READ_MEDIA_IMAGES], alias = "photos"),
        Permission(strings = [Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED], alias = "photosPartial"),
        Permission(strings = [Manifest.permission.READ_EXTERNAL_STORAGE], alias = "legacyStorage"),
    ],
)
class LifeLensNativePlugin : Plugin() {

    private val executor = Executors.newFixedThreadPool(2)
    private val activeScans = ConcurrentHashMap<String, AtomicBoolean>()
    private val activeSearchToken = java.util.concurrent.atomic.AtomicReference<AtomicBoolean?>(null)
    private val db: LifeLensDatabase by lazy { LifeLensDatabase.getInstance(context) }
    private val repo: IndexingRepository by lazy { IndexingRepository(context, db).apply { ensureInitialized() } }

    @PluginMethod
    fun getPlatformCapabilities(call: PluginCall) {
        val includeStorageCheck = call.getBoolean("includeStorageCheck", true) ?: true
        val appVersion = resolveAppVersion()
        val storageAvailable = if (includeStorageCheck) AppPrivateStorage.isWritable(context) else false

        val modelInstalled = ModelManager.getInstalledState(context).installed
        val visualInstalled = ModelManager.getVisualInstalledState(context).installed
        val features = JSObject().apply {
            put("exactSearch", true)
            put("keywordSearch", true)
            put("semanticSearch", modelInstalled)
            put("hybridSearch", modelInstalled || visualInstalled)
            put("visualSearch", visualInstalled)
            put("remoteLaptop", false)
            put("localIndexing", true)
            put("documentAccess", true)
            put("folderAccess", true)
            put("photoPicker", true)
            put("photoLibrary", true)
            put("nativePreviews", true)
            put("roomDatabase", true)
            put("contentHashing", true)
            put("incrementalIndexing", true)
            put("lexicalSearch", true)
        }

        val result = JSObject().apply {
            put("platform", "ANDROID_NATIVE")
            put("androidVersion", Build.VERSION.RELEASE ?: "unknown")
            put("sdkInt", Build.VERSION.SDK_INT)
            put("appVersion", appVersion)
            put("nativeEngineAvailable", modelInstalled)
            put("localStorageAvailable", storageAvailable)
            put("photoPermissionStatus", PermissionManager.photoLibraryPermissionStatus(context).wireName)
            put("supportedFeatures", features)
        }
        call.resolve(result)
    }

    @PluginMethod
    fun pickDocuments(call: PluginCall) {
        val multiple = call.getBoolean("multiple", true) ?: true
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(call, intent, "handlePickDocumentsResult")
    }

    @ActivityCallback
    private fun handlePickDocumentsResult(call: PluginCall?, result: ActivityResult) {
        if (call == null) return
        if (result.resultCode != Activity.RESULT_OK || result.data == null) {
            call.resolve(JSObject().apply { put("cancelled", true); put("sources", JSArray()) })
            return
        }
        val uris = extractUris(result.data!!)
        if (uris.isEmpty()) {
            call.resolve(JSObject().apply { put("cancelled", true); put("sources", JSArray()) })
            return
        }

        executor.execute {
            val addedSources = JSArray()
            for (uri in uris) {
                val perm = PermissionManager.takePersistableReadPermission(context, uri)
                val inspected = DocumentScanner.inspectDocumentUri(context, uri, "pending", SourceCategory.DOCUMENT)
                val (source, isNew) = repo.addOrUpdateSource(
                    displayName = inspected.displayName,
                    category = SourceCategory.DOCUMENT,
                    uriString = uri.toString(),
                    grantedFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    permissionStatus = perm,
                )
                repo.indexSource(source.sourceId, jobType = "DOCUMENT_ADD")
                val latest = repo.getSource(source.sourceId) ?: source
                addedSources.put(latest.toPublicJson())
                if (isNew) {
                    notifyListeners("sourceAdded", JSObject().apply { put("source", latest.toPublicJson()) })
                }
            }
            call.resolve(JSObject().apply { put("cancelled", false); put("sources", addedSources) })
        }
    }

    @PluginMethod
    fun pickFolder(call: PluginCall) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION,
            )
        }
        startActivityForResult(call, intent, "handlePickFolderResult")
    }

    @ActivityCallback
    private fun handlePickFolderResult(call: PluginCall?, result: ActivityResult) {
        if (call == null) return
        val treeUri = result.data?.data
        if (result.resultCode != Activity.RESULT_OK || treeUri == null) {
            call.resolve(JSObject().apply { put("cancelled", true) })
            return
        }

        executor.execute {
            val perm = PermissionManager.takePersistableReadPermission(context, treeUri)
            val displayName = DocumentScanner.resolveTreeDisplayName(context, treeUri)
            val (source, isNew) = repo.addOrUpdateSource(
                displayName = displayName,
                category = SourceCategory.FOLDER,
                uriString = treeUri.toString(),
                grantedFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION,
                permissionStatus = perm,
            )
            if (isNew) {
                notifyListeners("sourceAdded", JSObject().apply { put("source", source.toPublicJson()) })
            }
            call.resolve(JSObject().apply {
                put("cancelled", false)
                put("source", source.toPublicJson())
            })
        }
    }

    @PluginMethod
    fun pickPhotos(call: PluginCall) {
        val multiple = call.getBoolean("multiple", true) ?: true
        val request = PickVisualMediaRequest.Builder()
            .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly)
            .build()
        val intent = if (multiple) {
            ActivityResultContracts.PickMultipleVisualMedia(50).createIntent(context, request)
        } else {
            ActivityResultContracts.PickVisualMedia().createIntent(context, request)
        }
        startActivityForResult(call, intent, "handlePickPhotosResult")
    }

    @ActivityCallback
    private fun handlePickPhotosResult(call: PluginCall?, result: ActivityResult) {
        if (call == null) return
        if (result.resultCode != Activity.RESULT_OK || result.data == null) {
            call.resolve(JSObject().apply { put("cancelled", true) })
            return
        }
        val uris = extractUris(result.data!!)
        if (uris.isEmpty()) {
            call.resolve(JSObject().apply { put("cancelled", true) })
            return
        }

        executor.execute {
            val batchKey = "photo_selection:${System.currentTimeMillis()}"
            val (source, _) = repo.addOrUpdateSource(
                displayName = "Selected Photos (${uris.size})",
                category = SourceCategory.PHOTO_SELECTION,
                uriString = "lifelens://$batchKey",
                grantedFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION,
                permissionStatus = PermissionStatus.TEMPORARY,
            )
            uris.forEach { uri -> PermissionManager.takePersistableReadPermission(context, uri) }
            val files = PhotoLibraryScanner.inspectPhotoPickerUris(context, uris, source.sourceId)
            val now = System.currentTimeMillis()
            db.fileDao().upsertAll(files.map { it.toFileEntity(now) })
            repo.indexSource(source.sourceId, jobType = "PHOTO_PICK")
            val updated = repo.getSource(source.sourceId) ?: source
            notifyListeners("sourceAdded", JSObject().apply { put("source", updated.toPublicJson()) })
            call.resolve(JSObject().apply {
                put("cancelled", false)
                put("source", updated.toPublicJson())
                put("selectedCount", files.size)
            })
        }
    }

    @PluginMethod
    fun requestPhotoLibraryAccess(call: PluginCall) {
        val currentStatus = PermissionManager.photoLibraryPermissionStatus(context)
        if (currentStatus == PermissionStatus.GRANTED) {
            val source = ensurePhotoLibrarySource(currentStatus)
            call.resolve(JSObject().apply {
                put("permissionStatus", currentStatus.wireName)
                put("source", source.toPublicJson())
            })
            return
        }

        val aliases = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf("photos", "photosPartial")
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf("photos")
            else -> arrayOf("legacyStorage")
        }
        requestPermissionForAliases(aliases, call, "handlePhotoPermissionCallback")
    }

    @PermissionCallback
    private fun handlePhotoPermissionCallback(call: PluginCall) {
        val status = PermissionManager.photoLibraryPermissionStatus(context)
        val source = if (status == PermissionStatus.GRANTED || status == PermissionStatus.PARTIAL) {
            ensurePhotoLibrarySource(status)
        } else {
            null
        }
        notifyListeners("permissionChanged", JSObject().apply {
            put("permissionStatus", status.wireName)
            if (source != null) put("source", source.toPublicJson())
        })
        call.resolve(JSObject().apply {
            put("permissionStatus", status.wireName)
            if (source != null) put("source", source.toPublicJson())
        })
    }

    private fun ensurePhotoLibrarySource(status: PermissionStatus): SourceEntity {
        val (source, _) = repo.addOrUpdateSource(
            displayName = if (status == PermissionStatus.PARTIAL) "Photo Library (Selected)" else "Photo Library",
            category = SourceCategory.PHOTO_LIBRARY,
            uriString = "mediastore://images",
            grantedFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION,
            permissionStatus = status,
        )
        return source
    }

    @PluginMethod
    fun listSources(call: PluginCall) {
        executor.execute {
            val arr = JSArray()
            repo.listSources().forEach { arr.put(it.toPublicJson()) }
            call.resolve(JSObject().apply { put("sources", arr) })
        }
    }

    @PluginMethod
    fun scanSource(call: PluginCall) {
        val sourceId = validateSourceId(call) ?: return
        runIndexingForSource(call, sourceId, "MANUAL_SCAN")
    }

    @PluginMethod
    fun startIndexing(call: PluginCall) {
        val sourceId = call.getString("sourceId")?.trim()
        val background = call.getBoolean("background", false) ?: false
        if (sourceId != null && (!sourceId.startsWith("src_") || sourceId.length > 64)) {
            call.reject("Invalid sourceId.", "INVALID_PARAM")
            return
        }
        if (background) {
            IndexingWorker.enqueueSourceIndexing(context, sourceId, "BACKGROUND")
            call.resolve(JSObject().apply { put("queued", true); put("sourceId", sourceId) })
            return
        }
        if (sourceId != null) {
            runIndexingForSource(call, sourceId, "INCREMENTAL")
        } else {
            executor.execute {
                val jobs = JSArray()
                for (src in repo.listSources()) {
                    val cancel = AtomicBoolean(false)
                    activeScans[src.sourceId] = cancel
                    try {
                        val job = repo.indexSource(src.sourceId, "FULL_REFRESH", cancel) { progressJob ->
                            notifyListeners("scanProgress", progressJob.toPublicJson())
                        }
                        jobs.put(job.toPublicJson())
                    } finally {
                        activeScans.remove(src.sourceId, cancel)
                    }
                }
                notifyListeners("scanCompleted", JSObject().apply { put("allSources", true) })
                call.resolve(JSObject().apply { put("jobs", jobs) })
            }
        }
    }

    @PluginMethod
    fun cancelIndexing(call: PluginCall) {
        val sourceId = call.getString("sourceId")?.trim()
        if (sourceId != null) {
            activeScans[sourceId]?.set(true)
            IndexingWorker.cancelSourceIndexing(context, sourceId)
        } else {
            activeScans.values.forEach { it.set(true) }
            IndexingWorker.cancelSourceIndexing(context, null)
        }
        call.resolve(JSObject().apply { put("cancelled", true) })
    }

    @PluginMethod
    fun refreshIndex(call: PluginCall) {
        startIndexing(call)
    }

    @PluginMethod
    fun retryFailedFiles(call: PluginCall) {
        executor.execute {
            val failedSources = db.fileDao().listFailed().map { it.sourceId }.distinct()
            val jobs = JSArray()
            for (sid in failedSources) {
                val job = repo.indexSource(sid, jobType = "RETRY_FAILED")
                jobs.put(job.toPublicJson())
            }
            call.resolve(JSObject().apply { put("retriedSources", failedSources.size); put("jobs", jobs) })
        }
    }

    private fun runIndexingForSource(call: PluginCall, sourceId: String, jobType: String) {
        if (repo.getSource(sourceId) == null) {
            call.reject("Source not found.", "NOT_FOUND")
            return
        }
        val cancellation = AtomicBoolean(false)
        activeScans[sourceId]?.set(true)
        activeScans[sourceId] = cancellation

        executor.execute {
            try {
                notifyListeners("scanStarted", JSObject().apply { put("sourceId", sourceId) })
                val job = repo.indexSource(sourceId, jobType = jobType, cancellation = cancellation) { progressJob ->
                    notifyListeners("scanProgress", JSObject().apply {
                        put("sourceId", sourceId)
                        put("scannedCount", progressJob.filesProcessed + progressJob.filesSkipped)
                        put("progress", progressJob.progress)
                    })
                }
                val updated = repo.getSource(sourceId)
                when (job.jobState) {
                    "CANCELLED" -> notifyListeners("scanCancelled", JSObject().apply { put("sourceId", sourceId) })
                    "FAILED" -> notifyListeners("scanFailed", JSObject().apply { put("sourceId", sourceId) })
                    else -> notifyListeners("scanCompleted", JSObject().apply {
                        put("sourceId", sourceId)
                        put("fileCount", job.filesDiscovered)
                    })
                }
                call.resolve(JSObject().apply {
                    if (updated != null) put("source", updated.toPublicJson())
                    put("job", job.toPublicJson())
                })
            } catch (_: Exception) {
                notifyListeners("scanFailed", JSObject().apply { put("sourceId", sourceId) })
                call.reject("Indexing failed.", "SCAN_ERROR")
            } finally {
                activeScans.remove(sourceId, cancellation)
            }
        }
    }

    @PluginMethod
    fun cancelScan(call: PluginCall) {
        val sourceId = validateSourceId(call) ?: return
        val token = activeScans[sourceId]
        token?.set(true)
        IndexingWorker.cancelSourceIndexing(context, sourceId)
        call.resolve(JSObject().apply { put("cancelled", token != null) })
    }

    @PluginMethod
    fun listSourceFiles(call: PluginCall) {
        val sourceId = validateSourceId(call) ?: return
        val offset = (call.getInt("offset") ?: 0).coerceAtLeast(0)
        val limit = (call.getInt("limit") ?: 100).coerceIn(1, 500)
        executor.execute {
            val files = db.fileDao().listBySource(sourceId, limit, offset)
            val total = db.fileDao().countBySource(sourceId)
            val arr = JSArray()
            files.forEach { arr.put(it.toPublicJson()) }
            call.resolve(JSObject().apply {
                put("files", arr)
                put("total", total)
                put("offset", offset)
                put("limit", limit)
            })
        }
    }

    @PluginMethod
    fun getIndexedFiles(call: PluginCall) {
        val offset = (call.getInt("offset") ?: 0).coerceAtLeast(0)
        val limit = (call.getInt("limit") ?: 100).coerceIn(1, 500)
        executor.execute {
            val files = db.fileDao().listAll(limit, offset)
            val total = db.fileDao().countAll()
            val arr = JSArray()
            files.forEach { arr.put(it.toPublicJson()) }
            call.resolve(JSObject().apply {
                put("files", arr)
                put("total", total)
                put("offset", offset)
                put("limit", limit)
            })
        }
    }

    @PluginMethod
    fun getLibraryStatistics(call: PluginCall) {
        executor.execute {
            val stats = repo.getLibraryStatistics()
            val cache = PreviewManager.getCacheStatus(context)
            call.resolve(JSObject().apply {
                put("totalSources", stats.totalSources)
                put("totalDiscoveredFiles", stats.totalDiscoveredFiles)
                put("totalIndexedMetadata", stats.totalIndexedMetadata)
                put("totalDocuments", stats.totalDocuments)
                put("totalImages", stats.totalImages)
                put("duplicateContentGroups", stats.duplicateContentGroups)
                put("pendingFiles", stats.pendingFiles)
                put("processedFiles", stats.processedFiles)
                put("failedFiles", stats.failedFiles)
                put("unavailableFiles", stats.unavailableFiles)
                put("databaseSizeBytes", repo.getDatabaseSizeBytes())
                put("previewCacheSizeBytes", cache.totalBytes)
                if (stats.lastSuccessfulScanAt != null) put("lastSuccessfulScanAt", stats.lastSuccessfulScanAt)
            })
        }
    }

    @PluginMethod
    fun getIndexingStatus(call: PluginCall) {
        executor.execute {
            val active = db.indexingJobDao().listActiveOrInterrupted()
            val recent = db.indexingJobDao().listRecent(1).firstOrNull()
            call.resolve(JSObject().apply {
                put("activeCount", active.size)
                put("isIndexing", active.isNotEmpty() || activeScans.isNotEmpty())
                if (recent != null) put("latestJob", recent.toPublicJson())
            })
        }
    }

    @PluginMethod
    fun getIndexingJobs(call: PluginCall) {
        val limit = (call.getInt("limit") ?: 20).coerceIn(1, 100)
        executor.execute {
            val arr = JSArray()
            db.indexingJobDao().listRecent(limit).forEach { arr.put(it.toPublicJson()) }
            call.resolve(JSObject().apply { put("jobs", arr) })
        }
    }

    @PluginMethod
    fun getIndexingErrors(call: PluginCall) {
        val limit = (call.getInt("limit") ?: 50).coerceIn(1, 200)
        executor.execute {
            val arr = JSArray()
            db.indexingErrorDao().listRecent(limit).forEach { err ->
                arr.put(JSObject().apply {
                    put("errorId", err.errorId)
                    if (err.jobId != null) put("jobId", err.jobId)
                    if (err.sourceId != null) put("sourceId", err.sourceId)
                    if (err.fileId != null) put("fileId", err.fileId)
                    put("errorCode", err.errorCode)
                    put("message", err.safeMessage)
                    put("retryable", err.retryable)
                    put("createdAt", err.createdAt)
                })
            }
            call.resolve(JSObject().apply { put("errors", arr) })
        }
    }

    @PluginMethod
    fun getStorageUsage(call: PluginCall) {
        executor.execute {
            val cache = PreviewManager.getCacheStatus(context)
            call.resolve(JSObject().apply {
                put("databaseSizeBytes", repo.getDatabaseSizeBytes())
                put("previewCacheBytes", cache.totalBytes)
                put("previewCacheEntries", cache.entryCount)
                put("previewCacheMaxBytes", cache.maxBytes)
            })
        }
    }

    @PluginMethod
    fun getDatabaseHealth(call: PluginCall) {
        executor.execute {
            val open = db.openHelper.readableDatabase.isOpen
            call.resolve(JSObject().apply {
                put("healthy", open)
                put("schemaVersion", 2)
                put("sourcesCount", db.sourceDao().listAll().size)
                put("filesCount", db.fileDao().countAll())
                put("contentsCount", db.contentDao().countAll())
            })
        }
    }

    @PluginMethod
    fun getFileMetadata(call: PluginCall) {
        val fileId = validateFileId(call) ?: return
        executor.execute {
            val record = db.fileDao().getById(fileId)
            if (record == null) {
                call.reject("File not found.", "NOT_FOUND")
                return@execute
            }
            call.resolve(JSObject().apply { put("file", record.toPublicJson()) })
        }
    }

    @PluginMethod
    fun getThumbnail(call: PluginCall) {
        val fileId = validateFileId(call) ?: return
        executor.execute {
            val registry = snapshotRegistryForFile(fileId)
            when (val payload = PreviewManager.getThumbnail(context, registry, fileId)) {
                is PreviewPayload.ImageData -> call.resolve(JSObject().apply {
                    put("kind", "image")
                    put("dataUrl", payload.dataUrl)
                    put("width", payload.width)
                    put("height", payload.height)
                    put("fromCache", payload.fromCache)
                })
                is PreviewPayload.Unavailable -> call.resolve(JSObject().apply {
                    put("kind", "unavailable")
                    put("code", payload.code)
                    put("message", payload.message)
                })
                is PreviewPayload.TextData -> call.resolve(JSObject().apply {
                    put("kind", "unavailable")
                    put("code", "NOT_IMAGE")
                    put("message", "No thumbnail for text files.")
                })
            }
        }
    }

    @PluginMethod
    fun getPreview(call: PluginCall) {
        val fileId = validateFileId(call) ?: return
        executor.execute {
            val registry = snapshotRegistryForFile(fileId)
            when (val payload = PreviewManager.getPreview(context, registry, fileId)) {
                is PreviewPayload.ImageData -> call.resolve(JSObject().apply {
                    put("kind", "image")
                    put("dataUrl", payload.dataUrl)
                    put("width", payload.width)
                    put("height", payload.height)
                    put("fromCache", payload.fromCache)
                })
                is PreviewPayload.TextData -> call.resolve(JSObject().apply {
                    put("kind", "text")
                    put("text", payload.text)
                    put("truncated", payload.truncated)
                })
                is PreviewPayload.Unavailable -> call.resolve(JSObject().apply {
                    put("kind", "unavailable")
                    put("code", payload.code)
                    put("message", payload.message)
                })
            }
        }
    }

    private fun snapshotRegistryForFile(fileId: String): SourceRegistry {
        val tmpFile = File(context.cacheDir, "preview_lookup_${Thread.currentThread().id}.json")
        val reg = SourceRegistry(tmpFile)
        val file = db.fileDao().getById(fileId)
        val src = file?.let { db.sourceDao().getById(it.sourceId) }
        if (src != null && file != null) {
            val cat = SourceCategory.fromWireName(src.category) ?: SourceCategory.DOCUMENT
            val perm = PermissionStatus.fromWireName(src.permissionStatus)
            val (addedSrc, _) = reg.addOrUpdateSource(src.displayName, cat, src.uriString, src.grantedFlags, perm, src.createdAt)
            val support = FileSupportClassifier.classify(file.displayName, file.mimeType)
            reg.replaceSourceFiles(
                addedSrc.sourceId,
                listOf(
                    DiscoveredFileRecord(
                        fileId = file.fileId,
                        sourceId = addedSrc.sourceId,
                        sourceCategory = cat,
                        displayName = file.displayName,
                        extension = file.extension,
                        mimeType = file.mimeType,
                        sizeBytes = file.sizeBytes,
                        modifiedAt = file.modifiedAt,
                        accessStatus = AccessStatus.fromWireName(file.accessStatus),
                        previewAvailable = support.previewAvailable,
                        extractionSupported = support.extractionSupported,
                        isCloudOnly = file.isCloudOnly,
                        uriString = file.uriString,
                        width = file.width,
                        height = file.height,
                        orientation = file.orientation,
                        albumName = file.albumName,
                    ),
                ),
            )
        }
        tmpFile.delete()
        return reg
    }

    @PluginMethod
    fun refreshPermissions(call: PluginCall) {
        executor.execute {
            val updated = JSArray()
            for (src in repo.listSources()) {
                val cat = SourceCategory.fromWireName(src.category) ?: SourceCategory.DOCUMENT
                val nextStatus = PermissionManager.verifySourcePermission(
                    context,
                    SourceRecord(
                        sourceId = src.sourceId,
                        displayName = src.displayName,
                        category = cat,
                        uriString = src.uriString,
                        grantedFlags = src.grantedFlags,
                        permissionStatus = PermissionStatus.fromWireName(src.permissionStatus),
                        createdAt = src.createdAt,
                        lastAccessAt = src.lastAttemptedScanAt ?: src.createdAt,
                        scanStatus = ScanStatus.fromWireName(src.scanStatus),
                        fileCount = src.fileCount,
                    ),
                )
                if (nextStatus.wireName != src.permissionStatus) {
                    val nextEntity = src.copy(
                        permissionStatus = nextStatus.wireName,
                        available = nextStatus != PermissionStatus.REVOKED && nextStatus != PermissionStatus.DENIED,
                    )
                    db.sourceDao().upsert(nextEntity)
                    notifyListeners("permissionChanged", JSObject().apply {
                        put("source", nextEntity.toPublicJson())
                        put("permissionStatus", nextStatus.wireName)
                    })
                    updated.put(nextEntity.toPublicJson())
                } else {
                    updated.put(src.toPublicJson())
                }
            }
            call.resolve(JSObject().apply {
                put("sources", updated)
                put("photoPermissionStatus", PermissionManager.photoLibraryPermissionStatus(context).wireName)
            })
        }
    }

    @PluginMethod
    fun removeSource(call: PluginCall) {
        val sourceId = validateSourceId(call) ?: return
        activeScans[sourceId]?.set(true)
        IndexingWorker.cancelSourceIndexing(context, sourceId)
        executor.execute {
            val removed = repo.removeSource(sourceId)
            if (removed == null) {
                call.reject("Source not found.", "NOT_FOUND")
                return@execute
            }
            call.resolve(JSObject().apply { put("removed", true); put("sourceId", sourceId) })
        }
    }

    @PluginMethod
    fun clearPreviewCache(call: PluginCall) {
        val deleted = PreviewManager.clearCache(context)
        call.resolve(JSObject().apply {
            put("clearedEntries", deleted)
            put("cacheStatus", cacheStatusJson())
        })
    }

    @PluginMethod
    fun getCacheStatus(call: PluginCall) {
        call.resolve(cacheStatusJson())
    }

    @PluginMethod
    fun searchLocal(call: PluginCall) {
        val rawQuery = call.getString("query").orEmpty()
        if (rawQuery.length > QueryProcessor.MAX_QUERY_LENGTH) {
            call.reject("Query exceeds maximum length.", "INVALID_PARAM")
            return
        }
        val mode = LocalSearchMode.fromWireName(call.getString("mode")) ?: LocalSearchMode.KEYWORD
        val threshold = (call.getDouble("threshold") ?: 0.25).coerceIn(0.0, 1.0)
        val limit = (call.getInt("limit") ?: 24).coerceIn(1, 100)
        val offset = (call.getInt("offset") ?: 0).coerceAtLeast(0)
        val sort = SearchSortOrder.fromWireName(call.getString("sort"))
        val caseSensitive = call.getBoolean("caseSensitive", false) ?: false
        val sourceId = call.getString("sourceId")?.trim()?.takeIf { it.isNotEmpty() }
        if (sourceId != null && (!sourceId.startsWith("src_") || sourceId.length > 64)) {
            call.reject("Invalid sourceId.", "INVALID_PARAM")
            return
        }
        val fileTypesArr = call.getArray("fileTypes")
        val fileTypes = mutableSetOf<String>()
        if (fileTypesArr != null) {
            for (i in 0 until fileTypesArr.length().coerceAtMost(10)) {
                fileTypesArr.optString(i)?.takeIf { it.isNotBlank() }?.let { fileTypes.add(it.lowercase()) }
            }
        }

        val token = AtomicBoolean(false)
        activeSearchToken.getAndSet(token)?.set(true)

        executor.execute {
            try {
                repo.ensureInitialized()
                val response = LocalSearchEngine.search(
                    db = db,
                    request = LocalSearchRequest(
                        query = rawQuery,
                        mode = mode,
                        threshold = threshold,
                        limit = limit,
                        offset = offset,
                        sort = sort,
                        caseSensitive = caseSensitive,
                        filters = LocalSearchFilters(fileTypes = fileTypes, sourceId = sourceId),
                    ),
                    cancellation = token,
                    context = context,
                )
                val items = JSArray()
                for (c in response.results) {
                    items.put(candidateToJson(c, response.mode.wireName))
                }
                call.resolve(
                    JSObject().apply {
                        put("query", response.query)
                        put("mode", response.mode.wireName)
                        put("results", items)
                        put("total", response.total)
                        put("offset", response.offset)
                        put("limit", response.limit)
                        put("cancelled", response.cancelled)
                        if (response.notice != null) put("notice", response.notice)
                    },
                )
            } catch (_: Exception) {
                call.reject("Local search failed.", "SEARCH_ERROR")
            }
        }
    }

    @PluginMethod
    fun searchExact(call: PluginCall) {
        call.data.put("mode", "exact")
        searchLocal(call)
    }

    @PluginMethod
    fun searchKeyword(call: PluginCall) {
        call.data.put("mode", "keyword")
        searchLocal(call)
    }

    @PluginMethod
    fun cancelSearch(call: PluginCall) {
        val prev = activeSearchToken.getAndSet(null)
        prev?.set(true)
        call.resolve(JSObject().apply { put("cancelled", prev != null) })
    }

    @PluginMethod
    fun getSearchCapabilities(call: PluginCall) {
        val modelReady = ModelManager.getInstalledState(context).installed
        val visualReady = ModelManager.getVisualInstalledState(context).installed
        call.resolve(
            JSObject().apply {
                put("exact", true)
                put("keyword", true)
                put("semantic", modelReady)
                put("hybrid", modelReady || visualReady)
                put("visual", visualReady)
                put("offline", true)
            },
        )
    }

    @PluginMethod
    fun searchSemantic(call: PluginCall) {
        call.data.put("mode", "semantic")
        searchLocal(call)
    }

    @PluginMethod
    fun searchHybrid(call: PluginCall) {
        call.data.put("mode", "hybrid")
        searchLocal(call)
    }

    @PluginMethod
    fun getModelStatus(call: PluginCall) {
        executor.execute {
            val state = ModelManager.getInstalledState(context)
            call.resolve(
                JSObject().apply {
                    put("installed", state.installed)
                    put("compatible", state.compatible)
                    put("status", state.status)
                    put("storageBytes", state.storageBytes)
                    if (state.error != null) put("error", state.error)
                    state.manifest?.let { m ->
                        put("modelId", m.modelId)
                        put("modelName", m.modelName)
                        put("modelRevision", m.modelRevision)
                        put("dimension", m.dimension)
                        put("quantizationFormat", m.quantizationFormat)
                    }
                },
            )
        }
    }

    @PluginMethod
    fun importModel(call: PluginCall) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/zip"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivityForResult(call, intent, "handleImportModelResult")
    }

    @ActivityCallback
    private fun handleImportModelResult(call: PluginCall?, result: ActivityResult) {
        if (call == null) return
        val uri = result.data?.data
        if (result.resultCode != Activity.RESULT_OK || uri == null) {
            call.resolve(JSObject().apply { put("cancelled", true) })
            return
        }
        executor.execute {
            EmbeddingEngine.resetCache()
            val state = ModelManager.importModelZipFromUri(context, uri, db)
            call.resolve(
                JSObject().apply {
                    put("cancelled", false)
                    put("installed", state.installed)
                    put("status", state.status)
                    if (state.error != null) put("error", state.error)
                },
            )
        }
    }

    @PluginMethod
    fun removeModel(call: PluginCall) {
        val modelId = call.getString("modelId") ?: ModelManager.DEFAULT_MODEL_ID
        executor.execute {
            EmbeddingEngine.resetCache()
            val removed = ModelManager.removeModel(context, modelId, db)
            call.resolve(JSObject().apply { put("removed", removed) })
        }
    }

    @PluginMethod
    fun startEmbeddingIndexing(call: PluginCall) {
        val background = call.getBoolean("background", false) ?: false
        val requiresCharging = call.getBoolean("requiresCharging", false) ?: false
        if (background) {
            EmbeddingWorker.enqueue(context, requiresCharging = requiresCharging)
            call.resolve(JSObject().apply { put("queued", true) })
            return
        }
        val cancel = AtomicBoolean(false)
        activeScans["__embed__"] = cancel
        executor.execute {
            try {
                val summary = EmbeddingPipeline.generatePendingEmbeddings(context, db, cancellation = cancel)
                call.resolve(
                    JSObject().apply {
                        put("processedFiles", summary.processedFiles)
                        put("reusedFiles", summary.reusedFiles)
                        put("failedFiles", summary.failedFiles)
                        put("cancelled", summary.cancelled)
                        if (summary.error != null) put("error", summary.error)
                    },
                )
            } finally {
                activeScans.remove("__embed__", cancel)
            }
        }
    }

    @PluginMethod
    fun cancelEmbeddingIndexing(call: PluginCall) {
        activeScans["__embed__"]?.set(true)
        EmbeddingWorker.cancel(context)
        call.resolve(JSObject().apply { put("cancelled", true) })
    }

    @PluginMethod
    fun getVectorIndexStatistics(call: PluginCall) {
        executor.execute {
            val readyCount = db.fileDao().countByIndexingStatus(IndexingState.READY_FOR_EMBEDDING)
            val pendingCount = db.fileDao().countByIndexingStatus(IndexingState.CONTENT_EXTRACTED)
            val state = ModelManager.getInstalledState(context)
            val vectorsCount = state.manifest?.let { m ->
                db.embeddingDao().listByModelAndModality(m.modelId, m.modelRevision, m.modality).size
            } ?: 0
            call.resolve(
                JSObject().apply {
                    put("modelInstalled", state.installed)
                    put("indexedDocuments", readyCount)
                    put("pendingEmbeddings", pendingCount)
                    put("storedVectors", vectorsCount)
                },
            )
        }
    }

    @PluginMethod
    fun getSearchIndexStatus(call: PluginCall) {
        getSearchIndexStatistics(call)
    }

    @PluginMethod
    fun getSearchIndexStatistics(call: PluginCall) {
        executor.execute {
            repo.ensureInitialized()
            call.resolve(
                JSObject().apply {
                    put("indexedDocuments", db.lexicalDao().countIndexedDocs())
                    put("totalPostings", db.lexicalDao().countPostings())
                    put("totalFiles", db.fileDao().countAll())
                },
            )
        }
    }

    @PluginMethod
    fun getVisualModelStatus(call: PluginCall) {
        executor.execute {
            val state = ModelManager.getVisualInstalledState(context)
            call.resolve(
                JSObject().apply {
                    put("installed", state.installed)
                    put("compatible", state.compatible)
                    put("status", state.status)
                    put("storageBytes", state.storageBytes)
                    put("runtime", "ONNX Runtime 1.20.0 (CPU)")
                    if (state.error != null) put("error", state.error)
                    state.manifest?.let { m ->
                        put("modelId", m.modelId)
                        put("modelName", m.modelName)
                        put("modelRevision", m.modelRevision)
                        put("dimension", m.dimension)
                        put("quantizationFormat", m.quantizationFormat)
                        put("license", m.license)
                    }
                },
            )
        }
    }

    @PluginMethod
    fun getVisualModelCapabilities(call: PluginCall) {
        executor.execute {
            val state = ModelManager.getVisualInstalledState(context)
            call.resolve(
                JSObject().apply {
                    put("installed", state.installed)
                    put("compatible", state.compatible)
                    put("offlineAvailable", state.installed && state.compatible)
                    put("textToImage", state.installed && state.compatible)
                    put("imageToImage", state.installed && state.compatible)
                    put("multilingualVisual", "english_verified_non_latin_unsupported")
                },
            )
        }
    }

    @PluginMethod
    fun importVisualModel(call: PluginCall) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/zip"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivityForResult(call, intent, "handleImportVisualModelResult")
    }

    @ActivityCallback
    private fun handleImportVisualModelResult(call: PluginCall?, result: ActivityResult) {
        if (call == null) return
        val uri = result.data?.data
        if (result.resultCode != Activity.RESULT_OK || uri == null) {
            call.resolve(JSObject().apply { put("cancelled", true) })
            return
        }
        executor.execute {
            VisualEmbeddingEngine.invalidateCache()
            val state = ModelManager.importVisualModelZipFromUri(context, uri, db)
            call.resolve(
                JSObject().apply {
                    put("cancelled", false)
                    put("installed", state.installed)
                    put("status", state.status)
                    if (state.error != null) put("error", state.error)
                },
            )
        }
    }

    @PluginMethod
    fun removeVisualModel(call: PluginCall) {
        val modelId = call.getString("modelId") ?: ModelManager.DEFAULT_VISUAL_MODEL_ID
        executor.execute {
            VisualEmbeddingEngine.invalidateCache()
            val removed = ModelManager.removeVisualModel(context, modelId, db)
            call.resolve(JSObject().apply { put("removed", removed) })
        }
    }

    @PluginMethod
    fun startVisualIndexing(call: PluginCall) {
        val background = call.getBoolean("background", false) ?: false
        val requiresCharging = call.getBoolean("requiresCharging", false) ?: false
        val retryFailed = call.getBoolean("retryFailed", false) ?: false
        if (background) {
            VisualEmbeddingWorker.enqueue(context, chargingOnly = requiresCharging, retryFailed = retryFailed)
            call.resolve(JSObject().apply { put("queued", true) })
            return
        }
        val cancel = AtomicBoolean(false)
        activeScans["__visual_embed__"] = cancel
        executor.execute {
            try {
                val summary = VisualEmbeddingPipeline.generatePendingVisualEmbeddings(
                    context = context,
                    db = db,
                    retryFailed = retryFailed,
                    cancellation = cancel,
                )
                call.resolve(
                    JSObject().apply {
                        put("processedImages", summary.processedImages)
                        put("reusedImages", summary.reusedImages)
                        put("failedImages", summary.failedImages)
                        put("unsupportedImages", summary.unsupportedImages)
                        put("cancelled", summary.cancelled)
                        if (summary.error != null) put("error", summary.error)
                    },
                )
            } finally {
                activeScans.remove("__visual_embed__", cancel)
            }
        }
    }

    @PluginMethod
    fun cancelVisualIndexing(call: PluginCall) {
        activeScans["__visual_embed__"]?.set(true)
        VisualEmbeddingWorker.cancel(context)
        call.resolve(JSObject().apply { put("cancelled", true) })
    }

    @PluginMethod
    fun retryFailedVisualIndexing(call: PluginCall) {
        call.data.put("retryFailed", true)
        startVisualIndexing(call)
    }

    @PluginMethod
    fun getVisualIndexStatistics(call: PluginCall) {
        executor.execute {
            val stats = VisualEmbeddingPipeline.getStatistics(db)
            call.resolve(
                JSObject().apply {
                    put("totalImages", stats.totalImages)
                    put("indexedImages", stats.indexedImages)
                    put("pendingImages", stats.pendingImages)
                    put("failedImages", stats.failedImages)
                    put("storedVisualVectors", stats.storedVisualVectors)
                    put("modelId", stats.modelId)
                    if (stats.modelRevision != null) put("modelRevision", stats.modelRevision)
                },
            )
        }
    }

    @PluginMethod
    fun searchVisualText(call: PluginCall) {
        call.data.put("mode", "visual")
        if (!call.data.has("threshold")) {
            call.data.put("threshold", VisualSearchEngine.DEFAULT_VISUAL_THRESHOLD)
        }
        searchLocal(call)
    }

    @PluginMethod
    fun searchSimilarImages(call: PluginCall) {
        val fileId = call.getString("fileId")?.trim()?.takeIf { it.isNotEmpty() }
        val threshold = (call.getDouble("threshold") ?: 0.65).coerceIn(0.0, 1.0)
        val limit = (call.getInt("limit") ?: 30).coerceIn(1, 100)

        if (fileId != null) {
            if (!fileId.startsWith("fil_") || fileId.length > 64) {
                call.reject("Invalid fileId.", "INVALID_PARAM")
                return
            }
            val token = AtomicBoolean(false)
            activeSearchToken.getAndSet(token)?.set(true)
            executor.execute {
                try {
                    val outcome = VisualSearchEngine.searchSimilarByIndexedFile(context, db, fileId, threshold, limit, token)
                    val items = JSArray()
                    outcome.candidates.forEach { items.put(candidateToJson(it, "visual")) }
                    call.resolve(
                        JSObject().apply {
                            put("query", fileId)
                            put("mode", "visual")
                            put("results", items)
                            put("total", outcome.candidates.size)
                            put("offset", 0)
                            put("limit", limit)
                            put("cancelled", token.get())
                            if (outcome.notice != null) put("notice", outcome.notice)
                        },
                    )
                } catch (_: Exception) {
                    call.reject("Similar image search failed.", "SEARCH_ERROR")
                }
            }
            return
        }

        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivityForResult(call, intent, "handlePickReferenceImageResult")
    }

    @PluginMethod
    fun getExtractionCapabilities(call: PluginCall) {
        call.resolve(
            JSObject().apply {
                put("pdf", true)
                put("docx", true)
                put("pptx", true)
                put("xlsx", true)
                put("plainText", true)
                put("offlineOcr", true)
                put("scannedPdfDetection", true)
            },
        )
    }

    @PluginMethod
    fun getSupportedDocumentFormats(call: PluginCall) {
        val arr = JSArray()
        DocumentExtractionPipeline.supportedFormats().forEach { arr.put(it) }
        call.resolve(JSObject().apply { put("formats", arr) })
    }

    @PluginMethod
    fun getOcrCapabilities(call: PluginCall) {
        call.resolve(
            JSObject().apply {
                put("offlineAvailable", true)
                put("engine", "ML Kit Text Recognition v2")
                put("bundledScripts", JSArray().apply { put("latin"); put("devanagari") })
                put("supportedLanguages", JSArray().apply {
                    listOf("en", "mr", "hi", "sa", "fr", "de", "es", "pt", "it").forEach { put(it) }
                })
            },
        )
    }

    @PluginMethod
    fun getOcrModelStatus(call: PluginCall) {
        val arr = JSArray()
        OfflineOcrEngine.getInstalledModels().forEach { m ->
            arr.put(
                JSObject().apply {
                    put("engineId", m.engineId)
                    put("engineName", m.engineName)
                    put("version", m.version)
                    put("script", m.script)
                    put("bundledOffline", m.bundledOffline)
                    put("installed", m.installed)
                    put("languages", JSArray().apply { m.languages.forEach { put(it) } })
                },
            )
        }
        call.resolve(JSObject().apply { put("models", arr) })
    }

    @PluginMethod
    fun startDocumentExtraction(call: PluginCall) {
        val background = call.getBoolean("background", false) ?: false
        val scriptHint = call.getString("scriptHint")?.trim()?.ifEmpty { "auto" } ?: "auto"
        val retryFailed = call.getBoolean("retryFailed", false) ?: false
        if (background) {
            ExtractionWorker.enqueue(context, includeDocuments = true, includeImageOcr = false, scriptHint = scriptHint, retryFailed = retryFailed)
            call.resolve(JSObject().apply { put("queued", true) })
            return
        }
        val cancel = AtomicBoolean(false)
        activeScans["__extract__"] = cancel
        executor.execute {
            try {
                val summary = DocumentExtractionPipeline.processPendingFiles(
                    context = context,
                    db = db,
                    includeDocuments = true,
                    includeImageOcr = false,
                    scriptHint = scriptHint,
                    retryFailed = retryFailed,
                    cancellation = cancel,
                )
                call.resolve(
                    JSObject().apply {
                        put("processedFiles", summary.processedFiles)
                        put("reusedFiles", summary.reusedFiles)
                        put("ocrPagesProcessed", summary.ocrPagesProcessed)
                        put("failedFiles", summary.failedFiles)
                        put("partialFiles", summary.partialFiles)
                        put("cancelled", summary.cancelled)
                    },
                )
            } finally {
                activeScans.remove("__extract__", cancel)
            }
        }
    }

    @PluginMethod
    fun startOcrIndexing(call: PluginCall) {
        val background = call.getBoolean("background", false) ?: false
        val scriptHint = call.getString("scriptHint")?.trim()?.ifEmpty { "auto" } ?: "auto"
        val retryFailed = call.getBoolean("retryFailed", false) ?: false
        if (background) {
            ExtractionWorker.enqueue(context, includeDocuments = true, includeImageOcr = true, scriptHint = scriptHint, retryFailed = retryFailed)
            call.resolve(JSObject().apply { put("queued", true) })
            return
        }
        val cancel = AtomicBoolean(false)
        activeScans["__extract__"] = cancel
        executor.execute {
            try {
                val summary = DocumentExtractionPipeline.processPendingFiles(
                    context = context,
                    db = db,
                    includeDocuments = true,
                    includeImageOcr = true,
                    scriptHint = scriptHint,
                    retryFailed = retryFailed,
                    cancellation = cancel,
                )
                call.resolve(
                    JSObject().apply {
                        put("processedFiles", summary.processedFiles)
                        put("reusedFiles", summary.reusedFiles)
                        put("ocrPagesProcessed", summary.ocrPagesProcessed)
                        put("failedFiles", summary.failedFiles)
                        put("partialFiles", summary.partialFiles)
                        put("cancelled", summary.cancelled)
                    },
                )
            } finally {
                activeScans.remove("__extract__", cancel)
            }
        }
    }

    @PluginMethod
    fun cancelExtraction(call: PluginCall) {
        activeScans["__extract__"]?.set(true)
        ExtractionWorker.cancel(context)
        call.resolve(JSObject().apply { put("cancelled", true) })
    }

    @PluginMethod
    fun retryFailedExtraction(call: PluginCall) {
        call.data.put("retryFailed", true)
        startOcrIndexing(call)
    }

    @PluginMethod
    fun getExtractionStatistics(call: PluginCall) {
        executor.execute {
            val s = DocumentExtractionPipeline.getStatistics(db)
            call.resolve(
                JSObject().apply {
                    put("totalFiles", s.totalFiles)
                    put("extractedDocuments", s.extractedDocuments)
                    put("ocrIndexedImages", s.ocrIndexedImages)
                    put("partialFiles", s.partialFiles)
                    put("failedFiles", s.failedFiles)
                    put("pendingFiles", s.pendingFiles)
                },
            )
        }
    }

    @PluginMethod
    fun getExtractedText(call: PluginCall) {
        val fileId = validateFileId(call) ?: return
        executor.execute {
            val file = db.fileDao().getById(fileId)
            val src = file?.let { db.sourceDao().getById(it.sourceId) }
            if (file == null || src == null || !src.available || src.permissionStatus in setOf("revoked", "denied") ||
                file.accessStatus != AccessStatus.ACCESSIBLE.wireName
            ) {
                call.reject("File not accessible.", "PERMISSION_REVOKED")
                return@execute
            }
            val cid = file.contentId
            val chunks = if (cid != null) db.chunkDao().listByContentId(cid) else emptyList()
            val arr = JSArray()
            chunks.forEach { ch ->
                arr.put(
                    JSObject().apply {
                        put("chunkId", ch.chunkId)
                        if (ch.pageNumber != null) put("pageNumber", ch.pageNumber)
                        put("text", ch.unicodeText)
                        if (ch.languageMetadata != null) put("languageCode", ch.languageMetadata)
                    },
                )
            }
            call.resolve(
                JSObject().apply {
                    put("fileId", file.fileId)
                    put("extractionStatus", file.extractionStatus)
                    put("text", chunks.joinToString("\n\n") { it.unicodeText })
                    put("chunks", arr)
                },
            )
        }
    }

    @PluginMethod
    fun getDocumentPageText(call: PluginCall) {
        val fileId = validateFileId(call) ?: return
        val pageNumber = call.getInt("pageNumber") ?: 1
        executor.execute {
            val file = db.fileDao().getById(fileId)
            val src = file?.let { db.sourceDao().getById(it.sourceId) }
            if (file == null || src == null || !src.available || src.permissionStatus in setOf("revoked", "denied") ||
                file.accessStatus != AccessStatus.ACCESSIBLE.wireName
            ) {
                call.reject("File not accessible.", "PERMISSION_REVOKED")
                return@execute
            }
            val cid = file.contentId
            val chunks = if (cid != null) {
                db.chunkDao().listByContentId(cid).filter { it.pageNumber == pageNumber }
            } else {
                emptyList()
            }
            call.resolve(
                JSObject().apply {
                    put("fileId", file.fileId)
                    put("pageNumber", pageNumber)
                    put("text", chunks.joinToString("\n") { it.unicodeText })
                },
            )
        }
    }

    @PluginMethod
    fun getPairedLaptops(call: PluginCall) {
        executor.execute {
            val arr = JSArray()
            CredentialStore.listPairedLaptops(context).forEach { lap ->
                arr.put(
                    JSObject().apply {
                        put("laptopId", lap.laptopId)
                        put("displayName", lap.displayName)
                        put("baseUrl", lap.baseUrl)
                        put("deviceId", lap.deviceId)
                        put("scopes", JSArray(lap.scopes))
                        put("connectionState", lap.connectionState)
                        put("pairedAt", lap.pairedAt)
                        if (lap.lastConnectedAt != null) put("lastConnectedAt", lap.lastConnectedAt)
                    },
                )
            }
            call.resolve(JSObject().apply { put("laptops", arr) })
        }
    }

    @PluginMethod
    fun startLaptopPairing(call: PluginCall) {
        val baseUrl = call.getString("baseUrl")?.trim().orEmpty()
        val challengeId = call.getString("challengeId")?.trim().orEmpty()
        val code = call.getString("code")?.trim().orEmpty()
        if (baseUrl.isEmpty() || challengeId.length < 8 || code.length < 6) {
            call.reject("Invalid pairing parameters.", "INVALID_PARAM")
            return
        }
        executor.execute {
            try {
                val res = SecureLaptopClient.requestPairingApproval(baseUrl, challengeId, code)
                val json = res.asJson()
                if (res.statusCode in 200..299 && json != null) {
                    call.resolve(
                        JSObject().apply {
                            put("status", json.optString("status", "pending_approval"))
                            put("challengeId", json.optString("challenge_id", challengeId))
                            put("deviceName", json.optString("device_name", "Mobile Device"))
                        },
                    )
                } else {
                    call.reject(json?.optString("detail") ?: res.error ?: "Pairing request rejected (${res.statusCode}).", "PAIRING_FAILED")
                }
            } catch (exc: Exception) {
                call.reject(exc.message ?: "Invalid server URL.", "INVALID_PARAM")
            }
        }
    }

    @PluginMethod
    fun pollLaptopPairingStatus(call: PluginCall) {
        val baseUrl = call.getString("baseUrl")?.trim().orEmpty()
        val challengeId = call.getString("challengeId")?.trim().orEmpty()
        val displayName = call.getString("displayName")?.trim().orEmpty()
        if (baseUrl.isEmpty() || challengeId.length < 8) {
            call.reject("Invalid pairing status parameters.", "INVALID_PARAM")
            return
        }
        executor.execute {
            try {
                val record = SecureLaptopClient.pollPairingStatus(context, baseUrl, challengeId, displayName)
                if (record != null) {
                    call.resolve(
                        JSObject().apply {
                            put("approved", true)
                            put("laptop", JSObject().apply {
                                put("laptopId", record.laptopId)
                                put("displayName", record.displayName)
                                put("baseUrl", record.baseUrl)
                                put("deviceId", record.deviceId)
                                put("scopes", JSArray(record.scopes))
                                put("connectionState", record.connectionState)
                                put("pairedAt", record.pairedAt)
                            })
                        },
                    )
                } else {
                    call.resolve(JSObject().apply { put("approved", false) })
                }
            } catch (exc: Exception) {
                call.reject(exc.message ?: "Pairing check failed.", "PAIRING_ERROR")
            }
        }
    }

    @PluginMethod
    fun disconnectLaptop(call: PluginCall) {
        val laptopId = call.getString("laptopId")?.trim().orEmpty()
        if (laptopId.isEmpty()) {
            call.reject("Invalid laptopId.", "INVALID_PARAM")
            return
        }
        CredentialStore.updateState(context, laptopId, LaptopConnectionState.DISCONNECTED)
        call.resolve(JSObject().apply { put("disconnected", true) })
    }

    @PluginMethod
    fun forgetLaptop(call: PluginCall) {
        val laptopId = call.getString("laptopId")?.trim().orEmpty()
        if (laptopId.isEmpty()) {
            call.reject("Invalid laptopId.", "INVALID_PARAM")
            return
        }
        val removed = CredentialStore.forgetLaptop(context, laptopId)
        call.resolve(JSObject().apply { put("removed", removed) })
    }

    @PluginMethod
    fun getRemoteCapabilities(call: PluginCall) {
        val laptopId = call.getString("laptopId")?.trim().orEmpty()
        if (laptopId.isEmpty()) {
            call.reject("Invalid laptopId.", "INVALID_PARAM")
            return
        }
        executor.execute {
            val res = SecureLaptopClient.fetchCapabilities(context, laptopId)
            val json = res.asJson()
            if (res.statusCode == 200 && json != null) {
                call.resolve(
                    JSObject().apply {
                        put("connected", true)
                        put("readOnly", json.optBoolean("read_only", true))
                        put("modes", json.optJSONArray("modes") ?: JSArray())
                        put("sharedSources", json.optJSONArray("shared_sources") ?: JSArray())
                    },
                )
            } else {
                call.resolve(
                    JSObject().apply {
                        put("connected", false)
                        put("statusCode", res.statusCode)
                        put("error", json?.optString("detail") ?: res.error ?: "Laptop unreachable")
                    },
                )
            }
        }
    }

    @PluginMethod
    fun searchLaptop(call: PluginCall) {
        val laptopId = call.getString("laptopId")?.trim().orEmpty()
        val query = call.getString("query")?.trim().orEmpty()
        val mode = call.getString("mode")?.trim()?.ifEmpty { "hybrid" } ?: "hybrid"
        val limit = (call.getInt("limit") ?: 20).coerceIn(1, 50)
        val offset = (call.getInt("offset") ?: 0).coerceAtLeast(0)
        val threshold = (call.getDouble("threshold") ?: 0.25).coerceIn(0.0, 1.0)
        val sourceId = call.getString("sourceId")?.trim()?.takeIf { it.isNotEmpty() }
        if (laptopId.isEmpty() || query.isEmpty()) {
            call.reject("Invalid laptop search parameters.", "INVALID_PARAM")
            return
        }
        val token = AtomicBoolean(false)
        activeSearchToken.getAndSet(token)?.set(true)
        executor.execute {
            val res = SecureLaptopClient.searchLaptop(context, laptopId, query, mode, limit, offset, threshold, sourceId, token)
            val json = res.asJson()
            if (res.statusCode == 200 && json != null) {
                val rawItems = json.optJSONArray("results") ?: org.json.JSONArray()
                val items = JSArray()
                for (i in 0 until rawItems.length()) {
                    val r = rawItems.optJSONObject(i) ?: continue
                    items.put(
                        JSObject().apply {
                            put("fileId", r.optString("file_id"))
                            put("sourceId", laptopId)
                            put("sourceDevice", "laptop")
                            put("displayName", r.optString("file_name"))
                            put("extension", r.optString("file_name").substringAfterLast('.', ""))
                            put("mimeType", if (r.optString("file_type") == "image") "image/jpeg" else "application/octet-stream")
                            put("fileType", r.optString("file_type", "file"))
                            put("sizeBytes", 0)
                            put("modifiedAt", 0)
                            put("searchMode", mode)
                            put("score", r.optDouble("score", 0.0))
                            put("matchedKeywords", JSArray())
                            put("filenameMatch", false)
                            put("contentMatch", true)
                            put("phraseMatch", false)
                            put("occurrenceCount", 1)
                            if (r.has("snippet") && !r.isNull("snippet")) put("snippet", r.optString("snippet"))
                            put("snippetHighlights", JSArray())
                            put("previewAvailable", r.has("preview_path") && !r.isNull("preview_path"))
                            put("extractionSupported", true)
                            put("accessStatus", "accessible")
                        },
                    )
                }
                call.resolve(
                    JSObject().apply {
                        put("query", json.optString("query", query))
                        put("mode", mode)
                        put("results", items)
                        put("total", json.optInt("count", items.length()))
                        put("offset", offset)
                        put("limit", limit)
                        put("cancelled", token.get())
                    },
                )
            } else {
                call.reject(json?.optString("detail") ?: res.error ?: "Laptop search failed (${res.statusCode}).", "REMOTE_ERROR")
            }
        }
    }

    @PluginMethod
    fun getRemotePreview(call: PluginCall) {
        val laptopId = call.getString("laptopId")?.trim().orEmpty()
        val fileId = call.getString("fileId")?.trim().orEmpty()
        val thumbnail = call.getBoolean("thumbnail", false) ?: false
        if (laptopId.isEmpty() || fileId.isEmpty()) {
            call.reject("Invalid remote preview parameters.", "INVALID_PARAM")
            return
        }
        executor.execute {
            val res = SecureLaptopClient.fetchRemotePreview(context, laptopId, fileId, thumbnail)
            val dataUrl = SecureLaptopClient.toDataUrl(res)
            if (dataUrl != null && (res.contentType.orEmpty().startsWith("image/"))) {
                call.resolve(
                    JSObject().apply {
                        put("kind", "image")
                        put("dataUrl", dataUrl)
                        put("width", 0)
                        put("height", 0)
                        put("fromCache", false)
                    },
                )
            } else if (res.statusCode == 200 && res.contentType.orEmpty().startsWith("text/")) {
                call.resolve(
                    JSObject().apply {
                        put("kind", "text")
                        put("text", String(res.bodyBytes, Charsets.UTF_8))
                        put("truncated", false)
                    },
                )
            } else {
                call.resolve(
                    JSObject().apply {
                        put("kind", "unavailable")
                        put("code", "REMOTE_${res.statusCode}")
                        put("message", res.error ?: "Remote preview unavailable (${res.statusCode}).")
                    },
                )
            }
        }
    }

    @ActivityCallback
    private fun handlePickReferenceImageResult(call: PluginCall?, result: ActivityResult) {
        if (call == null) return
        val uri = result.data?.data
        if (result.resultCode != Activity.RESULT_OK || uri == null) {
            call.resolve(
                JSObject().apply {
                    put("cancelled", true)
                    put("results", JSArray())
                    put("total", 0)
                },
            )
            return
        }
        val threshold = (call.getDouble("threshold") ?: 0.65).coerceIn(0.0, 1.0)
        val limit = (call.getInt("limit") ?: 30).coerceIn(1, 100)
        val token = AtomicBoolean(false)
        activeSearchToken.getAndSet(token)?.set(true)
        executor.execute {
            try {
                val outcome = VisualSearchEngine.searchSimilarByUri(context, db, uri, threshold, limit, token)
                val items = JSArray()
                outcome.candidates.forEach { items.put(candidateToJson(it, "visual")) }
                call.resolve(
                    JSObject().apply {
                        put("query", "reference_image")
                        put("mode", "visual")
                        put("results", items)
                        put("total", outcome.candidates.size)
                        put("offset", 0)
                        put("limit", limit)
                        put("cancelled", token.get())
                        if (outcome.notice != null) put("notice", outcome.notice)
                    },
                )
            } catch (_: Exception) {
                call.reject("Reference image search failed.", "SEARCH_ERROR")
            }
        }
    }

    private fun candidateToJson(c: com.vaasudhawale.lifelens.search.LocalSearchCandidate, modeWire: String): JSObject {
        val support = FileSupportClassifier.classify(c.file.displayName, c.file.mimeType)
        val highlights = JSArray()
        c.snippetHighlights.forEach { h ->
            highlights.put(JSObject().apply { put("start", h.start); put("end", h.end) })
        }
        val matchedArr = JSArray()
        c.matchedKeywords.forEach { matchedArr.put(it) }
        return JSObject().apply {
            put("fileId", c.file.fileId)
            put("sourceId", c.file.sourceId)
            put("sourceDevice", "android")
            put("displayName", c.file.displayName)
            put("extension", c.file.extension)
            put("mimeType", c.file.mimeType)
            put("fileType", if (c.file.mimeType.startsWith("image/")) "image" else c.file.extension.ifBlank { "file" })
            put("sizeBytes", c.file.sizeBytes)
            put("modifiedAt", c.file.modifiedAt)
            put("searchMode", modeWire)
            put("score", c.score)
            put("matchedKeywords", matchedArr)
            put("filenameMatch", c.filenameMatch)
            put("contentMatch", c.contentMatch)
            put("phraseMatch", c.phraseMatch)
            put("occurrenceCount", c.occurrenceCount)
            if (c.semanticSimilarity != null) put("semanticSimilarity", c.semanticSimilarity)
            if (c.lexicalScore != null) put("lexicalScore", c.lexicalScore)
            if (c.visualSimilarity != null) put("visualSimilarity", c.visualSimilarity)
            if (c.visualMatchKind != null) put("visualMatchKind", c.visualMatchKind)
            if (c.snippet != null) put("snippet", c.snippet)
            put("snippetHighlights", highlights)
            put("previewAvailable", c.file.accessStatus == AccessStatus.ACCESSIBLE.wireName && support.previewAvailable)
            put("extractionSupported", support.extractionSupported)
            put("accessStatus", c.file.accessStatus)
        }
    }

    private fun cacheStatusJson(): JSObject {
        val status = PreviewManager.getCacheStatus(context)
        return JSObject().apply {
            put("entryCount", status.entryCount)
            put("totalBytes", status.totalBytes)
            put("maxBytes", status.maxBytes)
        }
    }

    private fun validateSourceId(call: PluginCall): String? {
        val id = call.getString("sourceId")?.trim().orEmpty()
        if (!id.startsWith("src_") || id.length > 64) {
            call.reject("Invalid sourceId.", "INVALID_PARAM")
            return null
        }
        return id
    }

    private fun validateFileId(call: PluginCall): String? {
        val id = call.getString("fileId")?.trim().orEmpty()
        if (!id.startsWith("fil_") || id.length > 64) {
            call.reject("Invalid fileId.", "INVALID_PARAM")
            return null
        }
        return id
    }

    private fun extractUris(data: Intent): List<Uri> {
        val uris = mutableListOf<Uri>()
        data.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { uris.add(it) }
            }
        }
        if (uris.isEmpty()) {
            data.data?.let { uris.add(it) }
        }
        return uris
    }

    private fun resolveAppVersion(): String {
        return try {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, 0)
            }
            info.versionName ?: "1.0"
        } catch (_: Exception) {
            "1.0"
        }
    }

    private fun SourceEntity.toPublicJson(): JSObject = JSObject().apply {
        put("sourceId", sourceId)
        put("displayName", displayName)
        put("category", category)
        put("permissionStatus", permissionStatus)
        put("createdAt", createdAt)
        put("lastAccessAt", lastAttemptedScanAt ?: createdAt)
        if (lastSuccessfulScanAt != null) put("lastSuccessfulScanAt", lastSuccessfulScanAt)
        put("scanStatus", scanStatus)
        put("fileCount", fileCount)
        if (lastError != null) put("lastError", lastError)
    }

    private fun FileEntity.toPublicJson(): JSObject {
        val support = FileSupportClassifier.classify(displayName, mimeType)
        return JSObject().apply {
            put("fileId", fileId)
            put("sourceId", sourceId)
            put("sourceCategory", category)
            put("displayName", displayName)
            put("extension", extension)
            put("mimeType", mimeType)
            put("sizeBytes", sizeBytes)
            put("modifiedAt", modifiedAt)
            put("accessStatus", accessStatus)
            put("indexingStatus", indexingStatus)
            put("extractionStatus", extractionStatus)
            put("previewAvailable", accessStatus == AccessStatus.ACCESSIBLE.wireName && support.previewAvailable)
            put("extractionSupported", support.extractionSupported)
            put("isCloudOnly", isCloudOnly)
            if (contentHash != null) put("contentHash", contentHash)
            if (width != null) put("width", width)
            if (height != null) put("height", height)
            if (orientation != null) put("orientation", orientation)
            if (albumName != null) put("albumName", albumName)
        }
    }

    private fun DiscoveredFileRecord.toFileEntity(now: Long): FileEntity = FileEntity(
        fileId = fileId,
        sourceId = sourceId,
        nativeDocumentId = null,
        uriString = uriString,
        displayName = displayName,
        extension = extension,
        mimeType = mimeType,
        category = sourceCategory.wireName,
        sizeBytes = sizeBytes,
        modifiedAt = modifiedAt,
        firstDiscoveredAt = now,
        lastObservedAt = now,
        contentHash = null,
        contentId = null,
        accessStatus = accessStatus.wireName,
        indexingStatus = IndexingState.DISCOVERED,
        processingVersion = 1,
        extractionStatus = "PENDING",
        width = width,
        height = height,
        orientation = orientation,
        albumName = albumName,
        isCloudOnly = isCloudOnly,
    )

    private fun IndexingJobEntity.toPublicJson(): JSObject = JSObject().apply {
        put("jobId", jobId)
        if (sourceId != null) put("sourceId", sourceId)
        put("jobType", jobType)
        put("jobState", jobState)
        put("progress", progress)
        put("filesDiscovered", filesDiscovered)
        put("filesProcessed", filesProcessed)
        put("filesSkipped", filesSkipped)
        put("filesFailed", filesFailed)
        put("retryCount", retryCount)
        put("createdAt", createdAt)
        if (startedAt != null) put("startedAt", startedAt)
        if (completedAt != null) put("completedAt", completedAt)
        put("cancelled", cancelled)
    }

    @PluginMethod
    fun searchPhone(call: PluginCall) {
        executeFederatedSearch(call, SearchScope.PHONE)
    }

    @PluginMethod
    fun searchAllFiles(call: PluginCall) {
        val rawScope = call.getString("scope")
        executeFederatedSearch(call, if (rawScope != null) SearchScope.fromWire(rawScope) else SearchScope.ALL)
    }

    private fun executeFederatedSearch(call: PluginCall, scope: SearchScope) {
        val query = call.getString("query")?.trim().orEmpty()
        val refId = call.getString("referenceImageFileId")?.trim()?.takeIf { it.isNotBlank() }
        if (query.isEmpty() && refId == null) {
            call.reject("Search query or reference image is required.", "INVALID_INPUT")
            return
        }
        val mode = LocalSearchMode.fromWireName(call.getString("mode")) ?: LocalSearchMode.HYBRID
        val threshold = (call.getDouble("threshold") ?: 0.25).coerceIn(0.0, 1.0)
        val limit = (call.getInt("limit") ?: 24).coerceIn(1, 100)
        val offset = (call.getInt("offset") ?: 0).coerceAtLeast(0)
        val sort = com.vaasudhawale.lifelens.search.SearchSortOrder.fromWireName(call.getString("sort"))
        val caseSensitive = call.getBoolean("caseSensitive") ?: false
        val laptopId = call.getString("laptopId")?.trim()?.takeIf { it.isNotBlank() }
        val offlineOnly = call.getBoolean("offlineOnly") ?: false
        val includeCachedOnLaptopOffline = call.getBoolean("includeCachedOnLaptopOffline") ?: true
        val allowRemoteImageUpload = call.getBoolean("allowRemoteImageUpload") ?: false
        val fileTypes = readStringSet(call.getArray("fileTypes"))
        val deviceIds = readStringSet(call.getArray("deviceIds"))
        val sourceIds = readStringSet(call.getArray("sourceIds"))

        executor.execute {
            val req = FederatedSearchRequest(
                query = query.ifBlank { "similar image" },
                scope = scope,
                mode = mode,
                limit = limit,
                offset = offset,
                threshold = threshold,
                sort = sort,
                caseSensitive = caseSensitive,
                laptopId = laptopId,
                includeCachedOnLaptopOffline = includeCachedOnLaptopOffline,
                allowRemoteImageUpload = allowRemoteImageUpload,
                referenceImageFileId = refId,
                filters = FederatedSearchFilters(
                    deviceIds = deviceIds,
                    fileTypes = fileTypes,
                    sourceIds = sourceIds,
                    offlineOnly = offlineOnly,
                ),
            )
            val response = FederatedSearchCoordinator.search(context, db, req)
            call.resolve(response.toPublicJson())
        }
    }

    @PluginMethod
    fun cancelFederatedSearch(call: PluginCall) {
        FederatedSearchCoordinator.cancelActiveSearch()
        call.resolve(JSObject().apply { put("cancelled", true) })
    }

    @PluginMethod
    fun getProviderCapabilities(call: PluginCall) {
        executor.execute {
            val caps = FederatedSearchCoordinator.getProviderCapabilities(context, db)
            call.resolve(
                JSObject().apply {
                    put("phoneAvailable", caps.phoneAvailable)
                    put("phoneIndexedFiles", caps.phoneIndexedFiles)
                    put("laptopPairedCount", caps.laptopPairedCount)
                    put("laptopConnectedCount", caps.laptopConnectedCount)
                    put("offlineCachedCount", caps.offlineCachedCount)
                    put("supportsExact", caps.supportsExact)
                    put("supportsKeyword", caps.supportsKeyword)
                    put("supportsSemantic", caps.supportsSemantic)
                    put("supportsHybrid", caps.supportsHybrid)
                    put("supportsVisualText", caps.supportsVisualText)
                    put("supportsVisualImage", caps.supportsVisualImage)
                },
            )
        }
    }

    @PluginMethod
    fun getProviderStatus(call: PluginCall) {
        executor.execute {
            val statuses = FederatedSearchCoordinator.getProviderStatus(context, db)
            val arr = JSArray()
            for (s in statuses) {
                arr.put(
                    JSObject().apply {
                        put("providerIdentity", s.providerIdentity.wireName)
                        put("deviceId", s.deviceId)
                        put("deviceName", s.deviceName)
                        put("available", s.available)
                        put("connectionState", s.connectionState)
                        put("latencyMs", s.latencyMs)
                        put("resultCount", s.resultCount)
                        if (s.error != null) put("error", s.error)
                    },
                )
            }
            call.resolve(JSObject().apply { put("providers", arr) })
        }
    }

    @PluginMethod
    fun getFederatedSearchStatistics(call: PluginCall) {
        val stats = FederatedSearchCoordinator.getStatistics()
        call.resolve(
            JSObject().apply {
                put("totalQueries", stats.totalQueries)
                put("lastPhoneLatencyMs", stats.lastPhoneLatencyMs)
                put("lastLaptopLatencyMs", stats.lastLaptopLatencyMs)
                put("lastFusionLatencyMs", stats.lastFusionLatencyMs)
                put("lastTotalLatencyMs", stats.lastTotalLatencyMs)
                put("lastPartialFailureCount", stats.lastPartialFailureCount)
            },
        )
    }

    @PluginMethod
    fun saveFileOffline(call: PluginCall) {
        val laptopId = call.getString("laptopId")?.trim().orEmpty()
        val remoteFileId = call.getString("remoteFileId")?.trim().orEmpty()
        if (laptopId.isBlank() || remoteFileId.isBlank()) {
            call.reject("laptopId and remoteFileId are required.", "INVALID_INPUT")
            return
        }
        executor.execute {
            val res = OfflineCacheManager.saveFileOffline(context, db, laptopId, remoteFileId)
            call.resolve(
                JSObject().apply {
                    put("success", res.success)
                    put("alreadyCached", res.alreadyCached)
                    if (res.error != null) put("error", res.error)
                    res.entry?.let { put("entry", it.toPublicJson()) }
                },
            )
        }
    }

    @PluginMethod
    fun cancelOfflineDownload(call: PluginCall) {
        val laptopId = call.getString("laptopId")?.trim().orEmpty()
        val remoteFileId = call.getString("remoteFileId")?.trim().orEmpty()
        val cancelled = if (laptopId.isNotBlank() && remoteFileId.isNotBlank()) {
            OfflineCacheManager.cancelDownload(laptopId, remoteFileId)
        } else {
            false
        }
        call.resolve(JSObject().apply { put("cancelled", cancelled) })
    }

    @PluginMethod
    fun listOfflineFiles(call: PluginCall) {
        val laptopId = call.getString("laptopId")?.trim()?.takeIf { it.isNotBlank() }
        executor.execute {
            val entries = if (laptopId != null) {
                db.offlineCacheDao().listByLaptopId(laptopId)
            } else {
                db.offlineCacheDao().listAll()
            }
            val arr = JSArray()
            for (e in entries) arr.put(e.toPublicJson())
            call.resolve(JSObject().apply { put("files", arr) })
        }
    }

    @PluginMethod
    fun refreshOfflineFile(call: PluginCall) {
        val cacheId = call.getString("cacheId")?.trim().orEmpty()
        if (cacheId.isBlank()) {
            call.reject("cacheId is required.", "INVALID_INPUT")
            return
        }
        executor.execute {
            val summary = OfflineSyncManager.syncSelectedFiles(context, db, listOf(cacheId))
            call.resolve(
                JSObject().apply {
                    put("checked", summary.checked)
                    put("updated", summary.updated)
                    put("upToDate", summary.upToDate)
                    put("markedStale", summary.markedStale)
                    put("markedDeleted", summary.markedDeleted)
                    put("markedRevoked", summary.markedRevoked)
                    put("failed", summary.failed)
                    put("lastSyncedAt", summary.lastSyncedAt)
                },
            )
        }
    }

    @PluginMethod
    fun removeOfflineFile(call: PluginCall) {
        val cacheId = call.getString("cacheId")?.trim().orEmpty()
        if (cacheId.isBlank()) {
            call.reject("cacheId is required.", "INVALID_INPUT")
            return
        }
        executor.execute {
            val removed = OfflineCacheManager.removeOfflineFile(db, cacheId)
            call.resolve(JSObject().apply { put("removed", removed) })
        }
    }

    @PluginMethod
    fun getOfflineCacheStatus(call: PluginCall) {
        executor.execute {
            val status = OfflineCacheManager.getCacheStatus(context, db)
            call.resolve(
                JSObject().apply {
                    put("totalFiles", status.totalFiles)
                    put("totalBytes", status.totalBytes)
                    put("quotaBytes", status.quotaBytes)
                    put("availableStorageBytes", status.availableStorageBytes)
                    put("staleCount", status.staleCount)
                    put("revokedCount", status.revokedCount)
                },
            )
        }
    }

    @PluginMethod
    fun setOfflineCacheQuota(call: PluginCall) {
        val quotaMb = (call.getInt("quotaMb") ?: 250).coerceIn(10, 4096)
        val clamped = OfflineCacheManager.setQuotaBytes(context, quotaMb.toLong() * 1024L * 1024L)
        call.resolve(JSObject().apply { put("quotaBytes", clamped) })
    }

    @PluginMethod
    fun getSyncStatus(call: PluginCall) {
        executor.execute {
            val settings = OfflineSyncManager.getSettings(context)
            val cacheStatus = OfflineCacheManager.getCacheStatus(context, db)
            call.resolve(
                JSObject().apply {
                    put("autoSyncEnabled", settings.autoSyncEnabled)
                    put("wifiOnly", settings.wifiOnly)
                    put("chargingOnly", settings.chargingOnly)
                    put("purgeRevokedOnSync", settings.purgeRevokedOnSync)
                    put("lastSyncedAt", OfflineSyncManager.getLastSyncTimestamp(context))
                    put("staleCount", cacheStatus.staleCount)
                    put("revokedCount", cacheStatus.revokedCount)
                    put("totalFiles", cacheStatus.totalFiles)
                },
            )
        }
    }

    @PluginMethod
    fun updateSyncSettings(call: PluginCall) {
        val current = OfflineSyncManager.getSettings(context)
        val updated = OfflineSyncManager.updateSettings(
            context,
            OfflineSyncSettings(
                autoSyncEnabled = call.getBoolean("autoSyncEnabled") ?: current.autoSyncEnabled,
                wifiOnly = call.getBoolean("wifiOnly") ?: current.wifiOnly,
                chargingOnly = call.getBoolean("chargingOnly") ?: current.chargingOnly,
                purgeRevokedOnSync = call.getBoolean("purgeRevokedOnSync") ?: current.purgeRevokedOnSync,
            ),
        )
        call.resolve(
            JSObject().apply {
                put("autoSyncEnabled", updated.autoSyncEnabled)
                put("wifiOnly", updated.wifiOnly)
                put("chargingOnly", updated.chargingOnly)
                put("purgeRevokedOnSync", updated.purgeRevokedOnSync)
            },
        )
    }

    @PluginMethod
    fun syncSelectedFiles(call: PluginCall) {
        val ids = readStringSet(call.getArray("cacheIds")).toList().takeIf { it.isNotEmpty() }
        executor.execute {
            val summary = OfflineSyncManager.syncSelectedFiles(context, db, ids)
            call.resolve(
                JSObject().apply {
                    put("checked", summary.checked)
                    put("upToDate", summary.upToDate)
                    put("updated", summary.updated)
                    put("markedStale", summary.markedStale)
                    put("markedDeleted", summary.markedDeleted)
                    put("markedRevoked", summary.markedRevoked)
                    put("failed", summary.failed)
                    put("lastSyncedAt", summary.lastSyncedAt)
                },
            )
        }
    }

    @PluginMethod
    fun getOfflinePreview(call: PluginCall) {
        val cacheId = call.getString("cacheId")?.trim().orEmpty()
        if (cacheId.isBlank()) {
            call.reject("cacheId is required.", "INVALID_INPUT")
            return
        }
        executor.execute {
            val entry = db.offlineCacheDao().getById(cacheId)
            val dataUrl = OfflineCacheManager.getOfflinePreviewDataUrl(db, cacheId)
            if (entry == null || dataUrl == null) {
                call.resolve(
                    JSObject().apply {
                        put("available", false)
                        put("error", "Offline copy unavailable or access revoked.")
                    },
                )
            } else {
                call.resolve(
                    JSObject().apply {
                        put("available", true)
                        put("kind", if (entry.fileType == "image") "image" else "binary")
                        put("mimeType", entry.mimeType)
                        put("dataUrl", dataUrl)
                    },
                )
            }
        }
    }

    private fun readStringSet(arr: JSArray?): Set<String> {
        if (arr == null) return emptySet()
        val out = LinkedHashSet<String>()
        for (i in 0 until arr.length()) {
            val v = arr.optString(i)?.trim()
            if (!v.isNullOrBlank()) out.add(v)
        }
        return out
    }

    private fun FederatedSearchResponse.toPublicJson(): JSObject {
        val arr = JSArray()
        for (r in results) arr.put(r.toPublicJson())
        val providersArr = JSArray()
        for (p in providerStatuses) {
            providersArr.put(
                JSObject().apply {
                    put("providerIdentity", p.providerIdentity.wireName)
                    put("deviceId", p.deviceId)
                    put("deviceName", p.deviceName)
                    put("available", p.available)
                    put("connectionState", p.connectionState)
                    put("latencyMs", p.latencyMs)
                    put("resultCount", p.resultCount)
                    if (p.error != null) put("error", p.error)
                },
            )
        }
        return JSObject().apply {
            put("requestId", requestId)
            put("query", query)
            put("scope", scope.wireName)
            put("mode", mode.wireName)
            put("results", arr)
            put("total", total)
            put("offset", offset)
            put("limit", limit)
            put("partialFailure", partialFailure)
            put("providerStatuses", providersArr)
            put("cancelled", cancelled)
            put("stale", stale)
            put("elapsedMs", elapsedMs)
            if (notice != null) put("notice", notice)
        }
    }

    private fun FederatedSearchResult.toPublicJson(): JSObject {
        val kwArr = JSArray().apply { matchedKeywords.forEach { put(it) } }
        val msArr = JSArray().apply { matchSources.forEach { put(it) } }
        val copiesArr = JSArray()
        for (c in duplicateCopies) {
            copiesArr.put(
                JSObject().apply {
                    put("compositeId", c.compositeId)
                    put("sourceDeviceId", c.sourceDeviceId)
                    put("sourceDeviceName", c.sourceDeviceName)
                    put("opaqueFileId", c.opaqueFileId)
                    put("fileName", c.fileName)
                    put("providerIdentity", c.providerIdentity.wireName)
                    put("offlineCacheStatus", c.offlineCacheStatus)
                    put("authorized", c.authorized)
                },
            )
        }
        return JSObject().apply {
            put("compositeId", compositeId)
            put("sourceDeviceId", sourceDeviceId)
            put("sourceDeviceName", sourceDeviceName)
            if (opaqueSourceId != null) put("opaqueSourceId", opaqueSourceId)
            put("opaqueFileId", opaqueFileId)
            put("fileName", fileName)
            put("fileType", fileType)
            if (fileSize != null) put("fileSize", fileSize)
            if (modifiedAt != null) put("modifiedAt", modifiedAt)
            put("searchMode", searchMode)
            put("providerIdentity", providerIdentity.wireName)
            if (snippet != null) put("snippet", snippet)
            put("matchedKeywords", kwArr)
            put("filenameMatch", filenameMatch)
            put("contentMatch", contentMatch)
            put("phraseMatch", phraseMatch)
            put("occurrenceCount", occurrenceCount)
            put("matchSources", msArr)
            put("matchSummary", matchSummary)
            put("previewAvailable", previewAvailable)
            put("downloadAvailable", downloadAvailable)
            put("connectionAvailable", connectionAvailable)
            put("offlineCacheStatus", offlineCacheStatus)
            if (cacheState != null) put("cacheState", cacheState)
            put("rawProviderScore", rawProviderScore)
            if (semanticSimilarity != null) put("semanticSimilarity", semanticSimilarity)
            if (lexicalScore != null) put("lexicalScore", lexicalScore)
            if (visualSimilarity != null) put("visualSimilarity", visualSimilarity)
            put("fusedScore", fusedScore)
            put("providerRank", providerRank)
            if (duplicateGroupId != null) put("duplicateGroupId", duplicateGroupId)
            put("duplicateCopies", copiesArr)
        }
    }

    private fun com.vaasudhawale.lifelens.database.OfflineCachedFileEntity.toPublicJson(): JSObject = JSObject().apply {
        put("cacheId", cacheId)
        put("laptopId", laptopId)
        put("laptopDeviceId", laptopDeviceId)
        put("laptopName", laptopName)
        put("remoteFileId", remoteFileId)
        if (remoteSourceId != null) put("remoteSourceId", remoteSourceId)
        put("fileName", fileName)
        put("fileType", fileType)
        put("mimeType", mimeType)
        put("contentHash", contentHash)
        put("fileSize", fileSize)
        put("remoteModifiedAt", remoteModifiedAt)
        put("downloadedAt", downloadedAt)
        put("lastSyncedAt", lastSyncedAt)
        put("localSourceId", localSourceId)
        put("localFileId", localFileId)
        put("cacheState", cacheState)
        put("authorizationState", authorizationState)
        if (errorMessage != null) put("errorMessage", errorMessage)
    }
}
