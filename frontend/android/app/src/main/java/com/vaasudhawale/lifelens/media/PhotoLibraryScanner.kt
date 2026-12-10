package com.vaasudhawale.lifelens.media

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.vaasudhawale.lifelens.documents.DocumentScanner
import com.vaasudhawale.lifelens.storage.AccessStatus
import com.vaasudhawale.lifelens.storage.DiscoveredFileRecord
import com.vaasudhawale.lifelens.storage.FileSupportClassifier
import com.vaasudhawale.lifelens.storage.PermissionStatus
import com.vaasudhawale.lifelens.storage.SourceCategory
import java.util.concurrent.atomic.AtomicBoolean

object PhotoLibraryScanner {
    const val DEFAULT_PAGE_LIMIT = 200
    const val MAX_TOTAL_PHOTOS = 5_000

    fun inspectPhotoPickerUris(
        context: Context,
        uris: List<Uri>,
        sourceId: String,
    ): List<DiscoveredFileRecord> {
        return uris.map { uri ->
            DocumentScanner.inspectDocumentUri(
                context = context,
                uri = uri,
                sourceId = sourceId,
                category = SourceCategory.PHOTO_SELECTION,
            )
        }
    }

    fun scanMediaStoreImages(
        context: Context,
        sourceId: String,
        permissionStatus: PermissionStatus,
        cancellation: AtomicBoolean,
        limit: Int = MAX_TOTAL_PHOTOS,
        onProgress: ((scannedCount: Int) -> Unit)? = null,
    ): List<DiscoveredFileRecord> {
        if (permissionStatus == PermissionStatus.DENIED || permissionStatus == PermissionStatus.REVOKED) {
            return emptyList()
        }

        // Explicitly omit EXIF GPS columns (LATITUDE / LONGITUDE).
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.MIME_TYPE,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.DATE_MODIFIED,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT,
            MediaStore.Images.Media.ORIENTATION,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
        )

        val results = mutableListOf<DiscoveredFileRecord>()
        val sortOrder = "${MediaStore.Images.Media.DATE_MODIFIED} DESC"
        val cappedLimit = limit.coerceIn(1, MAX_TOTAL_PHOTOS)

        try {
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                sortOrder,
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameIdx = cursor.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(MediaStore.Images.Media.MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(MediaStore.Images.Media.SIZE)
                val modIdx = cursor.getColumnIndex(MediaStore.Images.Media.DATE_MODIFIED)
                val widthIdx = cursor.getColumnIndex(MediaStore.Images.Media.WIDTH)
                val heightIdx = cursor.getColumnIndex(MediaStore.Images.Media.HEIGHT)
                val orientIdx = cursor.getColumnIndex(MediaStore.Images.Media.ORIENTATION)
                val bucketIdx = cursor.getColumnIndex(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)

                while (cursor.moveToNext()) {
                    if (cancellation.get() || results.size >= cappedLimit) break
                    val mediaId = cursor.getLong(idIdx)
                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        mediaId,
                    )
                    val displayName = if (nameIdx >= 0) cursor.getString(nameIdx) ?: "Image_$mediaId" else "Image_$mediaId"
                    val mimeType = if (mimeIdx >= 0) cursor.getString(mimeIdx) ?: "image/jpeg" else "image/jpeg"
                    val sizeBytes = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else -1L
                    val modifiedAt = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) * 1000L else 0L
                    val width = if (widthIdx >= 0 && !cursor.isNull(widthIdx)) cursor.getInt(widthIdx) else null
                    val height = if (heightIdx >= 0 && !cursor.isNull(heightIdx)) cursor.getInt(heightIdx) else null
                    val orientation = if (orientIdx >= 0 && !cursor.isNull(orientIdx)) cursor.getInt(orientIdx) else null
                    val albumName = if (bucketIdx >= 0) cursor.getString(bucketIdx) else null

                    val support = FileSupportClassifier.classify(displayName, mimeType)
                    results.add(
                        DiscoveredFileRecord(
                            fileId = FileSupportClassifier.opaqueId("fil", "$sourceId:$contentUri"),
                            sourceId = sourceId,
                            sourceCategory = SourceCategory.PHOTO_LIBRARY,
                            displayName = displayName,
                            extension = support.extension,
                            mimeType = mimeType,
                            sizeBytes = sizeBytes,
                            modifiedAt = modifiedAt,
                            accessStatus = AccessStatus.ACCESSIBLE,
                            previewAvailable = true,
                            extractionSupported = false,
                            isCloudOnly = false,
                            uriString = contentUri.toString(),
                            width = width,
                            height = height,
                            orientation = orientation,
                            albumName = albumName,
                        )
                    )
                    if (results.size % 50 == 0) {
                        onProgress?.invoke(results.size)
                    }
                }
            }
        } catch (_: SecurityException) {
            return emptyList()
        }

        onProgress?.invoke(results.size)
        return results
    }
}
