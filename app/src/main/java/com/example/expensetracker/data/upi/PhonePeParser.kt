package com.example.expensetracker.data.upi

import java.util.Locale

/** Faithful Kotlin port of parser/parse_phonepe.py. */
object PhonePeParser {
    private val amountPattern = Regex("""[₹$€£]?\s*(\d+(?:,\d{3})*(?:\.\d{1,2})?)""")
    private val amountOnlyPattern = Regex("""[₹$€£]?\s*\d+(?:,\d{3})*(?:\.\d{1,2})?""")
    private val maskedAccountPattern = Regex("""\b(X+\d{3,4})\b""", RegexOption.IGNORE_CASE)
    private val utrPattern = Regex("""UPI\s*Ref\s*No\s*[:\-]?\s*(\d{12})""", RegexOption.IGNORE_CASE)
    private val transactionPattern = Regex("""\b(T\d{15,})\b""")
    private val dateTimePattern = Regex(
        """(\d{1,2}:\d{2}\s*(?:am|pm)\s+on\s+\d{1,2}\s+[A-Za-z]{3}\s+\d{4})""",
        RegexOption.IGNORE_CASE,
    )

    fun parse(
        lines: List<ReceiptLine>,
        imageWidth: Double = 1080.0,
        imageHeight: Double = 2400.0,
    ): ReceiptParseResult {
        val ordered = lines.sortedWith(compareBy<ReceiptLine> { it.y }.thenBy { it.x })
        val fullText = ordered.joinToString("\n") { it.text }

        val (direction, partyAnchor) = when {
            Regex("\\bPaid to\\b", RegexOption.IGNORE_CASE).containsMatchIn(fullText) -> "debit" to "Paid to"
            Regex("\\bReceived from\\b", RegexOption.IGNORE_CASE).containsMatchIn(fullText) ->
                "credit" to "Received from"
            else -> "unknown" to null
        }

        var party: String? = null
        var partyY: Double? = null
        val maxPartyDy = 0.12 * imageHeight
        if (partyAnchor != null) {
            for (index in ordered.indices) {
                val line = ordered[index]
                if (!Regex("^${Regex.escape(partyAnchor)}$", RegexOption.IGNORE_CASE).matches(line.text.trim())) {
                    continue
                }
                val anchorY = line.y
                val candidates = ordered.drop(index + 1).filter { next ->
                    next.y - anchorY in 0.0..maxPartyDy &&
                        lineXNorm(next, imageWidth) < 0.75 &&
                        !looksLikeAmountOrPhone(next.text)
                }.sortedWith(compareBy<ReceiptLine> { it.y }.thenBy { it.x })
                candidates.firstOrNull()?.let { candidate ->
                    party = candidate.text.trim()
                    partyY = candidate.y
                }
                break
            }
        }

        var amount: Double? = null
        val amountCandidates = mutableListOf<Triple<Double, Double, Double>>()
        for (line in ordered) {
            val text = line.text.trim()
            if (lineXNorm(line, imageWidth) > 0.75 && amountOnlyPattern.matches(text)) {
                val value = parseAmount(text)
                if (value != null) {
                    val yDistance = partyY?.let { kotlin.math.abs(line.y - it) } ?: line.y
                    amountCandidates += Triple(yDistance, -line.conf, value)
                }
            }
        }
        amountCandidates.sortedWith(compareBy<Triple<Double, Double, Double>> { it.first }
            .thenBy { it.second }.thenBy { it.third }).firstOrNull()?.let { amount = it.third }

        var note: String? = null
        val maxNoteDy = 0.08 * imageHeight
        for (index in ordered.indices) {
            if (!Regex("Message", RegexOption.IGNORE_CASE).matches(ordered[index].text.trim())) continue
            val anchorY = ordered[index].y
            for (next in ordered.drop(index + 1)) {
                if (next.y - anchorY > maxNoteDy) break
                val candidate = next.text.trim()
                if (candidate.isEmpty()) continue
                if (Regex("Transaction ID|Debited from|Credited to|UPI Ref", RegexOption.IGNORE_CASE)
                        .containsMatchIn(candidate)
                ) break
                note = candidate
                break
            }
            break
        }

        var bankingName: String? = null
        val maxBankDy = 0.06 * imageHeight
        for (index in ordered.indices) {
            if (!Regex("Banking Name", RegexOption.IGNORE_CASE).matches(ordered[index].text.trim())) continue
            val anchorY = ordered[index].y
            val following = ordered.drop(index + 1) + ordered[index]
            for ((candidateIndex, next) in following.withIndex()) {
                if (candidateIndex < following.lastIndex && next.y - anchorY > maxBankDy) break
                val text = next.text.trim()
                if (":" in text) {
                    val cleaned = Regex("^.*?:\\s*").replace(text, "").trim()
                    if (cleaned.isNotEmpty()) {
                        bankingName = cleaned
                        break
                    }
                } else if (candidateIndex < following.lastIndex && text.isNotEmpty()) {
                    bankingName = Regex("^:\\s*").replace(text, "").trim()
                    break
                }
            }
            break
        }

        var account: String? = null
        val maxAccountDy = 0.10 * imageHeight
        for (index in ordered.indices) {
            if (!Regex("^(Debited from|Credited to)$", RegexOption.IGNORE_CASE)
                    .matches(ordered[index].text.trim())
            ) continue
            val anchorY = ordered[index].y
            for (next in ordered.drop(index + 1)) {
                if (next.y - anchorY > maxAccountDy) break
                val match = maskedAccountPattern.find(next.text)
                if (match != null) {
                    account = match.groupValues[1].uppercase(Locale.ROOT)
                    break
                }
            }
            if (account != null) break
        }

        val utr = utrPattern.find(fullText)?.groupValues?.get(1)
        val transactionId = transactionPattern.find(fullText)?.groupValues?.get(1)
        val datetime = dateTimePattern.find(fullText)?.groupValues?.get(1)
        val partyInvalid = party == null || looksLikeAmountOrPhone(party.orEmpty())
        val needsReview = amount == null || utr == null || partyInvalid || (direction == "debit" && account == null)

        return ReceiptParseResult(
            app = "phonepe",
            kind = "transfer",
            direction = direction,
            amount = amount,
            party = party,
            bankingName = bankingName,
            counterpartyBank = null,
            account = account,
            note = note,
            datetime = datetime,
            phonepeTxId = transactionId,
            gpayTxId = null,
            utr = utr,
            needsReview = needsReview,
        )
    }

    private fun parseAmount(text: String): Double? = amountPattern.find(text.trim())
        ?.groupValues?.get(1)?.replace(",", "")?.toDoubleOrNull()

    private fun looksLikeAmountOrPhone(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || amountOnlyPattern.matches(trimmed)) return true
        return trimmed.startsWith("+91") || "••••" in trimmed ||
            Regex("X+\\d{3,4}", RegexOption.IGNORE_CASE).matches(trimmed)
    }

    private fun lineXNorm(line: ReceiptLine, imageWidth: Double): Double =
        line.xNorm.takeIf { it.isFinite() } ?: line.x / maxOf(imageWidth, 1.0)
}