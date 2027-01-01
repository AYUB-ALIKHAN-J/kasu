package com.example.expensetracker.data.upi

data class ReceiptPoint(
    val x: Double,
    val y: Double,
)

data class DetectedReceiptText(
    val text: String,
    val confidence: Double,
    val polygon: List<ReceiptPoint>,
)

data class ReceiptLine(
    val text: String,
    val conf: Double,
    val x: Double,
    val y: Double,
    val h: Double,
    val xNorm: Double,
    val yNorm: Double,
    val hNorm: Double,
)

data class ReceiptParseResult(
    val app: String,
    val kind: String,
    val direction: String,
    val amount: Double?,
    val party: String?,
    val bankingName: String?,
    val counterpartyBank: String?,
    val account: String?,
    val note: String?,
    val datetime: String?,
    val phonepeTxId: String?,
    val gpayTxId: String?,
    val utr: String?,
    val needsReview: Boolean,
    val rawGpayTxId: String? = null,
    val dedupKey: String? = null,
    val reviewReasons: List<String> = emptyList(),
) {
    fun toContractFields(): Map<String, Any?> = linkedMapOf(
        "app" to app,
        "kind" to kind,
        "direction" to direction,
        "amount" to amount,
        "party" to party,
        "banking_name" to bankingName,
        "counterparty_bank" to counterpartyBank,
        "account" to account,
        "note" to note,
        "datetime" to datetime,
        "phonepe_tx_id" to phonepeTxId,
        "gpay_tx_id" to gpayTxId,
        "raw_gpay_tx_id" to rawGpayTxId,
        "utr" to utr,
        "dedup_key" to dedupKey,
        "needs_review" to needsReview,
        "review_reasons" to reviewReasons,
    )
}

/** Routes image-OCR lines using the same marker rules as parser/parse_receipt.py. */
object ReceiptParser {
    private val dateMonthPattern = Regex("\\b(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\b", RegexOption.IGNORE_CASE)
    private val phonePeLooseDateTimePattern = Regex(
        "(\\d{1,2}:\\d{2})\\s*(am|pm)\\s*(?:on)?\\s*(\\d{1,2})\\s*([a-z]{3,9})\\s*(\\d{4})",
        RegexOption.IGNORE_CASE,
    )
    private val gpayLooseDateTimePattern = Regex(
        "(\\d{1,2})\\s*([a-z]{3,9})\\s*(\\d{4})\\s*,?\\s*(\\d{1,2}:\\d{2})\\s*(am|pm)",
        RegexOption.IGNORE_CASE,
    )
    private val utrPattern = Regex("^\\d{12}$")

    fun extractLines(
        results: List<DetectedReceiptText>,
        imageWidth: Int,
        imageHeight: Int,
    ): List<ReceiptLine> = results.mapNotNull { result ->
        val polygon = result.polygon
        if (polygon.isEmpty()) return@mapNotNull null

        val x0 = polygon.minOf { it.x }
        val y0 = polygon.minOf { it.y }
        val x1 = polygon.maxOf { it.x }
        val y1 = polygon.maxOf { it.y }
        val height = y1 - y0
        ReceiptLine(
            text = result.text,
            conf = result.confidence,
            x = x0,
            y = y0,
            h = height,
            xNorm = x0 / maxOf(imageWidth, 1),
            yNorm = y0 / maxOf(imageHeight, 1),
            hNorm = height / maxOf(imageHeight, 1),
        )
    }.sortedWith(compareBy<ReceiptLine> { it.y }.thenBy { it.x })

    fun parse(
        lines: List<ReceiptLine>,
        imageWidth: Double = 1080.0,
        imageHeight: Double = 2400.0,
    ): ReceiptParseResult {
        val ordered = lines.sortedWith(compareBy<ReceiptLine> { it.y }.thenBy { it.x })
        val app = detectApp(ordered)
        val parsed = when (app) {
            "phonepe" -> PhonePeParser.parse(ordered, imageWidth, imageHeight)
            "gpay" -> GPayParser.parse(ordered, imageWidth, imageHeight)
            else -> ReceiptParseResult(
                app = "unknown",
                kind = "transfer",
                direction = "unknown",
                amount = null,
                party = null,
                bankingName = null,
                counterpartyBank = null,
                account = null,
                note = null,
                datetime = null,
                phonepeTxId = null,
                gpayTxId = null,
                utr = null,
                needsReview = true,
                reviewReasons = listOf("unknown_app"),
            )
        }

        val datetime = parsed.datetime ?: fallbackDateTime(ordered)
        val phonePeTxId = parsed.phonepeTxId ?: if (app == "phonepe") extractPhonePeTransactionId(ordered) else null
        val rawGpayTxId = parsed.rawGpayTxId ?: if (app == "gpay") parsed.gpayTxId else null
        val amountText = parsed.amount?.let(::formatAmountForGuard)
        val reasons = parsed.reviewReasons.toMutableSet()
        if (parsed.amount == null) {
            reasons += "missing_amount"
        } else if (amountText != null && ordered.any { line -> isDateLikeAmount(line.text, amountText) }
        ) {
            reasons += "amount_collides_with_date"
        }
        if (app == "gpay") {
            if (parsed.kind == "transfer" && !utrPattern.matches(parsed.utr.orEmpty())) {
                reasons += "missing_or_invalid_utr"
            }
            if (parsed.account.isNullOrBlank()) reasons += "missing_account"
        }
        if (datetime == null) reasons += "missing_datetime"

        val normalizedReasons = reasons.sorted()
        val dedupKey = when {
            utrPattern.matches(parsed.utr.orEmpty()) -> "${parsed.app}:utr:${parsed.utr}"
            !phonePeTxId.isNullOrBlank() -> "${parsed.app}:tx:$phonePeTxId"
            !parsed.gpayTxId.isNullOrBlank() -> "${parsed.app}:gpay:${parsed.gpayTxId}"
            else -> null
        }
        return parsed.copy(
            datetime = datetime,
            phonepeTxId = phonePeTxId,
            rawGpayTxId = rawGpayTxId,
            dedupKey = dedupKey,
            needsReview = parsed.needsReview || normalizedReasons.isNotEmpty(),
            reviewReasons = normalizedReasons,
            note = parsed.note?.takeUnless(::isNonNoteAction),
        )
    }

    private fun detectApp(lines: List<ReceiptLine>): String {
        val joined = lines.joinToString(" ") { compactText(it.text) }
        return when {
            listOf("phonepetransactionid", "upirefno", "creditedto", "debitedfrom", "receivedfrom", "paidto")
                .any(joined::contains) -> "phonepe"
            listOf("googlepay", "googletransactionid", "upireferencenumber", "upireference")
                .any(joined::contains) -> "gpay"
            else -> "unknown"
        }
    }

    private fun compactText(value: String): String =
        value.lowercase().filter(Char::isLetterOrDigit)

    private fun extractPhonePeTransactionId(lines: List<ReceiptLine>): String? {
        for ((index, line) in lines.withIndex()) {
            val inline = Regex("(T\\d{18,})", RegexOption.IGNORE_CASE).find(line.text.uppercase())
            if (inline != null) return inline.groupValues[1]
            if ("phonepetransactionid" in compactText(line.text)) {
                val next = lines.getOrNull(index + 1)?.text?.replace(Regex("\\s+"), "")?.uppercase().orEmpty()
                Regex("(T\\d{15,})").find(next)?.let { return it.groupValues[1] }
            }
        }
        return null
    }

    private fun fallbackDateTime(lines: List<ReceiptLine>): String? {
        for (line in lines) {
            val text = line.text.replace(Regex("\\s+"), " ").trim()
            phonePeLooseDateTimePattern.find(text)?.let { match ->
                val (time, meridiem, day, month, year) = match.destructured
                return "$time ${meridiem.lowercase()} on ${day.toInt()} ${month.take(3).replaceFirstChar(Char::uppercase)} $year"
            }
            gpayLooseDateTimePattern.find(text)?.let { match ->
                val (day, month, year, time, meridiem) = match.destructured
                return "${day.toInt()} ${month.take(3).replaceFirstChar(Char::uppercase)} $year, $time ${meridiem.lowercase()}"
            }
        }
        return null
    }

    private fun formatAmountForGuard(amount: Double): String =
        java.math.BigDecimal.valueOf(amount).stripTrailingZeros().toPlainString()

    private fun isDateLikeAmount(lineText: String, amountText: String): Boolean {
        if (!dateMonthPattern.containsMatchIn(lineText)) return false
        return Regex("(?:^|[^0-9.])${Regex.escape(amountText)}(?=$|[^0-9.])")
            .containsMatchIn(lineText.lowercase())
    }

    private fun isNonNoteAction(note: String): Boolean {
        val normalized = note.lowercase().filter(Char::isLetterOrDigit)
        return "viewsplitrequest" in normalized || "payagain" in normalized
    }
}