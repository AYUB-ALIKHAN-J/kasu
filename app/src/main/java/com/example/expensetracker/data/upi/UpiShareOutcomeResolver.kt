package com.example.expensetracker.data.upi

object UpiShareOutcomeResolver {
    fun uriFailure(): UpiShareQueueStatus = UpiShareQueueStatus.FAILED

    fun modelFailure(): UpiShareQueueStatus = UpiShareQueueStatus.FAILED

    fun missingFields(): UpiShareQueueStatus = UpiShareQueueStatus.NEEDS_REVIEW

    fun cancelled(): UpiShareQueueStatus = UpiShareQueueStatus.FAILED

    fun saved(): UpiShareQueueStatus = UpiShareQueueStatus.SAVED

    fun duplicate(): UpiShareQueueStatus = UpiShareQueueStatus.DUPLICATE
}
