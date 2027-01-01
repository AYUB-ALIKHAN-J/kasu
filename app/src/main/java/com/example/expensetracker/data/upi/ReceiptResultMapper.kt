package com.example.expensetracker.data.upi

import com.example.expensetracker.data.model.TransactionKind
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Converts the desktop-compatible image parse result to the existing review/save model. */
internal object ReceiptResultMapper {
    private val failedStatus = Regex("\\b(failed|failure|declined|cancelled)\\b", RegexOption.IGNORE_CASE)
    private val pendingStatus = Regex("\\b(pending|processing|in progress)\\b", RegexOption.IGNORE_CASE)
    private val successStatus = Regex(
        "\\b(completed|successful|success|transaction successful|payment successful)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val accountSuffix = Regex("(\\d{4})\\s*$")
    private val dateTimeFormats = listOf(
        "h:mm a 'on' d MMM yyyy",
        "d MMM yyyy, h:mm a",
    )

    fun toParsedTransaction(result: ReceiptParseResult, lines: List<ReceiptLine>): ParsedUpiTransaction {
        val receiptText = lines.joinToString("\n") { it.text }
        val status = when {
            failedStatus.containsMatchIn(receiptText) -> UpiPaymentStatus.FAILED
            pendingStatus.containsMatchIn(receiptText) -> UpiPaymentStatus.PENDING
            successStatus.containsMatchIn(receiptText) -> UpiPaymentStatus.SUCCESS
            else -> UpiPaymentStatus.UNKNOWN
        }
        val kind = when (result.direction) {
            "debit" -> TransactionKind.EXPENSE
            "credit" -> TransactionKind.INCOME
            else -> null
        }
        val source = when (result.app) {
            "phonepe" -> UpiSource.PHONEPE
            "gpay" -> UpiSource.GPAY
            else -> UpiSource.OTHER_UPI
        }

        return ParsedUpiTransaction(
            source = source,
            status = status,
            kind = kind,
            amountPaise = result.amount?.let(::toPaise),
            payee = result.party,
            note = result.note,
            timestampMillis = result.datetime?.let(::parseDateTime),
            accountLastFourDigits = result.account?.let(accountSuffix::find)?.groupValues?.get(1),
            reference = result.utr,
            transactionId = result.phonepeTxId ?: result.gpayTxId,
            dedupKey = result.dedupKey,
            reviewReasons = result.reviewReasons,
        )
    }

    private fun toPaise(amount: Double): Long? = try {
        BigDecimal.valueOf(amount)
            .movePointRight(2)
            .setScale(0, RoundingMode.UNNECESSARY)
            .longValueExact()
            .takeIf { it > 0L }
    } catch (_: ArithmeticException) {
        null
    }

    private fun parseDateTime(value: String): Long? {
        for (pattern in dateTimeFormats) {
            val parser = SimpleDateFormat(pattern, Locale.ENGLISH).apply { isLenient = false }
            val position = ParsePosition(0)
            val parsed: Date = parser.parse(value, position) ?: continue
            if (position.index == value.length) return parsed.time
        }
        return null
    }
}