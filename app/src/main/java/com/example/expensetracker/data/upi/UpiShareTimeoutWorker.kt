package com.example.expensetracker.data.upi

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkManager
import androidx.work.WorkerParameters

class UpiShareTimeoutWorker(appContext: Context, parameters: WorkerParameters) :
    CoroutineWorker(appContext, parameters) {

    override suspend fun doWork(): Result {
        val queueId = inputData.getString(KEY_QUEUE_ID) ?: return Result.failure()
        val failed = UpiShareQueueStore(applicationContext).failIfActive(
            id = queueId,
            stage = UpiShareTimeoutPolicy.TIMEOUT_STAGE,
            resultCode = UpiShareTimeoutPolicy.TIMEOUT_RESULT_CODE,
        )
        if (failed) {
            SharePipelineTrace.log(
                UpiShareTimeoutPolicy.TIMEOUT_STAGE,
                UpiShareTimeoutPolicy.TIMEOUT_RESULT_CODE,
            )
            WorkManager.getInstance(applicationContext)
                .cancelAllWorkByTag("upi-share-$queueId")
        }
        return Result.success()
    }

    companion object {
        const val KEY_QUEUE_ID = "upi_timeout_queue_id"
        fun uniqueWorkName(queueId: String): String = "upi-share-timeout-$queueId"
    }
}