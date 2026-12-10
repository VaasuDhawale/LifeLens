package com.vaasudhawale.lifelens.permissions

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import com.vaasudhawale.lifelens.storage.PermissionStatus
import com.vaasudhawale.lifelens.storage.SourceCategory
import com.vaasudhawale.lifelens.storage.SourceRecord
import com.vaasudhawale.lifelens.storage.SourceRegistry

object PermissionManager {

    fun takePersistableReadPermission(context: Context, uri: Uri): PermissionStatus {
        return try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
            val persisted = context.contentResolver.persistedUriPermissions.any {
                it.uri == uri && it.isReadPermission
            }
            if (persisted) PermissionStatus.GRANTED else PermissionStatus.TEMPORARY
        } catch (_: SecurityException) {
            PermissionStatus.TEMPORARY
        } catch (_: IllegalArgumentException) {
            PermissionStatus.TEMPORARY
        }
    }

    fun verifySourcePermission(context: Context, source: SourceRecord): PermissionStatus {
        if (source.category == SourceCategory.PHOTO_LIBRARY) {
            return photoLibraryPermissionStatus(context)
        }
        val uri = runCatching { Uri.parse(source.uriString) }.getOrNull()
            ?: return PermissionStatus.REVOKED

        val hasPersisted = context.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission
        }
        val canReadNow = canReadUri(context, uri, isTree = source.category == SourceCategory.FOLDER)
        return when {
            hasPersisted && canReadNow -> PermissionStatus.GRANTED
            canReadNow -> PermissionStatus.TEMPORARY
            else -> PermissionStatus.REVOKED
        }
    }

    fun canReadUri(context: Context, uri: Uri, isTree: Boolean): Boolean {
        return try {
            if (isTree) {
                val doc = DocumentFile.fromTreeUri(context, uri)
                doc != null && doc.exists() && doc.canRead()
            } else {
                val perm = context.checkCallingOrSelfUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
                if (perm == PackageManager.PERMISSION_GRANTED) {
                    true
                } else {
                    context.contentResolver.query(uri, arrayOf("_display_name"), null, null, null)?.use {
                        it.moveToFirst()
                    } ?: false
                }
            }
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    fun releaseUriPermissionIfUnused(
        context: Context,
        uriString: String,
        registry: SourceRegistry,
        excludingSourceId: String,
    ) {
        if (registry.hasOtherSourceForUri(uriString, excludingSourceId)) return
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return
        try {
            val isPersisted = context.contentResolver.persistedUriPermissions.any { it.uri == uri }
            if (isPersisted) {
                context.contentResolver.releasePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        } catch (_: SecurityException) {
            // Provider already revoked or does not support release.
        }
    }

    fun photoLibraryPermissionStatus(context: Context): PermissionStatus {
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> {
                val full = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.READ_MEDIA_IMAGES,
                ) == PackageManager.PERMISSION_GRANTED
                if (full) {
                    PermissionStatus.GRANTED
                } else {
                    val partial = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
                    ) == PackageManager.PERMISSION_GRANTED
                    if (partial) PermissionStatus.PARTIAL else PermissionStatus.DENIED
                }
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.READ_MEDIA_IMAGES,
                ) == PackageManager.PERMISSION_GRANTED
                if (granted) PermissionStatus.GRANTED else PermissionStatus.DENIED
            }
            else -> {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                ) == PackageManager.PERMISSION_GRANTED
                if (granted) PermissionStatus.GRANTED else PermissionStatus.DENIED
            }
        }
    }

    fun requiredPhotoPermissions(): Array<String> {
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            )
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
            )
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }
}
