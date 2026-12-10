package com.vaasudhawale.lifelens.documents

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.vaasudhawale.lifelens.media.ImageDecoderCompat
import com.vaasudhawale.lifelens.storage.AccessStatus
import com.vaasudhawale.lifelens.storage.DiscoveredFileRecord
import com.vaasudhawale.lifelens.storage.FileSupportClassifier
import com.vaasudhawale.lifelens.storage.SourceCategory
import java.util.concurrent.atomic.AtomicBoolean

data class TreeScanResult(
    val files: List<DiscoveredFileRecord>,
    val inaccessibleCount: Int,
    val cancelled: Boolean,
)

object DocumentScanner {
    const val DEFAULT_MAX_FILES = 5_000
    const val DEFAULT_MAX_DEPTH = 16
    const val DEFAULT_BATCH_SIZE = 50

    fun resolveTreeDisplayName(context: Context, treeUri: Uri): String {
        return runCatching {
            DocumentFile.fromTreeUri(context, treeUri)?.name?.takeIf { it.isNotBlank() }
        }.getOrNull() ?: "Authorized Folder"
    }

    fun inspectDocumentUri(
        context: Context,
        uri: Uri,
        sourceId: String,
        category: SourceCategory,
    ): DiscoveredFileRecord {
        val resolver = context.contentResolver
        var displayName = "Document"
        var sizeBytes = -1L
        var mimeType = resolver.getType(uri) ?: "application/octet-stream"
        var modifiedAt = 0L
        var isCloudOnly = false
        var accessStatus = AccessStatus.ACCESSIBLE

        try {
            resolver.query(uri, null, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) {
                    accessStatus = AccessStatus.MISSING
                } else {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0) {
                        cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                    }
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        sizeBytes = cursor.getLong(sizeIdx)
                    }
                    val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    if (mimeIdx >= 0) {
                        cursor.getString(mimeIdx)?.takeIf { it.isNotBlank() }?.let { mimeType = it }
                    }
                    val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                    if (modIdx >= 0 && !cursor.isNull(modIdx)) {
                        modifiedAt = cursor.getLong(modIdx)
                    }
                    val flagsIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_FLAGS)
                    if (flagsIdx >= 0 && !cursor.isNull(flagsIdx)) {
                        val flags = cursor.getInt(flagsIdx)
                        if ((flags and DocumentsContract.Document.FLAG_VIRTUAL_DOCUMENT) != 0) {
                            isCloudOnly = true
                            accessStatus = AccessStatus.CLOUD_ONLY
                        }
                    }
                }
            } ?: run {
                accessStatus = AccessStatus.MISSING
            }
        } catch (_: SecurityException) {
            accessStatus = AccessStatus.PERMISSION_REVOKED
        } catch (_: Exception) {
            accessStatus = AccessStatus.MISSING
        }

        val support = FileSupportClassifier.classify(displayName, mimeType)
        val dims = if (accessStatus == AccessStatus.ACCESSIBLE && mimeType.startsWith("image/")) {
            ImageDecoderCompat.readImageBounds(context, uri)
        } else {
            null
        }

        return DiscoveredFileRecord(
            fileId = FileSupportClassifier.opaqueId("fil", "$sourceId:$uri"),
            sourceId = sourceId,
            sourceCategory = category,
            displayName = displayName,
            extension = support.extension,
            mimeType = mimeType,
            sizeBytes = sizeBytes,
            modifiedAt = modifiedAt,
            accessStatus = accessStatus,
            previewAvailable = accessStatus == AccessStatus.ACCESSIBLE && support.previewAvailable,
            extractionSupported = support.extractionSupported,
            isCloudOnly = isCloudOnly,
            uriString = uri.toString(),
            width = dims?.width,
            height = dims?.height,
        )
    }

    fun scanTreeUri(
        context: Context,
        treeUri: Uri,
        sourceId: String,
        cancellation: AtomicBoolean,
        maxFiles: Int = DEFAULT_MAX_FILES,
        maxDepth: Int = DEFAULT_MAX_DEPTH,
        batchSize: Int = DEFAULT_BATCH_SIZE,
        onProgress: ((scannedCount: Int, inaccessibleCount: Int) -> Unit)? = null,
    ): TreeScanResult {
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val discovered = mutableListOf<DiscoveredFileRecord>()
        var inaccessibleCount = 0
        val visitedDirs = hashSetOf<String>()
        val stack = ArrayDeque<Pair<String, Int>>()
        stack.addLast(rootDocId to 0)

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_FLAGS,
        )

        while (stack.isNotEmpty()) {
            if (cancellation.get() || discovered.size >= maxFiles) break
            val (dirDocId, depth) = stack.removeLast()
            if (!visitedDirs.add(dirDocId) || depth > maxDepth) continue

            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, dirDocId)
            try {
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                    val flagsIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_FLAGS)

                    while (cursor.moveToNext()) {
                        if (cancellation.get() || discovered.size >= maxFiles) break
                        val docId = cursor.getString(idIdx) ?: continue
                        val mimeType = if (mimeIdx >= 0) cursor.getString(mimeIdx) ?: "application/octet-stream" else "application/octet-stream"
                        if (mimeType == DocumentsContract.Document.MIME_TYPE_DIR) {
                            if (depth + 1 <= maxDepth) {
                                stack.addLast(docId to (depth + 1))
                            }
                            continue
                        }

                        val displayName = if (nameIdx >= 0) cursor.getString(nameIdx) ?: "Document" else "Document"
                        val sizeBytes = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else -1L
                        val modifiedAt = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                        val flags = if (flagsIdx >= 0 && !cursor.isNull(flagsIdx)) cursor.getInt(flagsIdx) else 0
                        val isCloudOnly = (flags and DocumentsContract.Document.FLAG_VIRTUAL_DOCUMENT) != 0
                        val childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        val support = FileSupportClassifier.classify(displayName, mimeType)

                        val accessStatus = if (isCloudOnly) AccessStatus.CLOUD_ONLY else AccessStatus.ACCESSIBLE
                        discovered.add(
                            DiscoveredFileRecord(
                                fileId = FileSupportClassifier.opaqueId("fil", "$sourceId:$childUri"),
                                sourceId = sourceId,
                                sourceCategory = SourceCategory.FOLDER,
                                displayName = displayName,
                                extension = support.extension,
                                mimeType = mimeType,
                                sizeBytes = sizeBytes,
                                modifiedAt = modifiedAt,
                                accessStatus = accessStatus,
                                previewAvailable = accessStatus == AccessStatus.ACCESSIBLE && support.previewAvailable,
                                extractionSupported = support.extractionSupported,
                                isCloudOnly = isCloudOnly,
                                uriString = childUri.toString(),
                            )
                        )
                        if (discovered.size % batchSize == 0) {
                            onProgress?.invoke(discovered.size, inaccessibleCount)
                        }
                    }
                }
            } catch (_: SecurityException) {
                inaccessibleCount++
            } catch (_: Exception) {
                inaccessibleCount++
            }
        }

        onProgress?.invoke(discovered.size, inaccessibleCount)
        return TreeScanResult(
            files = discovered,
            inaccessibleCount = inaccessibleCount,
            cancelled = cancellation.get(),
        )
    }
}
