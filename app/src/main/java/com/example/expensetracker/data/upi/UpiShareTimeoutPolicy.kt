package com.example.expensetracker.data.upi

internal object UpiShareTimeoutPolicy {
    const val TIMEOUT_MILLIS = 60_000L
    const val TIMEOUT_STAGE = "JOB_TIMEOUT"
    const val TIMEOUT_RESULT_CODE = 198

    fun failIfActive(item: UpiShareQueueItem): UpiShareQueueItem? =
        when (item.status) {
            UpiShareQueueStatus.QUEUED, UpiShareQueueStatus.PROCESSING -> item.copy(
                status = UpiShareQueueStatus.FAILED,
                stage = TIMEOUT_STAGE,
                resultCode = TIMEOUT_RESULT_CODE,
            )
            UpiShareQueueStatus.NEEDS_REVIEW,
            UpiShareQueueStatus.SAVED,
            UpiShareQueueStatus.DUPLICATE,
            UpiShareQueueStatus.FAILED,
            -> null
        }
}