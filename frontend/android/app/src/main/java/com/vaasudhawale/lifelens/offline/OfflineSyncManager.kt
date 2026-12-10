package com.vaasudhawale.lifelens.offline

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.vaasudhawale.lifelens.database.LifeLensDatabase
import com.vaasudhawale.lifelens.networking.SecureLaptopClient
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class OfflineSyncSettings(
    val autoSyncEnabled: Boolean = false,
    val wifiOnly: Boolean = true,
    val chargingOnly: Boolean = false,
    val purgeRevokedOnSync: Boolean = true,
)

data class OfflineSyncSummary(
    val checked: Int,
    val upToDate: Int,
    val updated: Int,
    val markedStale: Int,
    val markedDeleted: Int,
    val markedRevoked: Int,
    val failed: Int,
    val lastSyncedAt: Long,
)

object OfflineSyncManager {
    private const val PREFS_NAME = "lifelens_offline_sync_prefs"
    private const val KEY_AUTO_SYNC = "auto_sync_enabled"
    private const val KEY_WIFI_ONLY = "wifi_only"
    private const val KEY_CHARGING_ONLY = "charging_only"
    private const val KEY_PURGE_REVOKED = "purge_revoked"
    private const val KEY_LAST_SYNC_AT = "last_sync_at"
    private const val PERIODIC_WORK_NAME = "lifelens_offline_periodic_sync"
    private const val ONE_TIME_WORK_NAME = "lifelens_offline_manual_sync"

    fun getSettings(context: Context): OfflineSyncSettings {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return OfflineSyncSettings(
            autoSyncEnabled = prefs.getBoolean(KEY_AUTO_SYNC, false),
            wifiOnly = prefs.getBoolean(KEY_WIFI_ONLY, true),
            chargingOnly = prefs.getBoolean(KEY_CHARGING_ONLY, false),
            purgeRevokedOnSync = prefs.getBoolean(KEY_PURGE_REVOKED, true),
        )
    }

    fun updateSettings(context: Context, settings: OfflineSyncSettings): OfflineSyncSettings {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_SYNC, settings.autoSyncEnabled)
            .putBoolean(KEY_WIFI_ONLY, settings.wifiOnly)
            .putBoolean(KEY_CHARGING_ONLY, settings.chargingOnly)
            .putBoolean(KEY_PURGE_REVOKED, settings.purgeRevokedOnSync)
            .apply()
        scheduleOrCancelPeriodicSync(context, settings)
        return settings
    }

    fun getLastSyncTimestamp(context: Context): Long {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getLong(KEY_LAST_SYNC_AT, 0L)
    }

    fun enqueueOneTimeSync(context: Context) {
        val settings = getSettings(context)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (settings.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresCharging(settings.chargingOnly)
            .setRequiresBatteryNotLow(true)
            .build()
        val req = OneTimeWorkRequestBuilder<OfflineSyncWorker>()
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(ONE_TIME_WORK_NAME, ExistingWorkPolicy.KEEP, req)
    }

    private fun scheduleOrCancelPeriodicSync(context: Context, settings: OfflineSyncSettings) {
        val wm = runCatching { WorkManager.getInstance(context) }.getOrNull() ?: return
        if (!settings.autoSyncEnabled) {
            wm.cancelUniqueWork(PERIODIC_WORK_NAME)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (settings.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresCharging(settings.chargingOnly)
            .setRequiresBatteryNotLow(true)
            .build()
        val req = PeriodicWorkRequestBuilder<OfflineSyncWorker>(12, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        wm.enqueueUniquePeriodicWork(PERIODIC_WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    fun syncSelectedFiles(
        context: Context,
        db: LifeLensDatabase,
        cacheIds: List<String>? = null,
        cancellation: AtomicBoolean = AtomicBoolean(false),
    ): OfflineSyncSummary {
        val settings = getSettings(context)
        val targets = if (cacheIds.isNullOrEmpty()) {
            db.offlineCacheDao().listAll()
        } else {
            cacheIds.mapNotNull { db.offlineCacheDao().getById(it) }
        }

        var checked = 0
        var upToDate = 0
        var updated = 0
        var markedStale = 0
        var markedDeleted = 0
        var markedRevoked = 0
        var failed = 0

        for (entry in targets) {
            if (cancellation.get()) break
            checked++
            val meta = SecureLaptopClient.fetchFileMetadata(context, entry.laptopId, entry.remoteFileId, cancellation)
            when (meta.statusCode) {
                401, 403 -> {
                    markedRevoked++
                    db.offlineCacheDao().upsert(
                        entry.copy(
                            cacheState = "ACCESS_REVOKED",
                            authorizationState = "REVOKED",
                            errorMessage = "Remote access revoked (HTTP ${meta.statusCode})",
                        ),
                    )
                    if (settings.purgeRevokedOnSync) {
                        OfflineCacheManager.removeOfflineFile(db, entry.cacheId)
                    }
                }
                404 -> {
                    markedDeleted++
                    db.offlineCacheDao().upsert(
                        entry.copy(
                            cacheState = "REMOTE_DELETED",
                            errorMessage = "Original file was removed or unshared on laptop.",
                        ),
                    )
                }
                in 200..299 -> {
                    val json = meta.asJson()
                    val remoteSha = json?.optString("sha256")?.takeIf { it.isNotBlank() && it != "null" }
                    val remoteModMs = ((json?.optDouble("modified_at", 0.0) ?: 0.0) * 1000.0).toLong()
                    val changed = (remoteSha != null && remoteSha != entry.contentHash) ||
                        (remoteModMs > 0L && remoteModMs > entry.remoteModifiedAt)

                    if (!changed) {
                        upToDate++
                        db.offlineCacheDao().upsert(
                            entry.copy(
                                lastSyncedAt = System.currentTimeMillis(),
                                cacheState = "AVAILABLE",
                                errorMessage = null,
                            ),
                        )
                    } else {
                        // Label as STALE first, preserving previous valid cache until replacement succeeds
                        db.offlineCacheDao().upsert(
                            entry.copy(
                                cacheState = "STALE",
                                errorMessage = "Remote file changed; updating offline copy...",
                            ),
                        )
                        val saveRes = OfflineCacheManager.saveFileOffline(
                            context = context,
                            db = db,
                            laptopId = entry.laptopId,
                            remoteFileId = entry.remoteFileId,
                            externalCancellation = cancellation,
                        )
                        if (saveRes.success) {
                            updated++
                        } else {
                            markedStale++
                            db.offlineCacheDao().upsert(
                                entry.copy(
                                    cacheState = "STALE",
                                    errorMessage = saveRes.error ?: "Update failed; retaining previous offline copy.",
                                ),
                            )
                        }
                    }
                }
                else -> {
                    failed++
                }
            }
        }

        val now = System.currentTimeMillis()
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_SYNC_AT, now)
            .apply()

        return OfflineSyncSummary(
            checked = checked,
            upToDate = upToDate,
            updated = updated,
            markedStale = markedStale,
            markedDeleted = markedDeleted,
            markedRevoked = markedRevoked,
            failed = failed,
            lastSyncedAt = now,
        )
    }
}
