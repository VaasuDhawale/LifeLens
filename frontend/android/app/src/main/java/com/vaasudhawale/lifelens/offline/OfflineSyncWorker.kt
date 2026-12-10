package com.vaasudhawale.lifelens.offline

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.vaasudhawale.lifelens.database.LifeLensDatabase

class OfflineSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : Worker(appContext, params) {
    override fun doWork(): Result {
        val db = LifeLensDatabase.getInstance(applicationContext)
        val summary = OfflineSyncManager.syncSelectedFiles(applicationContext, db)
        return if (summary.failed > 0 && summary.checked == summary.failed) {
            Result.retry()
        } else {
            Result.success()
        }
    }
}
