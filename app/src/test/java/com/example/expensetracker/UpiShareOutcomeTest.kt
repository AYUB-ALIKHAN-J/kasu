package com.example.expensetracker

import com.example.expensetracker.data.upi.UpiShareOutcomeResolver
import com.example.expensetracker.data.upi.UpiShareQueueStatus
import kotlin.test.Test
import kotlin.test.assertEquals

class UpiShareOutcomeTest {
    @Test
    fun uriCannotBeReadEndsInVisibleFailure() {
        assertEquals(UpiShareQueueStatus.FAILED, UpiShareOutcomeResolver.uriFailure())
    }

    @Test
    fun modelLoadFailureEndsInVisibleFailure() {
        assertEquals(UpiShareQueueStatus.FAILED, UpiShareOutcomeResolver.modelFailure())
    }

    @Test
    fun parserMissingFieldsEndsInNeedsReview() {
        assertEquals(UpiShareQueueStatus.NEEDS_REVIEW, UpiShareOutcomeResolver.missingFields())
    }

    @Test
    fun cancelledJobEndsInVisibleFailure() {
        assertEquals(UpiShareQueueStatus.FAILED, UpiShareOutcomeResolver.cancelled())
    }
}
