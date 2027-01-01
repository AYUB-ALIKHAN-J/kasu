package com.example.expensetracker

import com.example.expensetracker.data.upi.ReceiptLine
import com.example.expensetracker.data.upi.ReceiptParseResult
import com.example.expensetracker.data.upi.ReceiptParser
import com.example.expensetracker.data.upi.ReceiptPoint
import com.example.expensetracker.data.upi.DetectedReceiptText
import kotlin.test.Test
import kotlin.test.assertEquals

/** Outputs below were captured from parser/parse_receipt.py using fake geometry/text inputs. */
class ReceiptParserTest {
    @Test
    fun `phonepe debit fake fixture matches every Python output field`() {
        val actual = ReceiptParser.parse(
            listOf(
                line("8:30 pm on 11 Aug 2025", 40, 710),
                line("T123456789012345", 40, 680),
                line("UPI Ref No: 123456789012", 40, 650),
                line("XXXX1234", 40, 530),
                line("Debited from", 40, 500),
                line("Account Name: Fake Bank", 40, 430),
                line("Banking Name", 40, 400),
                line("Fake ride", 40, 330),
                line("Message", 40, 300),
                line("₹125.50", 850, 158, height = 40.0),
                line("Fake Merchant", 40, 150),
                line("Paid to", 40, 100),
            ),
        )

        assertEquals(
            ReceiptParseResult(
                app = "phonepe",
                kind = "transfer",
                direction = "debit",
                amount = 125.5,
                party = "Fake Merchant",
                bankingName = "Fake Bank",
                counterpartyBank = null,
                account = "XXXX1234",
                note = "Fake ride",
                datetime = "8:30 pm on 11 Aug 2025",
                phonepeTxId = "T123456789012345",
                gpayTxId = null,
                utr = "123456789012",
                needsReview = false,
                dedupKey = "phonepe:utr:123456789012",
            ),
            actual,
        )
    }

    @Test
    fun `phonepe credit fake fixture matches every Python output field`() {
        val actual = ReceiptParser.parse(
            listOf(
                line("6:15 pm on 10 Jul 2025", 40, 450),
                line("UPI Ref No: 987654321098", 40, 400),
                line("₹75.00", 850, 160, height = 40.0),
                line("Fake Payer", 40, 150),
                line("Received from", 40, 100),
            ),
        )

        assertEquals(
            ReceiptParseResult(
                app = "phonepe",
                kind = "transfer",
                direction = "credit",
                amount = 75.0,
                party = "Fake Payer",
                bankingName = null,
                counterpartyBank = null,
                account = null,
                note = null,
                datetime = "6:15 pm on 10 Jul 2025",
                phonepeTxId = null,
                gpayTxId = null,
                utr = "987654321098",
                needsReview = false,
                dedupKey = "phonepe:utr:987654321098",
            ),
            actual,
        )
    }

    @Test
    fun `phonepe amount selection preserves confidence tie break`() {
        val actual = ReceiptParser.parse(
            listOf(
                line("Paid to", 40, 100),
                line("Fake Shop", 40, 150),
                line("₹15.00", 850, 160, height = 30.0, confidence = 0.7),
                line("₹12.00", 850, 160, height = 30.0, confidence = 0.9),
                line("Debited from", 40, 300),
                line("XXXX0001", 40, 330),
                line("UPI Ref No: 111111111111", 40, 400),
            ),
        )

        assertEquals(12.0, actual.amount)
        assertEquals(true, actual.needsReview)
        assertEquals(listOf("missing_datetime"), actual.reviewReasons)
    }

    @Test
    fun `gpay debit fake fixture matches every Python output field`() {
        val actual = ReceiptParser.parse(
            listOf(
                line("Google transaction ID", 40, 1800),
                line("FAKEGPay-12345678", 40, 1830),
                line("UPI reference number", 40, 1700),
                line("123456789012", 40, 1730),
                line("Fake debit account", 40, 1540),
                line("To:", 40, 1500),
                line("Example Bank 1234", 40, 1300),
                line("11 Aug 2025, 8:45 pm", 40, 950),
                line("Completed", 40, 900),
                line("Fake groceries", 40, 590),
                line("₹425.50", 400, 500, height = 80.0),
                line("To Fake Store", 40, 200),
            ),
        )

        assertEquals(
            ReceiptParseResult(
                app = "gpay",
                kind = "transfer",
                direction = "debit",
                amount = 425.5,
                party = "Fake Store",
                bankingName = "Fake debit account",
                counterpartyBank = null,
                account = "Example Bank 1234",
                note = "Fake groceries",
                datetime = "11 Aug 2025, 8:45 pm",
                phonepeTxId = null,
                gpayTxId = "FAKEGPay-12345678",
                utr = "123456789012",
                needsReview = false,
                rawGpayTxId = "FAKEGPay-12345678",
                dedupKey = "gpay:utr:123456789012",
            ),
            actual,
        )
    }

    @Test
    fun `gpay reward fake fixture matches every Python output field`() {
        val actual = ReceiptParser.parse(
            listOf(
                line("From Fake Rewards", 40, 100),
                line("Google Pay", 40, 140),
                line("₹2.00", 400, 500, height = 80.0),
                line("Rewarded for testing", 40, 600),
                line("Completed", 40, 900),
                line("Example Bank 4321", 40, 1300),
            ),
        )

        assertEquals(
            ReceiptParseResult(
                app = "gpay",
                kind = "reward",
                direction = "credit",
                amount = 2.0,
                party = "Fake Rewards",
                bankingName = null,
                counterpartyBank = null,
                account = "Example Bank 4321",
                note = null,
                datetime = null,
                phonepeTxId = null,
                gpayTxId = null,
                utr = null,
                needsReview = true,
                dedupKey = null,
                reviewReasons = listOf("missing_datetime"),
            ),
            actual,
        )
    }

    @Test
    fun `GPay identifiers containing zero and lowercase l are not ambiguous`() {
        val transactionId = "C0CAglCA12345678"
        val actual = ReceiptParser.parse(
            listOf(
                line("Google Pay", 40, 100),
                line("To Fake Shop", 40, 200),
                line("₹12.00", 400, 500, height = 80.0),
                line("Completed", 40, 900),
                line("11 Aug 2025, 8:45 pm", 40, 950),
                line("Fake Bank 0001", 40, 1300),
                line("UPI reference number", 40, 1700),
                line("123456789012", 40, 1730),
                line("Google transaction ID", 40, 1800),
                line(transactionId, 40, 1830),
            ),
        )

        assertEquals(transactionId, actual.rawGpayTxId)
        assertEquals(transactionId, actual.gpayTxId)
        assertEquals(emptyList(), actual.reviewReasons)
        assertEquals(false, actual.needsReview)
    }

    @Test
    fun `GPay action labels are not parsed as notes`() {
        val actual = ReceiptParser.parse(
            listOf(
                line("Google Pay", 40, 100),
                line("To Fake Shop", 40, 200),
                line("₹12.00", 400, 500, height = 80.0),
                line("View split request", 40, 600),
                line("Pay again", 40, 700),
                line("Completed", 40, 900),
                line("11 Aug 2025, 8:45 pm", 40, 950),
                line("Fake Bank 0001", 40, 1300),
                line("UPI reference number", 40, 1700),
                line("123456789012", 40, 1730),
            ),
        )

        assertEquals(null, actual.note)
    }

    @Test
    fun `dedup key falls back to app transaction id when UTR is missing`() {
        val phonePe = ReceiptParser.parse(
            listOf(
                line("PhonePe Transaction ID", 40, 700),
                line("T000000000000001", 40, 730),
                line("Paid to", 40, 100),
                line("Fake Shop", 40, 150),
                line("₹12.00", 850, 160, height = 40.0),
                line("Debited from", 40, 300),
                line("XXXX0001", 40, 330),
                line("11:00 am on 11 Aug 2025", 40, 400),
            ),
        )
        val gpay = ReceiptParser.parse(
            listOf(
                line("Google Pay", 40, 100),
                line("To Fake Shop", 40, 200),
                line("₹12.00", 400, 500, height = 80.0),
                line("Completed", 40, 900),
                line("11 Aug 2025, 8:45 pm", 40, 950),
                line("Fake Bank 0001", 40, 1300),
                line("Google transaction ID", 40, 1800),
                line("C0CAglCA12345678", 40, 1830),
            ),
        )

        assertEquals("phonepe:tx:T000000000000001", phonePe.dedupKey)
        assertEquals("gpay:gpay:C0CAglCA12345678", gpay.dedupKey)
    }

    @Test
    fun `parser exposes exactly the required output field names`() {
        val actual = ReceiptParser.parse(listOf(line("unrecognized placeholder", 10, 10)))

        assertEquals(
            setOf(
                "app", "kind", "direction", "amount", "party", "banking_name", "counterparty_bank",
                "account", "note", "datetime", "phonepe_tx_id", "gpay_tx_id", "raw_gpay_tx_id",
                "utr", "dedup_key", "needs_review", "review_reasons",
            ),
            actual.toContractFields().keys,
        )
    }

    @Test
    fun `extract lines computes Python geometry and sorts by y then x`() {
        val actual = ReceiptParser.extractLines(
            listOf(
                DetectedReceiptText(
                    text = "later-left",
                    confidence = 0.8,
                    polygon = listOf(ReceiptPoint(15.0, 80.0), ReceiptPoint(30.0, 80.0),
                        ReceiptPoint(30.0, 100.0), ReceiptPoint(15.0, 100.0)),
                ),
                DetectedReceiptText(
                    text = "same-row-right",
                    confidence = 0.9,
                    polygon = listOf(ReceiptPoint(60.0, 10.0), ReceiptPoint(80.0, 10.0),
                        ReceiptPoint(80.0, 30.0), ReceiptPoint(60.0, 30.0)),
                ),
                DetectedReceiptText(
                    text = "same-row-left",
                    confidence = 0.7,
                    polygon = listOf(ReceiptPoint(5.0, 10.0), ReceiptPoint(25.0, 10.0),
                        ReceiptPoint(25.0, 30.0), ReceiptPoint(5.0, 30.0)),
                ),
            ),
            imageWidth = 100,
            imageHeight = 200,
        )

        assertEquals(listOf("same-row-left", "same-row-right", "later-left"), actual.map { it.text })
        assertEquals(0.05, actual.first().xNorm)
        assertEquals(0.05, actual.first().yNorm)
        assertEquals(20.0, actual.first().h)
        assertEquals(0.1, actual.first().hNorm)
        assertEquals(0.7, actual.first().conf)
    }

    private fun line(
        text: String,
        x: Int,
        y: Int,
        height: Double = 30.0,
        confidence: Double = 0.9,
    ) = ReceiptLine(
        text = text,
        conf = confidence,
        x = x.toDouble(),
        y = y.toDouble(),
        h = height,
        xNorm = x / IMAGE_WIDTH,
        yNorm = y / IMAGE_HEIGHT,
        hNorm = height / IMAGE_HEIGHT,
    )

    private companion object {
        const val IMAGE_WIDTH = 1080.0
        const val IMAGE_HEIGHT = 2400.0
    }
}