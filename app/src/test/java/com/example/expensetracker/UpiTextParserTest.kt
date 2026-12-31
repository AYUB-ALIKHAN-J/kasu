package com.example.expensetracker

import com.example.expensetracker.data.model.TransactionKind
import com.example.expensetracker.data.upi.UpiPaymentStatus
import com.example.expensetracker.data.upi.UpiSource
import com.example.expensetracker.data.upi.UpiTextParser
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class UpiTextParserTest {

    @Test
    fun `Google Pay paid receipt extracts payment fields`() {
        val parsed = UpiTextParser.parse(loadFixture("google_pay_sent_with_note_ocr_fake.txt"))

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
        val parsed = UpiTextParser.parse(loadFixture("phonepe_sent_inline_note_fake.txt"))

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
        val parsed = UpiTextParser.parse(loadFixture("google_pay_received_with_note_ocr_fake.txt"))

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

    @Test
    fun `PhonePe direction is found even when all other fields are missing`() {
        val paid = UpiTextParser.parse("PhonePe\nPaid to\nMessage\nPayment Details")
        val received = UpiTextParser.parse("PhonePe\nFrom")

        assertEquals(TransactionKind.EXPENSE, paid.kind)
        assertNull(paid.amountPaise)
        assertNull(paid.payee)
        assertNull(paid.note)
        assertNull(paid.timestampMillis)
        assertNull(paid.reference)
        assertEquals(TransactionKind.INCOME, received.kind)
        assertNull(received.payee)
    }

    @Test
    fun `all known OCR fixtures preserve every extracted and missing field`() {
        val expectations = listOf(
            FixtureExpectation(
                "phonepe_petrol_fake.txt", UpiSource.PHONEPE, UpiPaymentStatus.SUCCESS,
                TransactionKind.EXPENSE, 10_823L, "FAKE RANGANATHAR FUELS", "Petrol",
                "26/12/2026 11:15", "4321", "111111111111", "TFAKE2600010000000000001",
            ),
            FixtureExpectation(
                "phonepe_real_layout_fake.txt", UpiSource.PHONEPE, UpiPaymentStatus.SUCCESS,
                TransactionKind.EXPENSE, 13_400L, "FAKE CINEMA PRIVATE LTD", "fake bike parking",
                "26/12/2026 15:00", "4321", "444444444444", "TFAKE2600010000000000001",
            ),
            FixtureExpectation(
                "phonepe_header_datetime_fake.txt", UpiSource.PHONEPE, UpiPaymentStatus.SUCCESS,
                TransactionKind.EXPENSE, 4_250L, "FAKE CORNER STORE", "fake purchase",
                "30/12/2026 21:38", "4321", "444444444444", "TFAKE000000000000000001",
            ),
            FixtureExpectation(
                "phonepe_received_fake.txt", UpiSource.PHONEPE, UpiPaymentStatus.SUCCESS,
                TransactionKind.INCOME, 50_000L, "FAKE PAYER J R", null,
                null, "6543", "555555555555", null,
            ),
            FixtureExpectation(
                "phonepe_received_with_note_ocr_fake.txt", UpiSource.PHONEPE, UpiPaymentStatus.SUCCESS,
                TransactionKind.INCOME, 100L, "FAKE PERSON", "testing",
                "31/12/2026 18:43", "0007", "111111111111", "TFAKE0000000000000001",
            ),
            FixtureExpectation(
                "phonepe_received_without_note_ocr_fake.txt", UpiSource.PHONEPE, UpiPaymentStatus.SUCCESS,
                TransactionKind.INCOME, 100L, "FAKE PERSON", null,
                "31/12/2026 18:39", "0007", "222222222222", "TFAKE0000000000000002",
            ),
            FixtureExpectation(
                "phonepe_sent_with_note_ocr_fake.txt", UpiSource.PHONEPE, UpiPaymentStatus.SUCCESS,
                TransactionKind.EXPENSE, 100L, "FAKE PERSON", "testing",
                "31/12/2026 18:41", "0007", "333333333333", "TFAKE0000000000000003",
            ),
            FixtureExpectation(
                "phonepe_sent_without_note_ocr_fake.txt", UpiSource.PHONEPE, UpiPaymentStatus.SUCCESS,
                TransactionKind.EXPENSE, 100L, "FAKE PERSON", null,
                "31/12/2026 18:36", "0007", "444444444444", "TFAKE0000000000000004",
            ),
            FixtureExpectation(
                "phonepe_sent_inline_note_fake.txt", UpiSource.PHONEPE, UpiPaymentStatus.SUCCESS,
                TransactionKind.EXPENSE, 2_000L, "Test Merchant", "Bike parking",
                "11/08/2025 15:00", "0001", "000000000012", "TFAKE0000000000000001",
            ),
            FixtureExpectation(
                "phonepe_team_lunch_fake.txt", UpiSource.PHONEPE, UpiPaymentStatus.SUCCESS,
                TransactionKind.EXPENSE, 282_500L, "BAMBOO CAFE AND RESTAURANT", "Team lunch intern",
                "11/12/2026 14:19", "6543", "222222222222", "TFAKE1112000000000000002",
            ),
            FixtureExpectation(
                "phonepe_team_lunch_reordered_fake.txt", UpiSource.PHONEPE, UpiPaymentStatus.SUCCESS,
                TransactionKind.EXPENSE, 282_500L, "BAMBOO CAFE AND RESTAURANT", "Team lunch intern",
                "11/12/2026 14:19", "8107", "787878787878", "TFAKE1112000000000000004",
            ),
            FixtureExpectation(
                "phonepe_janani_message_before_payee_fake.txt", UpiSource.PHONEPE, UpiPaymentStatus.SUCCESS,
                TransactionKind.EXPENSE, 12_000L, "JANANI MESS", "Parotaa",
                "30/12/2026 21:38", "6310", "780009957556", "TFAKE2612302138053572859781",
            ),
            FixtureExpectation(
                "phonepe_leading_digit_amount_fake.txt", UpiSource.PHONEPE, UpiPaymentStatus.SUCCESS,
                TransactionKind.EXPENSE, 12_000L, "FAKE CORNER STORE", null,
                "30/12/2026 21:38", "0008", "121212121212", null,
            ),
            FixtureExpectation(
                "phonepe_grouped_leading_digit_amount_fake.txt", UpiSource.PHONEPE, UpiPaymentStatus.SUCCESS,
                TransactionKind.EXPENSE, 282_500L, "FAKE LUNCH CAFE", "Team lunch",
                "11/12/2026 14:19", "4567", "232323232323", "TFAKE1112000000000000003",
            ),
            FixtureExpectation(
                "google_pay_real_layout_fake.txt", UpiSource.GPAY, UpiPaymentStatus.SUCCESS,
                TransactionKind.EXPENSE, 13_400L, "Fake Store 30", "fake turf basketball",
                "27/12/2026 18:45", "6543", "555555555555", null,
            ),
            FixtureExpectation(
                "google_pay_sent_with_note_ocr_fake.txt", UpiSource.GPAY, UpiPaymentStatus.SUCCESS,
                TransactionKind.EXPENSE, 13_400L, "Test Payee Alpha", "Test basket",
                "11/08/2025 18:45", "0000", "000000000000001", null,
            ),
            FixtureExpectation(
                "google_pay_received_with_note_ocr_fake.txt", UpiSource.GPAY, UpiPaymentStatus.SUCCESS,
                TransactionKind.INCOME, 75_000L, "Fake Payer", "fake received note",
                "27/12/2026 18:45", "8108", "747474747474", null,
            ),
            FixtureExpectation(
                "google_pay_received_fake.txt", UpiSource.GPAY, UpiPaymentStatus.SUCCESS,
                TransactionKind.INCOME, 28_250L, "Fake Received Payer", null,
                "16/12/2026 09:37", "6543", "333333333333", null,
            ),
            FixtureExpectation(
                "google_pay_income_reference_next_line_fake.txt", UpiSource.GPAY, UpiPaymentStatus.SUCCESS,
                TransactionKind.INCOME, 75_000L, "FAKE INCOMING PAYER", null,
                "30/12/2026 21:38", "6543", "636363636363", null,
            ),
            FixtureExpectation(
                "google_pay_reward_fake.txt", UpiSource.GPAY, UpiPaymentStatus.UNKNOWN,
                TransactionKind.INCOME, 200L, "Google Pay rewards", null,
                null, null, null, null,
            ),
        )

        val outputDateTime = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.ENGLISH)
        expectations.forEach { expected ->
            val parsed = UpiTextParser.parse(loadFixture(expected.name))
            val actualDateTime = parsed.timestampMillis?.let { outputDateTime.format(Date(it)) }

            assertEquals(expected.source, parsed.source, expected.name)
            assertEquals(expected.status, parsed.status, expected.name)
            assertEquals(expected.kind, parsed.kind, expected.name)
            assertEquals(expected.amountPaise, parsed.amountPaise, expected.name)
            assertEquals(expected.payee, parsed.payee, expected.name)
            assertEquals(expected.note, parsed.note, expected.name)
            assertEquals(expected.dateTime, actualDateTime, expected.name)
            assertEquals(expected.accountLastFourDigits, parsed.accountLastFourDigits, expected.name)
            assertEquals(expected.reference, parsed.reference, expected.name)
            assertEquals(expected.transactionId, parsed.transactionId, expected.name)
        }
    }

    private data class FixtureExpectation(
        val name: String,
        val source: UpiSource,
        val status: UpiPaymentStatus,
        val kind: TransactionKind?,
        val amountPaise: Long?,
        val payee: String?,
        val note: String?,
        val dateTime: String?,
        val accountLastFourDigits: String?,
        val reference: String?,
        val transactionId: String?,
    )

    private fun loadFixture(name: String): String =
        javaClass.classLoader!!.getResource("fixtures/$name")!!.readText()
}