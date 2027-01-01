package com.example.expensetracker.data.upi

import com.example.expensetracker.data.model.TransactionKind
import java.math.BigDecimal
import java.math.RoundingMode

internal data class UpiAutoSaveDecision(
    val canAutoSave: Boolean,
    val reviewReasons: List<String>,
)

/** Conservative gate over parser output; receipt parsing rules remain unchanged. */
internal object UpiShareAutoSaveGate {
    private val amountRowPattern = Regex("""^[₹$€£]?\s*(\d+(?:,\d{3})*(?:\.\d{1,2})?)\s*$""")
    private val amountTokenPattern = Regex("""[₹$€£]?\s*(\d+(?:,\d{3})*(?:\.\d{1,2})?)""")
    private val maskedMarkerPattern = Regex("""(?i)(?:x{2,}|[•●*]{2,})""")
    private val strictReferencePattern = Regex("^\\d{12}$")

    fun evaluate(
        receipt: ReceiptParseResult,
        lines: List<ReceiptLine>,
        parsed: ParsedUpiTransaction,
        referenceAlreadySaved: Boolean,
    ): UpiAutoSaveDecision {
        val reasons = receipt.reviewReasons.toMutableSet()
        val parsedAmountPaise = parsed.amountPaise
        if (parsedAmountPaise == null) {
            reasons += "missing_amount"
        } else {
            val matchingRows = lines.filter { line ->
                amountRowPaise(line.text) == parsedAmountPaise
            }
            val maskedAmountFound = lines.any { line ->
                maskedMarkerPattern.containsMatchIn(line.text) &&
                    amountTokenPattern.findAll(line.text).any { match ->
                        amountPaise(match.groupValues[1]) == parsedAmountPaise
                    }
            }
            if (maskedAmountFound) reasons += "amount_on_masked_line"
            if (matchingRows.none { !maskedMarkerPattern.containsMatchIn(it.text) }) {
                reasons += "missing_amount_row"
            }
        }

        if (!strictReferencePattern.matches(parsed.reference.orEmpty())) reasons += "missing_or_invalid_reference"
        if (receipt.datetime.isNullOrBlank() || parsed.timestampMillis == null) reasons += "missing_datetime"
        if (receipt.direction !in setOf("debit", "credit") ||
            parsed.kind !in setOf(TransactionKind.EXPENSE, TransactionKind.INCOME)
        ) {
            reasons += "unclear_direction"
        }
        if (parsed.status != UpiPaymentStatus.SUCCESS) reasons += "payment_not_successful"
        if (referenceAlreadySaved) reasons += "reference_already_saved"
        if (receipt.needsReview && reasons.isEmpty()) reasons += "parser_uncertain"
        if (receipt.needsReview && parsed.accountLastFourDigits.isNullOrBlank()) reasons += "missing_account"

        val orderedReasons = reasons.sorted()
        return UpiAutoSaveDecision(
            canAutoSave = orderedReasons.isEmpty(),
            reviewReasons = orderedReasons,
        )
    }

    private fun amountPaise(text: String): Long? = try {
        BigDecimal(text.replace(",", "").trim())
            .movePointRight(2)
            .setScale(0, RoundingMode.UNNECESSARY)
            .longValueExact()
    } catch (_: NumberFormatException) {
        null
    } catch (_: ArithmeticException) {
        null
    }

    private fun amountRowPaise(text: String): Long? =
        amountRowPattern.matchEntire(text.trim())?.groupValues?.get(1)?.let(::amountPaise)
}
