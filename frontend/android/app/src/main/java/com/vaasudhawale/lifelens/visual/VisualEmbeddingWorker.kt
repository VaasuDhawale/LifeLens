package com.vaasudhawale.lifelens.visual

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.vaasudhawale.lifelens.database.LifeLensDatabase
import com.vaasudhawale.lifelens.embeddings.ModelManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

class VisualEmbeddingWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    private val cancelled = AtomicBoolean(false)

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val db = LifeLensDatabase.getInstance(applicationContext)
        val modelId = inputData.getString(KEY_MODEL_ID) ?: ModelManager.DEFAULT_VISUAL_MODEL_ID
        val retryFailed = inputData.getBoolean(KEY_RETRY_FAILED, false)

        val summary = VisualEmbeddingPipeline.generatePendingVisualEmbeddings(
            context = applicationContext,
            db = db,
            modelId = modelId,
            retryFailed = retryFailed,
            cancellation = cancelled,
            onProgress = { processed, total ->
                setProgressAsync(
                    Data.Builder()
                        .putInt(KEY_PROCESSED, processed)
                        .putInt(KEY_TOTAL, total)
                        .build(),
                )
            },
        )

        if (summary.cancelled) {
            Result.failure(Data.Builder().putString("status", "cancelled").build())
        } else if (summary.error != null) {
            Result.failure(Data.Builder().putString("error", summary.error).build())
        } else {
            Result.success(
                Data.Builder()
                    .putInt("processedImages", summary.processedImages)
                    .putInt("reusedImages", summary.reusedImages)
                    .putInt("failedImages", summary.failedImages)
                    .putInt("unsupportedImages", summary.unsupportedImages)
                    .build(),
            )
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "lifelens_visual_embedding_job"
        const val KEY_MODEL_ID = "modelId"
        const val KEY_RETRY_FAILED = "retryFailed"
        const val KEY_PROCESSED = "processed"
        const val KEY_TOTAL = "total"

        fun enqueue(
            context: Context,
            modelId: String = ModelManager.DEFAULT_VISUAL_MODEL_ID,
            chargingOnly: Boolean = false,
            retryFailed: Boolean = false,
        ) {
            val constraints = Constraints.Builder()
                .setRequiresBatteryNotLow(true)
                .setRequiresCharging(chargingOnly)
                .build()

            val data = Data.Builder()
                .putString(KEY_MODEL_ID, modelId)
                .putBoolean(KEY_RETRY_FAILED, retryFailed)
                .build()

            val request = OneTimeWorkRequestBuilder<VisualEmbeddingWorker>()
                .setConstraints(constraints)
                .setInputData(data)
                .build()

            WorkManager.getInstance(context)
                .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
        }
    }
}
