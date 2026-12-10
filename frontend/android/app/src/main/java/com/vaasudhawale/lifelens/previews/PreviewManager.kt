package com.vaasudhawale.lifelens.previews

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.util.Base64
import com.vaasudhawale.lifelens.media.ImageDecoderCompat
import com.vaasudhawale.lifelens.permissions.PermissionManager
import com.vaasudhawale.lifelens.storage.AccessStatus
import com.vaasudhawale.lifelens.storage.AppPrivateStorage
import com.vaasudhawale.lifelens.storage.DiscoveredFileRecord
import com.vaasudhawale.lifelens.storage.PermissionStatus
import com.vaasudhawale.lifelens.storage.SecureStreamReader
import com.vaasudhawale.lifelens.storage.SourceRegistry
import com.vaasudhawale.lifelens.storage.StreamReadResult
import java.io.ByteArrayOutputStream
import java.io.File

data class CacheStatus(
    val entryCount: Int,
    val totalBytes: Long,
    val maxBytes: Long,
)

sealed class PreviewPayload {
    data class ImageData(val dataUrl: String, val width: Int, val height: Int, val fromCache: Boolean) : PreviewPayload()
    data class TextData(val text: String, val truncated: Boolean) : PreviewPayload()
    data class Unavailable(val code: String, val message: String) : PreviewPayload()
}

object PreviewManager {
    private const val MAX_CACHE_BYTES = 10L * 1024L * 1024L
    private const val MAX_CACHE_ENTRIES = 60
    private const val CACHE_TTL_MS = 24L * 60L * 60L * 1000L
    private const val THUMB_SIZE = 256
    private const val PREVIEW_SIZE = 1080
    private const val PDF_PREVIEW_WIDTH = 900

    private val lock = Any()

    fun getCacheStatus(context: Context): CacheStatus = synchronized(lock) {
        val dir = AppPrivateStorage.previewCacheDir(context)
        val files = dir.listFiles()?.filter { it.isFile }.orEmpty()
        CacheStatus(
            entryCount = files.size,
            totalBytes = files.sumOf { it.length() },
            maxBytes = MAX_CACHE_BYTES,
        )
    }

    fun clearCache(context: Context): Int = synchronized(lock) {
        AppPrivateStorage.clearPreviewCache(context)
    }

    fun invalidateFile(context: Context, fileId: String) = synchronized(lock) {
        val dir = AppPrivateStorage.previewCacheDir(context)
        dir.listFiles()?.forEach { file ->
            if (file.isFile && file.name.startsWith("${fileId}_")) {
                file.delete()
            }
        }
    }

    fun getThumbnail(context: Context, registry: SourceRegistry, fileId: String): PreviewPayload {
        return getImageOrPdfPreview(context, registry, fileId, THUMB_SIZE, "thumb", quality = 75)
    }

    fun getPreview(context: Context, registry: SourceRegistry, fileId: String): PreviewPayload {
        val record = registry.getFileRecord(fileId)
            ?: return PreviewPayload.Unavailable("NOT_FOUND", "File not found in authorized sources.")

        val accessFailure = validateAccess(context, registry, record)
        if (accessFailure != null) return accessFailure

        val mime = record.mimeType.lowercase()
        val ext = record.extension.lowercase()
        return when {
            mime.startsWith("image/") ->
                getImageOrPdfPreview(context, registry, fileId, PREVIEW_SIZE, "preview", quality = 85)
            ext == "pdf" || mime == "application/pdf" ->
                getImageOrPdfPreview(context, registry, fileId, PDF_PREVIEW_WIDTH, "pdf", quality = 85)
            mime.startsWith("text/") || ext in setOf("txt", "md", "markdown", "csv", "json", "log", "tsv") ->
                readTextPreview(context, registry, fileId)
            else ->
                PreviewPayload.Unavailable(
                    "UNSUPPORTED",
                    "In-app preview is not available for .${ext.ifBlank { "binary" }} files. Metadata is still available.",
                )
        }
    }

    private fun validateAccess(
        context: Context,
        registry: SourceRegistry,
        record: DiscoveredFileRecord,
    ): PreviewPayload.Unavailable? {
        if (record.isCloudOnly || record.accessStatus == AccessStatus.CLOUD_ONLY) {
            return PreviewPayload.Unavailable("CLOUD_ONLY", "This file is cloud-only and not downloaded locally.")
        }
        val source = registry.getSource(record.sourceId)
            ?: return PreviewPayload.Unavailable("SOURCE_MISSING", "Parent source was removed.")
        val perm = PermissionManager.verifySourcePermission(context, source)
        if (perm == PermissionStatus.REVOKED || perm == PermissionStatus.DENIED) {
            registry.updateSourcePermission(source.sourceId, perm)
            return PreviewPayload.Unavailable("PERMISSION_REVOKED", "Permission to access this source was revoked.")
        }
        return null
    }

    private fun readTextPreview(
        context: Context,
        registry: SourceRegistry,
        fileId: String,
    ): PreviewPayload {
        return when (val res = SecureStreamReader.readBoundedBytes(
            context = context,
            registry = registry,
            fileId = fileId,
            maxBytes = SecureStreamReader.DEFAULT_PREVIEW_TEXT_BYTES,
        )) {
            is StreamReadResult.Success -> {
                val text = res.bytes.toString(Charsets.UTF_8)
                PreviewPayload.TextData(text = text, truncated = res.truncated)
            }
            is StreamReadResult.Failure -> PreviewPayload.Unavailable(res.code, res.message)
        }
    }

    private fun getImageOrPdfPreview(
        context: Context,
        registry: SourceRegistry,
        fileId: String,
        maxDimension: Int,
        kind: String,
        quality: Int,
    ): PreviewPayload {
        val record = registry.getFileRecord(fileId)
            ?: return PreviewPayload.Unavailable("NOT_FOUND", "File not found in authorized sources.")
        val accessFailure = validateAccess(context, registry, record)
        if (accessFailure != null) return accessFailure

        val cacheKey = "${record.fileId}_${kind}_${record.modifiedAt}_${record.sizeBytes}.jpg"
        val cacheDir = AppPrivateStorage.previewCacheDir(context)
        val cacheFile = File(cacheDir, cacheKey)

        synchronized(lock) {
            if (cacheFile.exists() && (System.currentTimeMillis() - cacheFile.lastModified() <= CACHE_TTL_MS)) {
                val bytes = runCatching { cacheFile.readBytes() }.getOrNull()
                if (bytes != null && bytes.isNotEmpty()) {
                    cacheFile.setLastModified(System.currentTimeMillis())
                    val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                    return PreviewPayload.ImageData("data:image/jpeg;base64,$b64", maxDimension, maxDimension, fromCache = true)
                }
            }
        }

        val uri = runCatching { Uri.parse(record.uriString) }.getOrNull()
            ?: return PreviewPayload.Unavailable("INVALID_URI", "Invalid document URI.")

        val bitmap: Bitmap? = if (record.extension.lowercase() == "pdf" || record.mimeType == "application/pdf") {
            renderPdfFirstPage(context, uri, maxDimension)
        } else if (record.mimeType.startsWith("image/")) {
            ImageDecoderCompat.decodeSubsampledBitmap(context, uri, maxDimension, maxDimension)
        } else {
            null
        }

        if (bitmap == null) {
            return PreviewPayload.Unavailable("DECODE_FAILED", "Unable to render preview safely (unsupported, corrupted, or exceeds pixel limit).")
        }

        return try {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            val jpegBytes = out.toByteArray()
            val w = bitmap.width
            val h = bitmap.height

            synchronized(lock) {
                evictIfNeededLocked(cacheDir, jpegBytes.size.toLong())
                val tmp = File(cacheDir, "$cacheKey.tmp")
                runCatching {
                    tmp.writeBytes(jpegBytes)
                    if (cacheFile.exists()) cacheFile.delete()
                    tmp.renameTo(cacheFile)
                }.onFailure { tmp.delete() }
            }

            val b64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
            PreviewPayload.ImageData("data:image/jpeg;base64,$b64", w, h, fromCache = false)
        } finally {
            bitmap.recycle()
        }
    }

    private fun renderPdfFirstPage(context: Context, uri: Uri, targetWidth: Int): Bitmap? {
        return try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    if (renderer.pageCount <= 0) return null
                    renderer.openPage(0).use { page ->
                        val scale = (targetWidth.toFloat() / page.width.coerceAtLeast(1)).coerceAtMost(2.0f)
                        val width = (page.width * scale).toInt().coerceIn(1, 1400)
                        val height = (page.height * scale).toInt().coerceIn(1, 2000)
                        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        val canvas = Canvas(bmp)
                        canvas.drawColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp
                    }
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun evictIfNeededLocked(cacheDir: File, incomingBytes: Long) {
        val now = System.currentTimeMillis()
        val files = cacheDir.listFiles()?.filter { it.isFile }?.toMutableList() ?: return
        files.removeAll { file ->
            if (now - file.lastModified() > CACHE_TTL_MS) {
                file.delete()
                true
            } else {
                false
            }
        }
        files.sortBy { it.lastModified() }
        var totalSize = files.sumOf { it.length() }
        while (files.isNotEmpty() && (files.size >= MAX_CACHE_ENTRIES || totalSize + incomingBytes > MAX_CACHE_BYTES)) {
            val oldest = files.removeAt(0)
            totalSize -= oldest.length()
            oldest.delete()
        }
    }
}
