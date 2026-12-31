package com.example.expensetracker

import com.example.expensetracker.data.model.TransactionKind
import com.example.expensetracker.data.upi.UpiPaymentStatus
import com.example.expensetracker.data.upi.UpiSource
import com.example.expensetracker.data.upi.UpiTextParser
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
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
        assertEquals("4321", parsed.accountLastFourDigits)
        assertEquals("444444444444", parsed.reference)
        assertEquals("TFAKE2600010000000000001", parsed.transactionId)
        assertNotNull(parsed.timestampMillis)
    }

    @Test
    fun `PhonePe header timestamp fixture parses time before date`() {
        val parsed = UpiTextParser.parse(loadFixture("phonepe_header_datetime_fake.txt"))
        val expectedTimestamp = SimpleDateFormat("d MMM yyyy h:mm a", Locale.ENGLISH)
            .parse("30 Dec 2026 9:38 PM")!!.time

        assertEquals(TransactionKind.EXPENSE, parsed.kind)
        assertEquals("FAKE CORNER STORE", parsed.payee)
        assertEquals(expectedTimestamp, parsed.timestampMillis)
    }

    @Test
    fun `PhonePe Received from fixture extracts income payee after avatar`() {
        val parsed = UpiTextParser.parse(loadFixture("phonepe_received_fake.txt"))

        assertEquals(UpiSource.PHONEPE, parsed.source)
        assertEquals(TransactionKind.INCOME, parsed.kind)
        assertEquals("FAKE PAYER J R", parsed.payee)
    }

    @Test
    fun `PhonePe received with note OCR fixture extracts header amount payee and reordered note`() {
        val parsed = UpiTextParser.parse(loadFixture("phonepe_received_with_note_ocr_fake.txt"))

        assertEquals(UpiSource.PHONEPE, parsed.source)
        assertEquals(TransactionKind.INCOME, parsed.kind)
        assertEquals(100L, parsed.amountPaise)
        assertEquals("FAKE PERSON", parsed.payee)
        assertEquals("testing", parsed.note)
        assertEquals("111111111111", parsed.reference)
        assertEquals("TFAKE0000000000000001", parsed.transactionId)
        assertNotNull(parsed.timestampMillis)
    }

    @Test
    fun `PhonePe received without note OCR fixture uses credited amount and leaves note empty`() {
        val parsed = UpiTextParser.parse(loadFixture("phonepe_received_without_note_ocr_fake.txt"))

        assertEquals(TransactionKind.INCOME, parsed.kind)
        assertEquals(100L, parsed.amountPaise)
        assertEquals("FAKE PERSON", parsed.payee)
        assertNull(parsed.note)
        assertEquals("222222222222", parsed.reference)
        assertEquals("TFAKE0000000000000002", parsed.transactionId)
        assertNotNull(parsed.timestampMillis)
    }

    @Test
    fun `PhonePe sent with note OCR fixture reads bare account amount and reordered note`() {
        val parsed = UpiTextParser.parse(loadFixture("phonepe_sent_with_note_ocr_fake.txt"))

        assertEquals(TransactionKind.EXPENSE, parsed.kind)
        assertEquals(100L, parsed.amountPaise)
        assertEquals("FAKE PERSON", parsed.payee)
        assertEquals("testing", parsed.note)
        assertEquals("333333333333", parsed.reference)
        assertEquals("TFAKE0000000000000003", parsed.transactionId)
        assertNotNull(parsed.timestampMillis)
    }

    @Test
    fun `PhonePe sent without note OCR fixture uses footer amount and leaves note empty`() {
        val parsed = UpiTextParser.parse(loadFixture("phonepe_sent_without_note_ocr_fake.txt"))

        assertEquals(TransactionKind.EXPENSE, parsed.kind)
        assertEquals(100L, parsed.amountPaise)
        assertEquals("FAKE PERSON", parsed.payee)
        assertNull(parsed.note)
        assertEquals("444444444444", parsed.reference)
        assertEquals("TFAKE0000000000000004", parsed.transactionId)
        assertNotNull(parsed.timestampMillis)
    }

    @Test
    fun `Google Pay real layout fixture extracts successful payment fields`() {
        val parsed = UpiTextParser.parse(loadFixture("google_pay_real_layout_fake.txt"))

        assertEquals(UpiSource.GPAY, parsed.source)
        assertEquals(UpiPaymentStatus.SUCCESS, parsed.status)
        assertEquals(TransactionKind.EXPENSE, parsed.kind)
        assertEquals(13_400L, parsed.amountPaise)
        assertEquals("Fake Store 30", parsed.payee)
        assertEquals("fake turf basketball", parsed.note)
        assertEquals("6543", parsed.accountLastFourDigits)
        assertEquals("555555555555", parsed.reference)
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

    @Test
    fun `PhonePe petrol fixture chooses shorter duplicate amount and reads fields`() {
        val parsed = UpiTextParser.parse(loadFixture("phonepe_petrol_fake.txt"))

        assertEquals(UpiSource.PHONEPE, parsed.source)
        assertEquals(UpiPaymentStatus.SUCCESS, parsed.status)
        assertEquals(TransactionKind.EXPENSE, parsed.kind)
        assertEquals(10_823L, parsed.amountPaise)
        assertEquals("FAKE RANGANATHAR FUELS", parsed.payee)
        assertEquals("Petrol", parsed.note)
        assertEquals("4321", parsed.accountLastFourDigits)
        assertEquals("111111111111", parsed.reference)
        assertEquals("TFAKE2600010000000000001", parsed.transactionId)
        assertNotNull(parsed.timestampMillis)
    }

    @Test
    fun `PhonePe team lunch fixture joins payee and chooses shorter duplicate amount`() {
        val parsed = UpiTextParser.parse(loadFixture("phonepe_team_lunch_fake.txt"))

        assertEquals(UpiSource.PHONEPE, parsed.source)
        assertEquals(UpiPaymentStatus.SUCCESS, parsed.status)
        assertEquals(TransactionKind.EXPENSE, parsed.kind)
        assertEquals(282_500L, parsed.amountPaise)
        assertEquals("BAMBOO CAFE AND RESTAURANT", parsed.payee)
        assertEquals("Team lunch intern", parsed.note)
        assertEquals("6543", parsed.accountLastFourDigits)
        assertEquals("222222222222", parsed.reference)
        assertEquals("TFAKE1112000000000000002", parsed.transactionId)
        assertNotNull(parsed.timestampMillis)
    }

    @Test
    fun `Google Pay received fixture is income and has no Pay again note`() {
        val parsed = UpiTextParser.parse(loadFixture("google_pay_received_fake.txt"))

        assertEquals(UpiSource.GPAY, parsed.source)
        assertEquals(UpiPaymentStatus.SUCCESS, parsed.status)
        assertEquals(TransactionKind.INCOME, parsed.kind)
        assertEquals(28_250L, parsed.amountPaise)
        assertEquals("Fake Received Payer", parsed.payee)
        assertNull(parsed.note)
        assertEquals("6543", parsed.accountLastFourDigits)
        assertEquals("333333333333", parsed.reference)
        assertNotEquals("0999", parsed.reference)
        assertNotEquals(parsed.accountLastFourDigits, parsed.reference)
        assertNotEquals("282.50", parsed.reference)
        assertNotNull(parsed.timestampMillis)
    }

    @Test
    fun `Google Pay income fixture reads reference below its label`() {
        val parsed = UpiTextParser.parse(loadFixture("google_pay_income_reference_next_line_fake.txt"))

        assertEquals(UpiSource.GPAY, parsed.source)
        assertEquals(TransactionKind.INCOME, parsed.kind)
        assertEquals("FAKE INCOMING PAYER", parsed.payee)
        assertEquals("636363636363", parsed.reference)
    }

    @Test
    fun `Google Pay reward fixture reads amount and income payee without reference`() {
        val parsed = UpiTextParser.parse(loadFixture("google_pay_reward_fake.txt"))

        assertEquals(UpiSource.GPAY, parsed.source)
        assertEquals(TransactionKind.INCOME, parsed.kind)
        assertEquals(200L, parsed.amountPaise)
        assertEquals("Google Pay rewards", parsed.payee)
        assertNull(parsed.reference)
        assertNull(parsed.note)
    }

    @Test
    fun `PhonePe reference label on its own line reads the next value line`() {
        val parsed = UpiTextParser.parse(
            """Transaction Successful
                |Paid to
                |SF
                |FAKE FUEL STOP
                |Message
                |Fuel
                |Debited from
                |XXXXXX8107
                |UPI Ref No:
                |FAKEREF123
                |Powered by
                |FAKE BANK
                |108.23
            """.trimMargin(),
        )

        assertEquals("FAKEREF123", parsed.reference)
        assertNotEquals("8107", parsed.reference)
    }

    private fun loadFixture(name: String): String =
        javaClass.classLoader!!.getResource("fixtures/$name")!!.readText()
}