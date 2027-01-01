package com.example.expensetracker.data.upi

import java.util.Locale

/** Faithful Kotlin port of parser/parse_gpay.py. */
object GPayParser {
    private val monthNames = setOf(
        "jan", "feb", "mar", "apr", "may", "jun",
        "jul", "aug", "sep", "oct", "nov", "dec",
    )
    private val amountPattern = Regex("""[₹$€£]?\s*(\d+(?:,\d{3})*(?:\.\d{1,2})?)""")
    private val amountOnlyPattern = Regex("""[₹$€£]?\s*\d+(?:,\d{3})*(?:\.\d{1,2})?""")
    private val partyToPattern = Regex("^(?:To|Paid to)\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val partyFromPattern = Regex("^(?:From|Received from)\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val accountPattern = Regex("\\b([A-Za-z][A-Za-z\\s]{2,}?)\\s+(\\d{4})\\b")
    private val dateTimePattern = Regex(
        """(\d{1,2}\s+[A-Za-z]{3}\s+\d{4},\s*\d{1,2}:\d{2}\s*(?:am|pm))""",
        RegexOption.IGNORE_CASE,
    )

    fun parse(
        lines: List<ReceiptLine>,
        imageWidth: Double = 1080.0,
        imageHeight: Double = 2400.0,
    ): ReceiptParseResult {
        val ordered = lines.sortedWith(compareBy<ReceiptLine> { it.y }.thenBy { it.x })
        val fullText = ordered.joinToString("\n") { it.text }

        var party: String? = null
        var direction = "unknown"
        var kind = "transfer"
        for (line in ordered) {
            if (lineYNorm(line, imageHeight) > 0.35) break
            val text = line.text.trim()
            val toMatch = partyToPattern.find(text)
            val fromMatch = partyFromPattern.find(text)
            when {
                toMatch != null && "@" !in toMatch.groupValues[1] -> {
                    direction = "debit"
                    party = toMatch.groupValues[1].trim()
                    break
                }
                fromMatch != null && "@" !in fromMatch.groupValues[1] -> {
                    direction = "credit"
                    party = fromMatch.groupValues[1].trim()
                    if ("reward" in party.lowercase(Locale.ROOT)) kind = "reward"
                    break
                }
            }
        }

        var amount: Double? = null
        var amountY: Double? = null
        val amountCandidates = mutableListOf<Triple<Double, Double, Double>>()
        for (line in ordered) {
            val text = line.text.trim()
            val yNorm = lineYNorm(line, imageHeight)
            val xNorm = lineXNorm(line, imageWidth)
            if (yNorm in 0.16..0.42 && xNorm in 0.10..0.85) {
                if (amountOnlyPattern.matches(text) && ("₹" in text || line.h >= 0.03 * imageHeight)) {
                    val value = cleanAmount(text)
                    if (value != null) amountCandidates += Triple(-line.h, line.y, value)
                }
            }
        }
        amountCandidates.sortedWith(compareBy<Triple<Double, Double, Double>> { it.first }
            .thenBy { it.second }.thenBy { it.third }).firstOrNull()?.let { candidate ->
            amountY = candidate.second
            amount = candidate.third
        }

        var note: String? = null
        var completedY: Double? = null
        for (line in ordered) {
            if (Regex("Completed", RegexOption.IGNORE_CASE).matches(line.text.trim())) {
                completedY = line.y
                break
            }
        }
        if (amountY != null && kind != "reward") {
            for (line in ordered) {
                val y = line.y
                if (y <= amountY + 15) continue
                if (completedY != null && y >= completedY - 10) break
                val text = line.text.trim()
                val lower = text.lowercase(Locale.ROOT)
                val actionText = lower.filter(Char::isLetterOrDigit)
                if (text.isEmpty() || actionText == "payagain" || actionText == "viewsplitrequest") continue
                if (lower.startsWith("rewarded for")) continue
                note = text
                break
            }
        }

        val datetime = dateTimePattern.find(fullText)?.groupValues?.get(1)
        val account = extractAccount(ordered, imageHeight)
        val toCard = belowAnchor(ordered, "^To\\s*:", imageHeight, imageWidth, 0.025)
        val fromCard = belowAnchor(ordered, "^From\\s*:", imageHeight, imageWidth, 0.025)

        var bankingName: String? = null
        var counterpartyBank: String? = null
        when {
            direction == "debit" -> bankingName = toCard
            direction == "credit" && kind != "reward" -> {
                if (fromCard != null) {
                    val bankMatch = Regex("\\(([^)]+)\\)\\s*$").find(fromCard)
                    if (bankMatch != null) {
                        counterpartyBank = bankMatch.groupValues[1].trim()
                        bankingName = Regex("\\s*\\([^)]+\\)\\s*$").replace(fromCard, "").trim()
                    } else {
                        bankingName = fromCard
                    }
                }
            }
        }

        val rawUtr = belowAnchor(
            ordered,
            "UPI\\s*reference\\s*number",
            imageHeight,
            imageWidth,
            0.05,
        )
        val utr = Regex("\\b(\\d{12})\\b").find(rawUtr.orEmpty())?.groupValues?.get(1)
            ?: Regex("UPI\\s*reference\\s*number[:\\s]*(\\d{12})", RegexOption.IGNORE_CASE)
                .find(fullText)?.groupValues?.get(1)

        val rawTransactionId = belowAnchor(
            ordered,
            "Google\\s*transaction\\s*ID",
            imageHeight,
            imageWidth,
            0.05,
        )
        val transactionId = Regex("\\b([A-Za-z0-9_-]{8,})\\b")
            .find(rawTransactionId.orEmpty())?.groupValues?.get(1)

        val utrRequired = kind != "reward"
        val needsReview = amount == null || party == null || (utrRequired && utr == null)
        return ReceiptParseResult(
            app = "gpay",
            kind = kind,
            direction = direction,
            amount = amount,
            party = party,
            bankingName = bankingName,
            counterpartyBank = counterpartyBank,
            account = account,
            note = note,
            datetime = datetime,
            phonepeTxId = null,
            gpayTxId = transactionId,
            utr = utr,
            needsReview = needsReview,
            rawGpayTxId = transactionId,
        )
    }

    private fun cleanAmount(text: String): Double? = amountPattern.find(text.trim())
        ?.groupValues?.get(1)?.replace(",", "")?.toDoubleOrNull()

    private fun lineXNorm(line: ReceiptLine, imageWidth: Double): Double =
        line.xNorm.takeIf { it.isFinite() } ?: line.x / maxOf(imageWidth, 1.0)

    private fun lineYNorm(line: ReceiptLine, imageHeight: Double): Double =
        line.yNorm.takeIf { it.isFinite() } ?: line.y / maxOf(imageHeight, 1.0)

    private fun belowAnchor(
        ordered: List<ReceiptLine>,
        anchorRegex: String,
        imageHeight: Double,
        imageWidth: Double,
        maxDyRatio: Double = 0.05,
        maxXNorm: Double = 1.0,
    ): String? {
        val pattern = Regex(anchorRegex, RegexOption.IGNORE_CASE)
        val maxDy = maxDyRatio * imageHeight
        for (index in ordered.indices) {
            val text = ordered[index].text.trim()
            if (!pattern.containsMatchIn(text)) continue
            if (":" in text) {
                val after = text.substringAfter(":", "").trim()
                if (after.isNotEmpty()) return after
            }
            val anchorY = ordered[index].y
            for (next in ordered.drop(index + 1)) {
                if (next.y - anchorY > maxDy) break
                val xNorm = lineXNorm(next, imageWidth)
                val candidate = next.text.trim()
                if (candidate.isNotEmpty() && xNorm <= maxXNorm) return candidate
            }
            break
        }
        return null
    }

    private fun extractAccount(ordered: List<ReceiptLine>, imageHeight: Double): String? {
        for (line in ordered) {
            val yNorm = lineYNorm(line, imageHeight)
            if (yNorm !in 0.45..0.78) continue
            val text = line.text.trim()
            val lower = text.lowercase(Locale.ROOT)
            if (listOf("upi", "ref", "transaction id", "okaxis", "okicici", "google pay")
                    .any(lower::contains)
            ) continue
            val match = accountPattern.find(text) ?: continue
            val bankPart = match.groupValues[1].trim()
            if (bankPart.split(Regex("\\s+")).first().lowercase(Locale.ROOT) in monthNames) continue
            return "${bankPart} ${match.groupValues[2]}"
        }
        return null
    }
}