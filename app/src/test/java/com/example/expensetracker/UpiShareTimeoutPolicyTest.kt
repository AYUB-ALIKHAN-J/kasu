package com.example.expensetracker

import com.example.expensetracker.data.upi.UpiShareQueueItem
import com.example.expensetracker.data.upi.UpiShareQueueStatus
import com.example.expensetracker.data.upi.UpiShareTimeoutPolicy
import com.example.expensetracker.data.upi.UpiSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class UpiShareTimeoutPolicyTest {
    @Test
    fun `timed out processing job becomes failed and retains its screenshot`() {
        val processing = UpiShareQueueItem(
            id = "fake-queue-id",
            status = UpiShareQueueStatus.PROCESSING,
            source = UpiSource.GPAY,
            imagePath = "/private/fake-screenshot.img",
            stage = "OCR_STARTED",
            resultCode = 125,
        )

        val timedOut = UpiShareTimeoutPolicy.failIfActive(processing)

        assertNotNull(timedOut)
        assertEquals(UpiShareQueueStatus.FAILED, timedOut.status)
        assertEquals(UpiShareTimeoutPolicy.TIMEOUT_STAGE, timedOut.stage)
        assertEquals(UpiShareTimeoutPolicy.TIMEOUT_RESULT_CODE, timedOut.resultCode)
        assertEquals(processing.imagePath, timedOut.imagePath)
        assertEquals(false, timedOut.status == UpiShareQueueStatus.PROCESSING)
    }

    @Test
    fun `timeout does not overwrite an already terminal job`() {
        val saved = UpiShareQueueItem(
            id = "fake-queue-id",
            status = UpiShareQueueStatus.SAVED,
            source = UpiSource.PHONEPE,
        )

        assertNull(UpiShareTimeoutPolicy.failIfActive(saved))
    }
}
