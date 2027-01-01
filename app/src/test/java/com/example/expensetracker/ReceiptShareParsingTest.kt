package com.example.expensetracker

import com.example.expensetracker.data.model.TransactionKind
import com.example.expensetracker.data.upi.DetectedReceiptText
import com.example.expensetracker.data.upi.ReceiptOcrOutput
import com.example.expensetracker.data.upi.ReceiptParser
import com.example.expensetracker.data.upi.ReceiptPoint
import com.example.expensetracker.data.upi.ReceiptResultMapper
import com.example.expensetracker.data.upi.UpiPaymentStatus
import com.example.expensetracker.data.upi.UpiSource
import kotlin.test.Test
import kotlin.test.assertEquals

class ReceiptShareParsingTest {
    @Test
    fun `fake Paddle lines pass through the share parser and mapper`() {
        val recognition = ReceiptOcrOutput(
            engine = "Paddle Lite / PP-OCRv3 slim",
            lines = ReceiptParser.extractLines(
                listOf(
                    detected("Paid to", 40, 100),
                    detected("Fake Merchant", 40, 150),
                    detected("₹125.50", 850, 160),
                    detected("Debited from", 40, 300),
                    detected("XXXX1234", 40, 330),
                    detected("UPI Ref No: 123456789012", 40, 400),
                    detected("11:00 am on 11 Aug 2025", 40, 450),
                    detected("Transaction Successful", 40, 500),
                ),
                imageWidth = 1080,
                imageHeight = 2400,
            ),
        )

        val receipt = ReceiptParser.parse(recognition.lines, 1080.0, 2400.0)
        val parsed = ReceiptResultMapper.toParsedTransaction(receipt, recognition.lines)

        assertEquals("Paddle Lite / PP-OCRv3 slim", recognition.engine)
        assertEquals(UpiSource.PHONEPE, parsed.source)
        assertEquals(UpiPaymentStatus.SUCCESS, parsed.status)
        assertEquals(TransactionKind.EXPENSE, parsed.kind)
        assertEquals(12_550L, parsed.amountPaise)
        assertEquals("Fake Merchant", parsed.payee)
        assertEquals("123456789012", parsed.reference)
        assertEquals(false, receipt.needsReview)
    }

    private fun detected(text: String, left: Int, top: Int) = DetectedReceiptText(
        text = text,
        confidence = 0.99,
        polygon = listOf(
            ReceiptPoint(left.toDouble(), top.toDouble()),
            ReceiptPoint((left + 140).toDouble(), top.toDouble()),
            ReceiptPoint((left + 140).toDouble(), (top + 24).toDouble()),
            ReceiptPoint(left.toDouble(), (top + 24).toDouble()),
        ),
    )
}
