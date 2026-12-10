package com.vaasudhawale.lifelens.indexing

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class IndexingWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : Worker(appContext, workerParams) {

    private val cancellation = AtomicBoolean(false)

    override fun onStopped() {
        cancellation.set(true)
        super.onStopped()
    }

    override fun doWork(): Result {
        val sourceId = inputData.getString(KEY_SOURCE_ID)
        val jobType = inputData.getString(KEY_JOB_TYPE) ?: "INCREMENTAL"
        val repo = IndexingRepository(applicationContext)
        repo.ensureInitialized()

        return try {
            if (sourceId != null) {
                val job = repo.indexSource(sourceId, jobType = jobType, cancellation = cancellation)
                if (job.jobState == "FAILED") Result.retry() else Result.success()
            } else {
                for (src in repo.listSources()) {
                    if (isStopped) {
                        cancellation.set(true)
                        break
                    }
                    repo.indexSource(src.sourceId, jobType = jobType, cancellation = cancellation)
                }
                Result.success()
            }
        } catch (_: Exception) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    companion object {
        const val KEY_SOURCE_ID = "source_id"
        const val KEY_JOB_TYPE = "job_type"

        fun enqueueSourceIndexing(context: Context, sourceId: String?, jobType: String = "INCREMENTAL") {
            val workName = if (sourceId != null) "lifelens_index_$sourceId" else "lifelens_index_all"
            val request = OneTimeWorkRequestBuilder<IndexingWorker>()
                .setInputData(workDataOf(KEY_SOURCE_ID to sourceId, KEY_JOB_TYPE to jobType))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(workName, ExistingWorkPolicy.KEEP, request)
        }

        fun cancelSourceIndexing(context: Context, sourceId: String?) {
            val workName = if (sourceId != null) "lifelens_index_$sourceId" else "lifelens_index_all"
            WorkManager.getInstance(context).cancelUniqueWork(workName)
        }
    }
}
