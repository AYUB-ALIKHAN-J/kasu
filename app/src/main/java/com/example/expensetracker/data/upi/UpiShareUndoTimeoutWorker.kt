package com.example.expensetracker.data.upi

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class UpiShareUndoTimeoutWorker(appContext: Context, parameters: WorkerParameters) :
    CoroutineWorker(appContext, parameters) {

    override suspend fun doWork(): Result {
        val queueId = inputData.getString(KEY_QUEUE_ID) ?: return Result.failure()
        UpiShareQueueStore(applicationContext).expireAutoSaved(queueId)
        return Result.success()
    }

    companion object {
        const val KEY_QUEUE_ID = "upi_undo_queue_id"
        fun uniqueWorkName(queueId: String): String = "upi-share-undo-expiry-$queueId"
    }
}
