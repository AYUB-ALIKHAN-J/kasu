package com.example.expensetracker

import com.example.expensetracker.data.model.TransactionKind
import com.example.expensetracker.data.upi.UpiPaymentStatus
import com.example.expensetracker.data.upi.UpiSource
import com.example.expensetracker.data.upi.UpiTextParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class UpiTextParserTest {

    @Test
    fun `Google Pay paid receipt extracts payment fields`() {
        val parsed = UpiTextParser.parse(
            """To Test Payee Alpha
                |+91 ••••• ·0000
                |₹134
                |Test basket
                |Pay again
                |Completed
                |11 Aug 2025, 6:45 pm
                |Example Bank 0000
                |UPI reference number
                |000000000000001
                |To: TEST PAYEE
                |••••test-payee@invalid on Google Pay
                |From: TEST SENDER (Example Bank)
                |••••-0000@invalid on Google Pay
                |Google transaction ID
                |TEST-TRANSACTION-ID
                |Google Pay
            """.trimMargin(),
        )

        assertEquals(UpiSource.GPAY, parsed.source)
        assertEquals(UpiPaymentStatus.SUCCESS, parsed.status)
        assertEquals(TransactionKind.EXPENSE, parsed.kind)
        assertEquals(13_400L, parsed.amountPaise)
        assertEquals("Test Payee Alpha", parsed.payee)
        assertEquals("Test basket", parsed.note)
        assertEquals("0000", parsed.accountLastFourDigits)
        assertEquals("000000000000001", parsed.reference)
        assertNotNull(parsed.timestampMillis)
    }

    @Test
    fun `Google Pay received receipt is income`() {
        val parsed = UpiTextParser.parse(
            """From Test Payee Beta
                |₹750
                |Completed
                |11 Jun 2025, 10:15 am
                |UPI reference number: 000000000098
                |Google Pay
            """.trimMargin(),
        )

        assertEquals(UpiSource.GPAY, parsed.source)
        assertEquals(UpiPaymentStatus.SUCCESS, parsed.status)
        assertEquals(TransactionKind.INCOME, parsed.kind)
        assertEquals(75_000L, parsed.amountPaise)
        assertEquals("Test Payee Beta", parsed.payee)
    }

    @Test
    fun `PhonePe paid receipt extracts UTR and debit account`() {
        val parsed = UpiTextParser.parse(
            """Transaction Successful
                |03:00 pm on 11 Aug 2025
                |Paid to
                |Test Merchant ₹20
                |fake.payee@invalid
                |Transfer Details
                |Message
                |Bike parking
                |PhonePe Transaction ID
                |TTEST000000000000
                |Debited from
                |XX0001
                |₹20
                |UTR: 000000000012
            """.trimMargin(),
        )

        assertEquals(UpiSource.PHONEPE, parsed.source)
        assertEquals(UpiPaymentStatus.SUCCESS, parsed.status)
        assertEquals(TransactionKind.EXPENSE, parsed.kind)
        assertEquals(2_000L, parsed.amountPaise)
        assertEquals("Test Merchant", parsed.payee)
        assertEquals("Bike parking", parsed.note)
        assertEquals("0001", parsed.accountLastFourDigits)
        assertEquals("000000000012", parsed.reference)
        assertNotNull(parsed.timestampMillis)
    }

    @Test
    fun `failed screen is never classified as successful`() {
        val parsed = UpiTextParser.parse("To Test Shop\n₹99\nPayment failed")

        assertEquals(UpiPaymentStatus.FAILED, parsed.status)
        assertEquals(9_900L, parsed.amountPaise)
    }

    @Test
    fun `successful screen with no amount leaves amount missing`() {
        val parsed = UpiTextParser.parse("To Test Shop\nCompleted\nUPI reference number: 000000000012")

        assertEquals(UpiPaymentStatus.SUCCESS, parsed.status)
        assertNull(parsed.amountPaise)
    }

    @Test
    fun `text share containing only Google Pay download link is not a payment`() {
        val parsed = UpiTextParser.parse("Get Google Pay: https://pay.google.com/about/")

        assertEquals(UpiPaymentStatus.UNKNOWN, parsed.status)
        assertNull(parsed.kind)
        assertNull(parsed.amountPaise)
        assertNull(parsed.payee)
        assertNull(parsed.reference)
    }

    @Test
    fun `PhonePe real layout fixture extracts successful payment fields`() {
        val parsed = UpiTextParser.parse(loadFixture("phonepe_real_layout_fake.txt"))

        assertEquals(UpiSource.PHONEPE, parsed.source)
        assertEquals(UpiPaymentStatus.SUCCESS, parsed.status)
        assertEquals(TransactionKind.EXPENSE, parsed.kind)
        assertEquals(13_400L, parsed.amountPaise)
        assertEquals("FAKE CINEMA PRIVATE LTD", parsed.payee)
        assertEquals("fake bike parking", parsed.note)
        assertEquals("6310", parsed.accountLastFourDigits)
        assertEquals("622063793411", parsed.reference)
        assertEquals("TFAKE2600010000000000001", parsed.transactionId)
        assertNotNull(parsed.timestampMillis)
    }

    @Test
    fun `Google Pay real layout fixture extracts successful payment fields`() {
        val parsed = UpiTextParser.parse(loadFixture("google_pay_real_layout_fake.txt"))

        assertEquals(UpiSource.GPAY, parsed.source)
        assertEquals(UpiPaymentStatus.SUCCESS, parsed.status)
        assertEquals(TransactionKind.EXPENSE, parsed.kind)
        assertEquals(13_400L, parsed.amountPaise)
        assertEquals("Sri Sai 30", parsed.payee)
        assertEquals("fake turf basketball", parsed.note)
        assertEquals("8107", parsed.accountLastFourDigits)
        assertEquals("274901286426", parsed.reference)
        assertNotNull(parsed.timestampMillis)
    }

    @Test
    fun `Google Pay From direction extracts income`() {
        val parsed = UpiTextParser.parse(
            """274901286427
                |From Fake Payer
                |+91 * 0432
                |750
                |fake received note
                |S
                |Pay again
                |Completed
                |27 Dec 2026, 6:45 pm
                |Bank of Baroda 8108
                |UPI reference number
                |To: FAKE RECIPIENT
                |fake-recipient@okicici on Google Pay
                |From: FAKE PAYER (Bank of Baroda)
                |fake-payer@okaxis on Google Pay
                |Google Pay
            """.trimMargin(),
        )

        assertEquals(UpiSource.GPAY, parsed.source)
        assertEquals(UpiPaymentStatus.SUCCESS, parsed.status)
        assertEquals(TransactionKind.INCOME, parsed.kind)
        assertEquals(75_000L, parsed.amountPaise)
    }

    private fun loadFixture(name: String): String =
        javaClass.classLoader!!.getResource("fixtures/$name")!!.readText()
}