package com.example.expensetracker.data.upi

import java.util.Locale

/** Parsed payment details. Review reasons are stable identifiers, not user-facing text. */
data class ReceiptData(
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
    val rawGpayTxId: String?,
    val utr: String?,
    val dedupKey: String?,
    val needsReview: Boolean,
    val reviewReasons: List<String>,
    internal val amountSourceText: String? = null,
    internal val accountRowAmount: Double? = null,
)

/** Kotlin port of the frozen reference parser, operating on EXIF-oriented image coordinates. */
object ReceiptParser {
    private val dateMonth = Regex("\\b(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\b", RegexOption.IGNORE_CASE)
    private val utrPattern = Regex("^\\d{12}$")
    private val gpayIdPattern = Regex("^C[Iil10]CAg[A-Za-z0-9_-]{7,}$")
    private val amountPattern = Regex("[₹$€£]?\\s*(\\d+(?:,\\d{3})*(?:\\.\\d{1,2})?)")
    private val exactAmountPattern = Regex("[₹$€£]?\\s*\\d+(?:,\\d{3})*(?:\\.\\d{1,2})?")
    private val loosePhonePeDate = Regex("(\\d{1,2}:\\d{2})\\s*(am|pm)\\s*(?:on)?\\s*(\\d{1,2})\\s*([a-z]{3,9})\\s*(\\d{4})", RegexOption.IGNORE_CASE)
    private val looseGpayDate = Regex("(\\d{1,2})\\s*([a-z]{3,9})\\s*(\\d{4})\\s*,?\\s*(\\d{1,2}:\\d{2})\\s*(am|pm)", RegexOption.IGNORE_CASE)
    private val monthNames = setOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    fun parse(page: OcrPage): ReceiptData {
        val lines = page.lines
            .map { line ->
                PositionedLine(
                    line,
                    line.xNorm.toDouble() * page.width,
                    line.yNorm.toDouble() * page.height,
                    line.hNorm.toDouble() * page.height,
                )
            }
            .sortedWith(compareBy<PositionedLine> { it.y }.thenBy { it.x })
        val joined = lines.joinToString("\n") { it.ocr.text }
        val detectedApp = detectApp(lines)
        val draft = when (detectedApp) {
            "phonepe" -> parsePhonePe(lines, page.width, page.height, joined)
            "gpay" -> parseGpay(lines, page.width, page.height, joined)
            else -> Draft(
                ReceiptData(
                    app = "unknown", kind = "transfer", direction = "unknown", amount = null,
                    party = null, bankingName = null, counterpartyBank = null, account = null,
                    note = null, datetime = null, phonepeTxId = null, gpayTxId = null,
                    rawGpayTxId = null, utr = null, dedupKey = null, needsReview = true,
                    reviewReasons = listOf("unknown_app"),
                ),
            )
        }
        val initial = draft.receipt
        val base = initial.copy(datetime = initial.datetime ?: fallbackDatetime(lines))
        val reasons = base.reviewReasons.toMutableSet()
        if (base.amount == null) reasons += "missing_amount"
        if (base.app == "phonepe") {
            if (!utrPattern.matches(base.utr.orEmpty())) reasons += "missing_utr"
            if (base.party.isNullOrBlank()) reasons += "missing_party"
            if (base.account.isNullOrBlank()) reasons += "missing_account"
        }
        if (base.amount != null) {
            val amountString = base.amount.toString().removeSuffix(".0")
            if (lines.any { isDateLikeAmount(it.ocr.text, amountString) }) reasons += "amount_collides_with_date"
        }
        var rawGpayId = base.rawGpayTxId
        var gpayId = base.gpayTxId
        if (base.app == "gpay") {
            rawGpayId = base.gpayTxId
            gpayId = base.gpayTxId?.filterNot(Char::isWhitespace)
            if (gpayId != null && !gpayIdPattern.matches(gpayId)) reasons += "gpay_tx_id_ambiguous"
            if (base.kind == "transfer" && !utrPattern.matches(base.utr.orEmpty())) reasons += "missing_or_invalid_utr"
            if (base.account.isNullOrBlank()) reasons += "missing_account"
        }
        if (base.datetime.isNullOrBlank()) reasons += "missing_datetime"

        val finalReasons = reasons.toList().sorted()
        val computed = base.copy(
            rawGpayTxId = rawGpayId,
            gpayTxId = gpayId,
            dedupKey = computeDedupKey(base.copy(gpayTxId = gpayId)),
            needsReview = base.needsReview || finalReasons.isNotEmpty(),
            reviewReasons = finalReasons,
            amountSourceText = draft.amountSourceText,
            accountRowAmount = draft.accountRowAmount,
        )
        return PaymentLedgerGuard.apply(computed)
    }

    private fun detectApp(lines: List<PositionedLine>): String {
        val compact = lines.joinToString(" ") { compactText(it.ocr.text) }
        return when {
            listOf("phonepetransactionid", "upirefno", "creditedto", "debitedfrom", "receivedfrom", "paidto").any(compact::contains) -> "phonepe"
            listOf("googlepay", "googletransactionid", "upireferencenumber", "upireference").any(compact::contains) -> "gpay"
            else -> "unknown"
        }
    }

    private fun parsePhonePe(
        lines: List<PositionedLine>,
        imageWidth: Int,
        imageHeight: Int,
        fullText: String,
    ): Draft {
        val debit = Regex("\\bPaid to\\b", RegexOption.IGNORE_CASE).containsMatchIn(fullText)
        val credit = Regex("\\bReceived from\\b", RegexOption.IGNORE_CASE).containsMatchIn(fullText)
        val direction = when { debit -> "debit"; credit -> "credit"; else -> "unknown" }
        val anchor = when (direction) { "debit" -> "Paid to"; "credit" -> "Received from"; else -> null }
        var party: String? = null
        var partyY: Double? = null
        if (anchor != null) {
            val anchorIndex = lines.indexOfFirst { it.ocr.text.trim().equals(anchor, true) }
            if (anchorIndex >= 0) {
                val y = lines[anchorIndex].y
                val candidate = lines.drop(anchorIndex + 1).firstOrNull { line ->
                    line.y - y in 0.0..(0.12 * imageHeight) && line.ocr.xNorm < 0.75f &&
                        !looksLikeAmountOrPhone(line.ocr.text)
                }
                party = candidate?.ocr?.text?.trim()
                partyY = candidate?.y
            }
        }

        val amountLine = lines.asSequence().filter { line ->
            line.ocr.xNorm > 0.75f && exactAmountPattern.matches(line.ocr.text.trim())
        }.mapNotNull { line ->
            val amount = parseAmount(line.ocr.text) ?: return@mapNotNull null
            val distance = partyY?.let { kotlin.math.abs(line.y - it) } ?: line.y
            Triple(distance, -line.ocr.conf, line to amount)
        }.minWithOrNull(compareBy<Triple<Double, Float, Pair<PositionedLine, Double>>> { it.first }.thenBy { it.second })
        val amountText = amountLine?.third?.first?.ocr?.text
        val amount = amountLine?.third?.second

        var note: String? = null
        val messageIndex = lines.indexOfFirst { it.ocr.text.trim().equals("Message", true) }
        if (messageIndex >= 0) {
            val anchorY = lines[messageIndex].y
            note = lines.drop(messageIndex + 1).takeWhile { it.y - anchorY <= imageHeight * 0.08 }
                .firstOrNull { line ->
                    val text = line.ocr.text.trim()
                    text.isNotEmpty() && !Regex("Transaction ID|Debited from|Credited to|UPI Ref", RegexOption.IGNORE_CASE).containsMatchIn(text) &&
                        !isActionLabel(text)
                }?.ocr?.text?.trim()
        }

        var bankingName: String? = null
        val bankIndex = lines.indexOfFirst { it.ocr.text.trim().equals("Banking Name", true) }
        if (bankIndex >= 0) {
            val anchorY = lines[bankIndex].y
            for (line in lines.drop(bankIndex + 1) + lines[bankIndex]) {
                if (line !== lines[bankIndex] && line.y - anchorY > imageHeight * 0.06) break
                val text = line.ocr.text.trim()
                if (":" in text) {
                    bankingName = text.substringAfter(':').trim().takeIf(String::isNotEmpty)
                    if (bankingName != null) break
                } else if (line !== lines[bankIndex] && text.isNotEmpty()) {
                    bankingName = text.removePrefix(":").trim()
                    break
                }
            }
        }

        var account: String? = null
        var accountRowAmount: Double? = null
        val accountAnchor = Regex("^(Debited from|Credited to)$", RegexOption.IGNORE_CASE)
        for (index in lines.indices) {
            if (!accountAnchor.matches(lines[index].ocr.text.trim())) continue
            val anchorY = lines[index].y
            for (line in lines.drop(index + 1).takeWhile { it.y - anchorY <= imageHeight * 0.10 }) {
                Regex("\\b(X+\\d{3,4})\\b", RegexOption.IGNORE_CASE).find(line.ocr.text)?.let {
                    account = it.value.uppercase(Locale.ROOT)
                    accountRowAmount = parseCurrencyAmount(line.ocr.text)
                    break
                }
            }
            if (account != null) break
        }

        val utr = Regex("UPI\\s*Ref\\s*No\\s*[:\\-]?\\s*(\\d{12})", RegexOption.IGNORE_CASE).find(fullText)?.groupValues?.get(1)
        val txId = Regex("\\b(T\\d{15,})\\b").find(fullText)?.groupValues?.get(1)
        val datetime = Regex("(\\d{1,2}:\\d{2}\\s*(?:am|pm)\\s+on\\s+\\d{1,2}\\s+[A-Za-z]{3}\\s+\\d{4})", RegexOption.IGNORE_CASE)
            .find(fullText)?.groupValues?.get(1)
        val missing = amount == null || utr == null || party == null || (direction == "debit" && account == null)
        return Draft(
            ReceiptData(
                app = "phonepe", kind = "transfer", direction = direction, amount = amount,
                party = party, bankingName = bankingName, counterpartyBank = null, account = account,
                note = note, datetime = datetime, phonepeTxId = txId, gpayTxId = null,
                rawGpayTxId = null, utr = utr, dedupKey = null, needsReview = missing,
                reviewReasons = emptyList(),
            ),
            amountText,
            accountRowAmount,
        )
    }

    private fun parseGpay(lines: List<PositionedLine>, imageWidth: Int, imageHeight: Int, fullText: String): Draft {
        var party: String? = null
        var direction = "unknown"
        var kind = "transfer"
        for (line in lines) {
            if (line.ocr.yNorm > 0.35f) break
            val text = line.ocr.text.trim()
            val to = Regex("^(?:To|Paid to)\\s+(.+)$", RegexOption.IGNORE_CASE).find(text)
            val from = Regex("^(?:From|Received from)\\s+(.+)$", RegexOption.IGNORE_CASE).find(text)
            if (to != null && '@' !in to.groupValues[1]) {
                direction = "debit"
                party = to.groupValues[1].trim()
                break
            }
            if (from != null && '@' !in from.groupValues[1]) {
                direction = "credit"
                party = from.groupValues[1].trim()
                if ("reward" in party!!.lowercase(Locale.ROOT)) kind = "reward"
                break
            }
        }

        val amountLine = lines.asSequence().filter { line ->
            line.ocr.yNorm in 0.16f..0.42f && line.ocr.xNorm in 0.10f..0.85f &&
                exactAmountPattern.matches(line.ocr.text.trim()) &&
                ("₹" in line.ocr.text || line.height >= 0.03 * imageHeight)
        }.sortedWith(compareByDescending<PositionedLine> { it.height }.thenBy { it.y }).firstOrNull()
        val amount = amountLine?.let { parseAmount(it.ocr.text) }
        var note: String? = null
        val completedY = lines.firstOrNull { it.ocr.text.trim().equals("Completed", true) }?.y
        if (amountLine != null && kind != "reward") {
            note = lines.asSequence().filter { line ->
                line.y > amountLine.y + 15 && (completedY == null || line.y < completedY - 10)
            }.map { it.ocr.text.trim() }.firstOrNull { text ->
                val lower = text.lowercase(Locale.ROOT)
                text.isNotEmpty() && !isActionLabel(text) && !lower.startsWith("rewarded for")
            }
        }

        val datetime = Regex("(\\d{1,2}\\s+[A-Za-z]{3}\\s+\\d{4},\\s*\\d{1,2}:\\d{2}\\s*(?:am|pm))", RegexOption.IGNORE_CASE)
            .find(fullText)?.groupValues?.get(1)
        val account = lines.firstNotNullOfOrNull { line ->
            if (line.ocr.yNorm !in 0.45f..0.78f) return@firstNotNullOfOrNull null
            val text = line.ocr.text.trim()
            val lower = text.lowercase(Locale.ROOT)
            if (listOf("upi", "ref", "transaction id", "okaxis", "okicici", "google pay").any(lower::contains)) return@firstNotNullOfOrNull null
            val match = Regex("\\b([A-Za-z][A-Za-z\\s]{2,}?)\\s+(\\d{4})\\b").find(text) ?: return@firstNotNullOfOrNull null
            val bankPart = match.groupValues[1].trim()
            if (bankPart.substringBefore(' ').lowercase(Locale.ROOT) in monthNames) return@firstNotNullOfOrNull null
            "$bankPart ${match.groupValues[2]}"
        }
        val toCard = belowAnchor(lines, Regex("^To\\s*:", RegexOption.IGNORE_CASE), imageHeight, 0.025)
        val fromCard = belowAnchor(lines, Regex("^From\\s*:", RegexOption.IGNORE_CASE), imageHeight, 0.025)
        var bankingName: String? = null
        var counterpartyBank: String? = null
        if (direction == "debit") bankingName = toCard
        else if (direction == "credit" && kind != "reward" && fromCard != null) {
            val bank = Regex("\\(([^)]+)\\)\\s*$").find(fromCard)
            if (bank != null) {
                counterpartyBank = bank.groupValues[1].trim()
                bankingName = fromCard.replace(Regex("\\s*\\([^)]+\\)\\s*$"), "").trim()
            } else bankingName = fromCard
        }
        val utrText = belowAnchor(lines, Regex("UPI\\s*reference\\s*number", RegexOption.IGNORE_CASE), imageHeight, 0.05)
        val utr = Regex("\\b(\\d{12})\\b").find(utrText.orEmpty())?.groupValues?.get(1)
            ?: Regex("UPI\\s*reference\\s*number[:\\s]*(\\d{12})", RegexOption.IGNORE_CASE).find(fullText)?.groupValues?.get(1)
        val txText = belowAnchor(lines, Regex("Google\\s*transaction\\s*ID", RegexOption.IGNORE_CASE), imageHeight, 0.05)
        val txId = Regex("\\b([A-Za-z0-9_-]{8,})\\b").find(txText.orEmpty())?.groupValues?.get(1)
        val missing = amount == null || party == null || (kind != "reward" && utr == null)
        return Draft(
            ReceiptData(
                app = "gpay", kind = kind, direction = direction, amount = amount, party = party,
                bankingName = bankingName, counterpartyBank = counterpartyBank, account = account,
                note = note, datetime = datetime, phonepeTxId = null, gpayTxId = txId,
                rawGpayTxId = txId, utr = utr, dedupKey = null, needsReview = missing,
                reviewReasons = emptyList(),
            ),
            amountLine?.ocr?.text,
            null,
        )
    }

    private fun belowAnchor(
        lines: List<PositionedLine>,
        regex: Regex,
        imageHeight: Int,
        maxDyRatio: Double,
        maxXNorm: Float = 1f,
    ): String? {
        for (index in lines.indices) {
            val text = lines[index].ocr.text.trim()
            if (!regex.containsMatchIn(text)) continue
            if (':' in text) text.substringAfter(':').trim().takeIf(String::isNotEmpty)?.let { return it }
            val anchorY = lines[index].y
            return lines.drop(index + 1).takeWhile { it.y - anchorY <= imageHeight * maxDyRatio }
                .firstOrNull { it.ocr.xNorm <= maxXNorm && it.ocr.text.trim().isNotEmpty() }
                ?.ocr?.text?.trim()
        }
        return null
    }

    private fun parseAmount(text: String): Double? = amountPattern.find(text.trim())?.groupValues?.get(1)
        ?.replace(",", "")?.toDoubleOrNull()

    private fun parseCurrencyAmount(text: String): Double? {
        val currencyMatch = Regex("[₹$€£]\\s*(\\d+(?:,\\d{3})*(?:\\.\\d{1,2})?)").find(text) ?: return null
        return currencyMatch.groupValues[1].replace(",", "").toDoubleOrNull()
    }

    private fun looksLikeAmountOrPhone(text: String): Boolean {
        val value = text.trim()
        return value.isEmpty() || exactAmountPattern.matches(value) || value.startsWith("+91") ||
            "••••" in value || Regex("X+\\d{3,4}", RegexOption.IGNORE_CASE).matches(value)
    }

    private fun isDateLikeAmount(line: String, amount: String): Boolean =
        dateMonth.containsMatchIn(line.lowercase(Locale.ROOT)) &&
            Regex("(?:^|[^0-9.])${Regex.escape(amount)}(?=$|[^0-9.])", RegexOption.IGNORE_CASE).containsMatchIn(line)

    private fun computeDedupKey(receipt: ReceiptData): String? {
        val app = receipt.app.ifBlank { "unknown" }
        return when {
            receipt.utr != null && utrPattern.matches(receipt.utr) -> "$app:utr:${receipt.utr}"
            receipt.phonepeTxId != null -> "$app:tx:${receipt.phonepeTxId}"
            receipt.gpayTxId != null -> "$app:gpay:${receipt.gpayTxId}"
            else -> null
        }
    }

    private fun compactText(text: String): String = text.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "")

    private fun isActionLabel(text: String): Boolean {
        val compact = compactText(text)
        return "viewsplitrequest" in compact || "payagain" in compact
    }

    /** Used only for replay comparisons; stored/displayed datetime text remains unchanged. */
    fun normalizedDatetimeForComparison(value: String?): String? = value
        ?.replace(Regex("(?i)(\\d)(am|pm)\\b"), "\$1 \$2")
        ?.replace(Regex("\\s+"), " ")
        ?.trim()

    private fun fallbackDatetime(lines: List<PositionedLine>): String? {
        for (line in lines) {
            val text = line.ocr.text.trim().replace(Regex("\\s+"), " ")
            val phonepe = loosePhonePeDate.find(text)
            if (phonepe != null) {
                val (hhmm, ap, day, month, year) = phonepe.destructured
                return "$hhmm ${ap.lowercase(Locale.ROOT)} on ${day.toInt()} ${month.take(3).replaceFirstChar(Char::uppercase)} $year"
            }
            val gpay = looseGpayDate.find(text)
            if (gpay != null) {
                val (day, month, year, hhmm, ap) = gpay.destructured
                return "${day.toInt()} ${month.take(3).replaceFirstChar(Char::uppercase)} $year, $hhmm ${ap.lowercase(Locale.ROOT)}"
            }
        }
        return null
    }

    private data class Draft(
        val receipt: ReceiptData,
        val amountSourceText: String? = null,
        val accountRowAmount: Double? = null,
    )

    private data class PositionedLine(val ocr: OcrLine, val x: Double, val y: Double, val height: Double)
}

/** Additional conservative checks applied before a parsed value can enter the ledger. */
object PaymentLedgerGuard {
    fun apply(receipt: ReceiptData, accountMatched: Boolean = true): ReceiptData {
        val reasons = receipt.reviewReasons.toMutableSet()
        val source = receipt.amountSourceText.orEmpty()
        if (receipt.amount != null && ("••" in source || Regex("\\+91.*\\d{3,4}").containsMatchIn(source))) {
            reasons += "amount_on_masked_phone_line"
        }
        val rowAmount = receipt.accountRowAmount
        if (receipt.amount != null && rowAmount != null && kotlin.math.abs(receipt.amount - rowAmount) >= 0.01) {
            reasons += "account_row_amount_mismatch"
        }
        if (!accountMatched) reasons += "account_unmatched"
        val sorted = reasons.toList().sorted()
        return receipt.copy(needsReview = receipt.needsReview || sorted.isNotEmpty(), reviewReasons = sorted)
    }
}

enum class ReceiptDisposition { SAVE, REVIEW }

object ReceiptStorageRules {
    fun disposition(receipt: ReceiptData): ReceiptDisposition =
        if (receipt.needsReview || receipt.dedupKey.isNullOrBlank()) ReceiptDisposition.REVIEW else ReceiptDisposition.SAVE
}
