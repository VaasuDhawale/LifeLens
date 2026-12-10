package com.vaasudhawale.lifelens.offline

import android.content.Context
import android.net.Uri
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.FileOutputStream
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import com.vaasudhawale.lifelens.database.ContentEntity
import com.vaasudhawale.lifelens.database.FileEntity
import com.vaasudhawale.lifelens.database.LifeLensDatabase
import com.vaasudhawale.lifelens.database.OfflineCachedFileEntity
import com.vaasudhawale.lifelens.database.SourceEntity
import com.vaasudhawale.lifelens.embeddings.EmbeddingPipeline
import com.vaasudhawale.lifelens.extraction.DocumentExtractionPipeline
import com.vaasudhawale.lifelens.indexing.IndexingState
import com.vaasudhawale.lifelens.networking.CredentialStore
import com.vaasudhawale.lifelens.networking.LaptopConnectionState
import com.vaasudhawale.lifelens.networking.SecureLaptopClient
import com.vaasudhawale.lifelens.storage.AccessStatus
import com.vaasudhawale.lifelens.visual.VisualEmbeddingPipeline
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

data class OfflineCacheStatus(
    val totalFiles: Int,
    val totalBytes: Long,
    val quotaBytes: Long,
    val availableStorageBytes: Long,
    val staleCount: Int,
    val revokedCount: Int,
)

data class OfflineSaveResult(
    val success: Boolean,
    val entry: OfflineCachedFileEntity? = null,
    val error: String? = null,
    val alreadyCached: Boolean = false,
)

object OfflineCacheManager {
    private const val PREFS_NAME = "lifelens_offline_cache_prefs"
    private const val KEY_QUOTA_BYTES = "quota_bytes"
    private const val KEYSTORE_ALIAS = "lifelens_offline_cache_key_v1"
    const val DEFAULT_QUOTA_BYTES = 250L * 1024L * 1024L
    const val MAX_SINGLE_FILE_BYTES = 50L * 1024L * 1024L

    private val activeDownloads = ConcurrentHashMap<String, AtomicBoolean>()

    @Volatile
    private var jvmFallbackKey: SecretKey? = null

    private fun getOrCreateCacheKey(): SecretKey {
        return try {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey)?.let { return it }
            val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            kg.init(
                KeyGenParameterSpec.Builder(
                    KEYSTORE_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            kg.generateKey()
        } catch (exc: Exception) {
            val isRobolectric = Build.FINGERPRINT.equals("robolectric", ignoreCase = true) ||
                Build.HARDWARE.equals("robolectric", ignoreCase = true)
            if (!isRobolectric) {
                throw IllegalStateException("AndroidKeyStore unavailable for offline cache encryption.", exc)
            }
            jvmFallbackKey ?: synchronized(this) {
                jvmFallbackKey ?: KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also {
                    jvmFallbackKey = it
                }
            }
        }
    }

    private fun encryptBytesToFile(plaintext: ByteArray, destFile: File) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateCacheKey())
        val iv = cipher.iv // 12 bytes
        val encrypted = cipher.doFinal(plaintext)
        destFile.parentFile?.mkdirs()
        FileOutputStream(destFile).use { out ->
            out.write(iv.size)
            out.write(iv)
            out.write(encrypted)
            out.flush()
        }
    }

    fun decryptFileBytes(encFile: File): ByteArray? {
        if (!encFile.exists() || !encFile.isFile) return null
        return runCatching {
            val all = encFile.readBytes()
            if (all.size < 14) return null
            val ivLen = all[0].toInt() and 0xFF
            if (ivLen !in 12..16 || all.size <= 1 + ivLen) return null
            val iv = all.copyOfRange(1, 1 + ivLen)
            val ct = all.copyOfRange(1 + ivLen, all.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateCacheKey(), GCMParameterSpec(128, iv))
            cipher.doFinal(ct)
        }.getOrNull()
    }

    fun getQuotaBytes(context: Context): Long {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getLong(KEY_QUOTA_BYTES, DEFAULT_QUOTA_BYTES).coerceAtLeast(10L * 1024L * 1024L)
    }

    fun setQuotaBytes(context: Context, quotaBytes: Long): Long {
        val clamped = quotaBytes.coerceIn(10L * 1024L * 1024L, 4L * 1024L * 1024L * 1024L)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_QUOTA_BYTES, clamped)
            .apply()
        return clamped
    }

    fun getCacheRoot(context: Context): File {
        val root = File(context.filesDir, "offline_cache")
        if (!root.exists()) root.mkdirs()
        return root
    }

    fun getCacheStatus(context: Context, db: LifeLensDatabase): OfflineCacheStatus {
        val all = db.offlineCacheDao().listAll()
        val root = getCacheRoot(context)
        return OfflineCacheStatus(
            totalFiles = all.size,
            totalBytes = db.offlineCacheDao().totalCachedBytes(),
            quotaBytes = getQuotaBytes(context),
            availableStorageBytes = root.usableSpace,
            staleCount = all.count { it.cacheState == "STALE" },
            revokedCount = all.count { it.authorizationState == "REVOKED" || it.cacheState == "ACCESS_REVOKED" },
        )
    }

    fun cancelDownload(laptopId: String, remoteFileId: String): Boolean {
        val key = "$laptopId:$remoteFileId"
        val flag = activeDownloads[key] ?: return false
        flag.set(true)
        return true
    }

    fun sanitizeFileName(rawName: String): String {
        val base = File(rawName).name.trim()
        require(base.isNotEmpty() && base != "." && base != ".." && !base.contains("..")) {
            "Invalid remote filename."
        }
        return base.replace(Regex("[^A-Za-z0-9._\\- ()]"), "_").take(180).ifBlank { "cached_file" }
    }

    fun saveFileOffline(
        context: Context,
        db: LifeLensDatabase,
        laptopId: String,
        remoteFileId: String,
        externalCancellation: AtomicBoolean = AtomicBoolean(false),
        onProgress: ((downloaded: Long, total: Long) -> Unit)? = null,
    ): OfflineSaveResult {
        val laptop = CredentialStore.listPairedLaptops(context).firstOrNull { it.laptopId == laptopId }
            ?: return OfflineSaveResult(false, error = "Paired laptop not found.")
        if ("files:download" !in laptop.scopes) {
            return OfflineSaveResult(false, error = "This paired device does not have files:download permission.")
        }

        val downloadKey = "$laptopId:$remoteFileId"
        val cancelFlag = AtomicBoolean(false)
        if (activeDownloads.putIfAbsent(downloadKey, cancelFlag) != null) {
            return OfflineSaveResult(false, error = "A download for this file is already in progress.")
        }

        val tempDir = File(getCacheRoot(context), ".tmp").apply { mkdirs() }
        val tempFile = File(tempDir, "dl_${UUID.randomUUID().toString().replace("-", "")}.part")

        try {
            if (externalCancellation.get() || cancelFlag.get()) {
                return OfflineSaveResult(false, error = "Cancelled.")
            }
            val metaRes = SecureLaptopClient.fetchFileMetadata(context, laptopId, remoteFileId, cancelFlag)
            if (metaRes.statusCode == 401 || metaRes.statusCode == 403) {
                db.offlineCacheDao().updateAuthorizationForLaptop(
                    laptopId,
                    "ACCESS_REVOKED",
                    "REVOKED",
                    "Access revoked (HTTP ${metaRes.statusCode})",
                )
                return OfflineSaveResult(false, error = "Laptop access revoked or unshared (HTTP ${metaRes.statusCode}).")
            }
            if (metaRes.statusCode !in 200..299) {
                return OfflineSaveResult(false, error = metaRes.error ?: "Unable to fetch file metadata (HTTP ${metaRes.statusCode}).")
            }
            val metaJson = metaRes.asJson()
                ?: return OfflineSaveResult(false, error = "Invalid metadata response.")
            val fileName = sanitizeFileName(metaJson.optString("file_name", "document"))
            val expectedSize = metaJson.optLong("size_bytes", 0L)
            val remoteModifiedMs = (metaJson.optDouble("modified_at", 0.0) * 1000.0).toLong()
            val expectedSha = metaJson.optString("sha256").takeIf { it.isNotBlank() && it != "null" }
            val mimeType = metaJson.optString("mime_type", "application/octet-stream")
            val remoteSourceId = metaJson.optString("source_id").takeIf { it.isNotBlank() && it != "null" }

            if (expectedSize > MAX_SINGLE_FILE_BYTES) {
                return OfflineSaveResult(false, error = "File exceeds the 50 MiB offline download limit.")
            }

            val existing = db.offlineCacheDao().getByRemoteKey(laptop.deviceId, remoteFileId)
            if (existing != null &&
                existing.cacheState == "AVAILABLE" &&
                existing.authorizationState == "AUTHORIZED" &&
                expectedSha != null &&
                existing.contentHash == expectedSha &&
                File(existing.storagePath).exists()
            ) {
                return OfflineSaveResult(true, entry = existing, alreadyCached = true)
            }

            val currentBytes = db.offlineCacheDao().totalCachedBytes() - (existing?.fileSize ?: 0L)
            val quotaBytes = getQuotaBytes(context)
            if (currentBytes + expectedSize > quotaBytes) {
                return OfflineSaveResult(
                    false,
                    error = "Offline cache quota exceeded (${(currentBytes + expectedSize) / (1024 * 1024)} MiB > ${quotaBytes / (1024 * 1024)} MiB).",
                )
            }
            val cacheRoot = getCacheRoot(context)
            if (cacheRoot.usableSpace < expectedSize + (5L * 1024L * 1024L)) {
                return OfflineSaveResult(false, error = "Insufficient device storage space.")
            }

            val dlRes = SecureLaptopClient.downloadRemoteFile(
                context = context,
                laptopId = laptopId,
                fileId = remoteFileId,
                destFile = tempFile,
                maxBytes = MAX_SINGLE_FILE_BYTES,
                cancellation = cancelFlag,
                onProgress = { dl, tot ->
                    if (externalCancellation.get()) cancelFlag.set(true)
                    onProgress?.invoke(dl, tot)
                },
            )
            if (dlRes.statusCode !in 200..299 || !tempFile.exists()) {
                return OfflineSaveResult(false, error = dlRes.error ?: "Download failed (HTTP ${dlRes.statusCode}).")
            }

            val actualSha = computeSha256(tempFile)
            val serverSha = dlRes.sha256Header?.trim()?.lowercase() ?: expectedSha?.trim()?.lowercase()
            if (serverSha != null && actualSha != serverSha) {
                return OfflineSaveResult(false, error = "Integrity verification failed (SHA-256 mismatch).")
            }

            val cacheId = existing?.cacheId ?: "off_${UUID.randomUUID().toString().replace("-", "").take(12)}"
            val deviceDir = File(cacheRoot, laptop.deviceId.replace(Regex("[^A-Za-z0-9._-]"), "_")).apply { mkdirs() }
            val ext = fileName.substringAfterLast('.', "").lowercase()
            val plainSize = tempFile.length()
            val finalEncFile = File(deviceDir, "$cacheId.enc")
            if (finalEncFile.exists()) finalEncFile.delete()
            encryptBytesToFile(tempFile.readBytes(), finalEncFile)

            val now = System.currentTimeMillis()
            val localSourceId = "offline_cache:${laptop.deviceId}"
            val localFileId = existing?.localFileId ?: "fil_$cacheId"
            val category = inferCategory(mimeType, ext)
            val modMs = dlRes.modifiedAtHeader?.toDoubleOrNull()?.let { (it * 1000.0).toLong() } ?: remoteModifiedMs

            // Register source + content + file in Room DB inside app-private storage
            val existingSourceCount = db.fileDao().listAllForSource(localSourceId).size
            db.sourceDao().upsert(
                SourceEntity(
                    sourceId = localSourceId,
                    displayName = "${laptop.displayName} (Offline Cache)",
                    category = "offline_cache",
                    uriString = Uri.fromFile(deviceDir).toString(),
                    grantedFlags = 0,
                    permissionStatus = "granted",
                    createdAt = now,
                    lastSuccessfulScanAt = now,
                    lastAttemptedScanAt = now,
                    scanStatus = "completed",
                    available = true,
                    fileCount = existingSourceCount + 1,
                    lastError = null,
                    lastReconciledAt = now,
                ),
            )
            val contentId = "cnt_$actualSha"
            if (db.contentDao().findByHash(actualSha) == null) {
                db.contentDao().upsert(
                    ContentEntity(
                        contentId = contentId,
                        sha256 = actualSha,
                        sizeBytes = plainSize,
                        processingState = IndexingState.DISCOVERED,
                        extractionVersion = DocumentExtractionPipeline.PROCESSING_VERSION,
                        metadataJson = "{}",
                        createdAt = now,
                        updatedAt = now,
                    ),
                )
            }
            val fileEntity = FileEntity(
                fileId = localFileId,
                sourceId = localSourceId,
                nativeDocumentId = remoteFileId,
                uriString = Uri.fromFile(tempFile).toString(),
                displayName = fileName,
                extension = ext,
                mimeType = mimeType,
                category = category,
                sizeBytes = plainSize,
                modifiedAt = modMs,
                firstDiscoveredAt = existing?.downloadedAt ?: now,
                lastObservedAt = now,
                contentHash = actualSha,
                contentId = contentId,
                accessStatus = AccessStatus.ACCESSIBLE.wireName,
                indexingStatus = IndexingState.DISCOVERED,
                processingVersion = DocumentExtractionPipeline.PROCESSING_VERSION,
                extractionStatus = "PENDING",
                errorStatus = null,
            )
            if (db.fileDao().getById(localFileId) == null) {
                db.fileDao().upsert(fileEntity)
            } else {
                db.fileDao().updateFileMetadataAndContent(
                    fileId = localFileId,
                    uriString = fileEntity.uriString,
                    displayName = fileEntity.displayName,
                    extension = fileEntity.extension,
                    mimeType = fileEntity.mimeType,
                    category = fileEntity.category,
                    sizeBytes = fileEntity.sizeBytes,
                    modifiedAt = fileEntity.modifiedAt,
                    lastObservedAt = now,
                    contentHash = actualSha,
                    contentId = contentId,
                    accessStatus = AccessStatus.ACCESSIBLE.wireName,
                    indexingStatus = IndexingState.DISCOVERED,
                    processingVersion = DocumentExtractionPipeline.PROCESSING_VERSION,
                    extractionStatus = "PENDING",
                    errorStatus = null,
                )
            }

            // Trigger local extraction + OCR + semantic + visual pipelines while tempFile exists,
            // then point FileEntity to encrypted file and delete tempFile in finally.
            runCatching { DocumentExtractionPipeline.processPendingFiles(context, db, includeDocuments = true, includeImageOcr = true) }
            runCatching { EmbeddingPipeline.generatePendingEmbeddings(context, db) }
            if (category == "image") {
                runCatching { VisualEmbeddingPipeline.generatePendingVisualEmbeddings(context, db) }
            }

            val entry = OfflineCachedFileEntity(
                cacheId = cacheId,
                laptopId = laptop.laptopId,
                laptopDeviceId = laptop.deviceId,
                laptopName = laptop.displayName,
                remoteFileId = remoteFileId,
                remoteSourceId = remoteSourceId,
                fileName = fileName,
                fileType = category,
                mimeType = mimeType,
                contentHash = actualSha,
                fileSize = plainSize,
                remoteModifiedAt = modMs,
                downloadedAt = existing?.downloadedAt ?: now,
                lastSyncedAt = now,
                localSourceId = localSourceId,
                localFileId = localFileId,
                localContentId = contentId,
                storagePath = finalEncFile.absolutePath,
                cacheState = "AVAILABLE",
                authorizationState = "AUTHORIZED",
                errorMessage = null,
            )
            db.offlineCacheDao().upsert(entry)
            return OfflineSaveResult(true, entry = entry)
        } finally {
            activeDownloads.remove(downloadKey)
            if (tempFile.exists()) tempFile.delete()
        }
    }

    fun removeOfflineFile(db: LifeLensDatabase, cacheId: String): Boolean {
        val entry = db.offlineCacheDao().getById(cacheId) ?: return false
        runCatching { File(entry.storagePath).delete() }
        db.fileDao().deleteByIds(listOf(entry.localFileId))
        db.offlineCacheDao().deleteById(cacheId)
        return true
    }

    fun purgeRevokedFiles(db: LifeLensDatabase): Int {
        val revoked = db.offlineCacheDao().listAll().filter {
            it.authorizationState == "REVOKED" || it.cacheState == "ACCESS_REVOKED"
        }
        var removed = 0
        for (item in revoked) {
            if (removeOfflineFile(db, item.cacheId)) removed++
        }
        return removed
    }

    fun getOfflinePreviewDataUrl(db: LifeLensDatabase, cacheId: String, maxBytes: Int = 6 * 1024 * 1024): String? {
        val entry = db.offlineCacheDao().getById(cacheId) ?: return null
        if (entry.authorizationState != "AUTHORIZED") return null
        val file = File(entry.storagePath)
        if (!file.exists() || !file.isFile || entry.fileSize > maxBytes) return null
        val bytes = decryptFileBytes(file) ?: return null
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        return "data:${entry.mimeType};base64,$b64"
    }

    private fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val r = input.read(buf)
                if (r <= 0) break
                digest.update(buf, 0, r)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun inferCategory(mime: String, ext: String): String {
        val m = mime.lowercase()
        val e = ext.lowercase()
        return when {
            m.startsWith("image/") || e in setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "heif") -> "image"
            e == "pdf" || m == "application/pdf" -> "pdf"
            else -> "document"
        }
    }
}
