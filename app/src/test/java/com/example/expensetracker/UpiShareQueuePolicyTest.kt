package com.example.expensetracker

import com.example.expensetracker.data.model.TransactionKind
import com.example.expensetracker.data.upi.ParsedUpiTransaction
import com.example.expensetracker.data.upi.ReceiptLine
import com.example.expensetracker.data.upi.ReceiptParseResult
import com.example.expensetracker.data.upi.UpiPaymentStatus
import com.example.expensetracker.data.upi.UpiShareAutoSaveGate
import com.example.expensetracker.data.upi.UpiShareOutcomeResolver
import com.example.expensetracker.data.upi.UpiShareQueueItem
import com.example.expensetracker.data.upi.UpiShareQueuePolicy
import com.example.expensetracker.data.upi.UpiShareQueueStatus
import com.example.expensetracker.data.upi.UpiShareImageHash
import com.example.expensetracker.data.upi.UpiSource
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class UpiShareQueuePolicyTest {
    @Test
    fun `sharing identical image twice leaves one pending queue item`() {
        val firstImage = Files.createTempFile("fake-upi-share-", ".img")
        val secondImage = Files.createTempFile("fake-upi-share-", ".img")
        try {
            val syntheticImageBytes = byteArrayOf(1, 2, 3, 4, 5)
            Files.write(firstImage, syntheticImageBytes)
            Files.write(secondImage, syntheticImageBytes)
            val imageHash = UpiShareImageHash.calculate(firstImage.toFile())
            assertEquals(imageHash, UpiShareImageHash.calculate(secondImage.toFile()))

            val existing = queueItem(
                id = "first-share",
                status = UpiShareQueueStatus.NEEDS_REVIEW,
                imagePath = firstImage.toString(),
                dedupKey = imageHash,
            )
            val incoming = queueItem(
                id = "second-share",
                status = UpiShareQueueStatus.QUEUED,
                imagePath = secondImage.toString(),
                dedupKey = imageHash,
            )

            val replaced = UpiShareQueuePolicy.replacePendingImage(listOf(existing), incoming)

            assertEquals(listOf("second-share"), replaced.map(UpiShareQueueItem::id))
        } finally {
            Files.deleteIfExists(firstImage)
            Files.deleteIfExists(secondImage)
        }
    }

    @Test
    fun `new image with an already saved reference resolves as duplicate`() {
        val savedReferenceId = 42L
        val duplicateId = UpiShareQueuePolicy.selectDuplicateTransactionId(
            referenceId = savedReferenceId,
            dedupKeyId = null,
        )

        assertEquals(savedReferenceId, duplicateId)
        assertEquals(UpiShareQueueStatus.DUPLICATE, UpiShareOutcomeResolver.duplicate())
    }

    @Test
    fun `saving a review reference removes it from Home review items`() {
        val reviewItem = queueItem(
            id = "review-share",
            status = UpiShareQueueStatus.NEEDS_REVIEW,
            reference = "120000000001",
        )
        assertTrue(UpiShareQueuePolicy.shouldDismissAfterManualSave(reviewItem))

        val visibleItems = UpiShareQueuePolicy.visibleItemsAfterSavingReference(
            items = listOf(reviewItem),
            savedReferences = setOf("120000000001"),
        )

        assertTrue(visibleItems.isEmpty())
    }

    @Test
    fun `dismissing queue item removes its row and screenshot`() = runTest {
        val screenshot = Files.createTempFile("fake-upi-review-", ".img")
        val item = queueItem(
            id = "dismiss-share",
            status = UpiShareQueueStatus.NEEDS_REVIEW,
            imagePath = screenshot.toString(),
        )
        val queueRows = mutableListOf(item)

        UpiShareQueuePolicy.dismiss(item) { id -> queueRows.removeAll { it.id == id } }

        assertTrue(queueRows.isEmpty())
        assertFalse(Files.exists(screenshot))
    }

    @Test
    fun `currency amount row with same amount on masked line never auto-saves`() {
        val receipt = ReceiptParseResult(
            app = "PhonePe",
            kind = "EXPENSE",
            direction = "debit",
            amount = 71.0,
            party = "Synthetic Merchant",
            bankingName = null,
            counterpartyBank = null,
            account = "XXXX1234",
            note = null,
            datetime = "synthetic timestamp",
            phonepeTxId = null,
            gpayTxId = null,
            utr = "120000000001",
            needsReview = false,
        )
        val parsed = ParsedUpiTransaction(
            source = UpiSource.PHONEPE,
            status = UpiPaymentStatus.SUCCESS,
            kind = TransactionKind.EXPENSE,
            amountPaise = 7_100L,
            payee = "Synthetic Merchant",
            note = null,
            timestampMillis = 1_700_000_000_000L,
            accountLastFourDigits = "1234",
            reference = "120000000001",
        )
        val lines = listOf(
            receiptLine("₹71"),
            receiptLine("Paid from XXXX 71"),
        )

        val decision = UpiShareAutoSaveGate.evaluate(
            receipt = receipt,
            lines = lines,
            parsed = parsed,
            referenceAlreadySaved = false,
        )

        assertFalse(decision.canAutoSave)
        assertTrue("amount_on_masked_line" in decision.reviewReasons)
        assertFalse("missing_amount_row" in decision.reviewReasons)
    }

    private fun queueItem(
        id: String,
        status: UpiShareQueueStatus,
        imagePath: String? = null,
        reference: String? = null,
        dedupKey: String? = null,
    ) = UpiShareQueueItem(
        id = id,
        status = status,
        source = UpiSource.PHONEPE,
        imagePath = imagePath,
        reference = reference,
        dedupKey = dedupKey,
    )

    private fun receiptLine(text: String) = ReceiptLine(
        text = text,
        conf = 0.99,
        x = 0.0,
        y = 0.0,
        h = 20.0,
        xNorm = 0.0,
        yNorm = 0.0,
        hNorm = 0.01,
    )
}
