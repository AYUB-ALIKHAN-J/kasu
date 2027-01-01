package com.example.expensetracker.data.upi

import com.example.expensetracker.data.model.TransactionKind
import java.math.BigDecimal
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class UpiSource {
    GPAY,
    PHONEPE,
    OTHER_UPI,
}

enum class UpiPaymentStatus {
    SUCCESS,
    FAILED,
    PENDING,
    UNKNOWN,
}

data class ParsedUpiTransaction(
    val source: UpiSource,
    val status: UpiPaymentStatus,
    val kind: TransactionKind?,
    val amountPaise: Long?,
    val payee: String?,
    val note: String?,
    val timestampMillis: Long?,
    val accountLastFourDigits: String?,
    val reference: String?,
    val transactionId: String? = null,
    val dedupKey: String? = null,
    val reviewReasons: List<String> = emptyList(),
)

/** Parses receipt text only; it deliberately has no Android or OCR-engine dependencies. */
object UpiTextParser {
    private val currencyPattern = Regex("₹\\s*([0-9][0-9,]*(?:\\.[0-9]+)?)")
    private val bareAmountPattern = Regex("^\\s*([0-9][0-9,]*(?:\\.[0-9]+)?)\\s*$")
    private val leadingGoogleReferencePattern = Regex("^\\s*([A-Za-z0-9]{12,64})\\s*$")
    private val googleReferencePattern = Regex(
        "(?is)UPI\\s+reference\\s+number\\s*:?\\s*(?:\\r?\\n\\s*)?([A-Za-z0-9]{12,64})\\b",
    )
    private val googleReferenceLabelPattern = Regex(
        "(?i)^\\s*UPI\\s+reference\\s+number\\s*:?[ \\t]*(.*?)\\s*$",
    )
    private val phonePeReferenceLabelPattern = Regex(
        "(?im)^\\s*(?:UTR|UPI\\s+Ref(?:erence)?\\s+No\\.?)\\s*:?\\s*(.*?)\\s*$",
    )
    private val phonePeReferenceValuePattern = Regex("^([A-Za-z0-9]{9,16})$")
    private val googleReferenceValuePattern = Regex("^([A-Za-z0-9]{12,64})$")
    private val labeledNotePattern = Regex("(?im)^\\s*(?:note|message|description)\\s*:?\\s*(.*?)\\s*$")
    private val noteLabelLinePattern = Regex("(?i)^(?:note|message|description)\\s*:?$")
    private val phonePeAccountPattern = Regex("(?i)\\b(?:XXXXXX|XX)\\s*(\\d{4,})\\b")
    private val bankAccountPattern = Regex("(?im)^.*\\bBANK\\b.*?(\\d{4})\\s*$")
    private val googleBankAccountPattern = Regex("(?im)^\\s*bank\\s+of\\s+.*?(\\d{4})\\s*$")
    private val googlePhoneLinePattern = Regex("(?i)\\+\\s*91\\b")
    private val phonePeMaskedPhonePattern = Regex("(?i)^\\s*\\+\\s*91.*$")
    private val avatarInitialsPattern = Regex("(?i)^[A-Z]{1,2}$")

    private val dateTimePatterns = listOf(
        DateTimePattern(
            Regex("(?i)(\\d{1,2}\\s+[A-Z]{3,9}\\s+\\d{4})[\\s,]*(?:at\\s+)?(\\d{1,2}:\\d{2}\\s*[AP]\\.?M\\.?)"),
            listOf("d MMM yyyy h:mm a", "d MMMM yyyy h:mm a"),
        ),
        DateTimePattern(
            Regex("(?i)([A-Z]{3,9}\\s+\\d{1,2},?\\s+\\d{4})[\\s,]*(?:at\\s+)?(\\d{1,2}:\\d{2}\\s*[AP]\\.?M\\.?)"),
            listOf("MMM d yyyy h:mm a", "MMMM d yyyy h:mm a"),
        ),
        DateTimePattern(
            Regex("(?i)(\\d{1,2}[/-]\\d{1,2}[/-]\\d{2,4})[\\s,]*(?:at\\s+)?(\\d{1,2}:\\d{2}\\s*[AP]\\.?M\\.?)"),
            listOf("d/M/yyyy h:mm a", "d/M/yy h:mm a"),
        ),
        DateTimePattern(
            Regex("(?i)(\\d{4}-\\d{2}-\\d{2})[\\s,]*(?:at\\s+)?(\\d{1,2}:\\d{2}\\s*[AP]\\.?M\\.?)"),
            listOf("yyyy-MM-dd h:mm a"),
        ),
        DateTimePattern(
            Regex("(?i)(\\d{1,2}:\\d{2}\\s*[AP]\\.?M\\.?)[\\s,]+(?:on\\s+)?(\\d{1,2}\\s+[A-Z]{3,9}\\s+\\d{4})"),
            listOf("d MMM yyyy h:mm a", "d MMMM yyyy h:mm a"),
            timeFirst = true,
        ),
    )

    fun parse(text: String): ParsedUpiTransaction {
        val receiptText = text.take(MAX_RECEIPT_TEXT_LENGTH)
        val source = when {
            phonePeReferenceLabelPattern.containsMatchIn(receiptText) || receiptText.contains("phonepe", ignoreCase = true) -> UpiSource.PHONEPE
            googleReferencePattern.containsMatchIn(receiptText) || receiptText.contains("google pay", ignoreCase = true) ||
                receiptText.contains("gpay", ignoreCase = true) -> UpiSource.GPAY
            else -> UpiSource.OTHER_UPI
        }
        val reference = when (source) {
            UpiSource.PHONEPE -> findPhonePeReference(receiptText)
            UpiSource.GPAY -> findGoogleReference(receiptText)
            UpiSource.OTHER_UPI -> null
        }
        val name = findPayee(receiptText, source)
        val status = findStatus(receiptText)
        val kind = findKind(receiptText, source)

        return ParsedUpiTransaction(
            source = source,
            status = status,
            kind = kind,
            amountPaise = findAmount(receiptText, name?.lineIndex, source),
            payee = name?.value,
            note = findNote(receiptText, source),
            timestampMillis = findTimestamp(receiptText),
            accountLastFourDigits = findAccountDigits(receiptText),
            reference = reference,
            transactionId = findPhonePeTransactionId(receiptText),
        )
    }

    private fun findStatus(text: String): UpiPaymentStatus {
        val normalized = text.lowercase(Locale.ROOT)
        return when {
            Regex("\\b(failed|failure|declined|cancelled)\\b").containsMatchIn(normalized) -> UpiPaymentStatus.FAILED
            Regex("\\b(pending|processing|in progress)\\b").containsMatchIn(normalized) -> UpiPaymentStatus.PENDING
            Regex("\\b(completed|successful|success|transaction successful|payment successful)\\b").containsMatchIn(normalized) ->
                UpiPaymentStatus.SUCCESS
            else -> UpiPaymentStatus.UNKNOWN
        }
    }

    private fun findPayee(text: String, source: UpiSource): PayeeMatch? {
        val lines = text.lines()
        if (source == UpiSource.PHONEPE) return findPhonePePayee(lines)

        lines.forEachIndexed { index, rawLine ->
            val line = rawLine.trim()
            val prefix = when {
                line.startsWith("Received from", ignoreCase = true) ->
                    Pair("Received from", TransactionKind.INCOME)
                line.startsWith("Paid to", ignoreCase = true) -> Pair("Paid to", TransactionKind.EXPENSE)
                line.startsWith("To", ignoreCase = true) && line.getOrNull(2).let { it == null || it.isWhitespace() || it == ':' } ->
                    Pair("To", TransactionKind.EXPENSE)
                line.startsWith("From", ignoreCase = true) && line.getOrNull(4).let { it == null || it.isWhitespace() || it == ':' } ->
                    Pair("From", TransactionKind.INCOME)
                else -> null
            } ?: return@forEachIndexed

            val remainder = line.substring(prefix.first.length).trim().trimStart(':', '-', '–')
            val inlineCandidate = remainder.substringBefore("₹").trim()
            val candidate = inlineCandidate.takeIf(::isPayeeCandidate)
                ?: lines.drop(index + 1)
                    .firstOrNull(::isPayeeCandidate)
                    ?.substringBefore("₹")
                    ?.trim()
                    .orEmpty()
            val cleanName = candidate
                .replace(Regex("\\s{2,}"), " ")
                .trim(' ', ':', '-', '–', '|')
                .takeIf { it.isNotBlank() && it.length <= 120 }
                ?: return@forEachIndexed
            return PayeeMatch(cleanName, prefix.second, index)
        }
        return null
    }

    private fun findKind(text: String, source: UpiSource): TransactionKind? {
        val lines = text.lines()
        if (source == UpiSource.PHONEPE) return findPhonePeDirection(lines)?.kind

        for (rawLine in lines) {
            val line = rawLine.trim()
            when {
                line.startsWith("Received from", ignoreCase = true) -> return TransactionKind.INCOME
                line.startsWith("Paid to", ignoreCase = true) -> return TransactionKind.EXPENSE
                line.startsWith("To", ignoreCase = true) &&
                    line.getOrNull(2).let { it == null || it.isWhitespace() || it == ':' } ->
                    return TransactionKind.EXPENSE
                line.startsWith("From", ignoreCase = true) &&
                    line.getOrNull(4).let { it == null || it.isWhitespace() || it == ':' } ->
                    return TransactionKind.INCOME
            }
        }
        return null
    }

    private fun findPhonePePayee(lines: List<String>): PayeeMatch? {
        val direction = findPhonePeDirection(lines) ?: return null
        val labelLine = lines[direction.lineIndex].trim()
        val inlinePayee = labelLine.substring(direction.label.length)
            .trim()
            .trimStart(':', '-', '–')
            .substringBefore("₹")
            .trim()
        if (isPhonePePayeeCandidate(inlinePayee)) {
            return PayeeMatch(inlinePayee, direction.kind, direction.lineIndex)
        }

        val boundaryIndex = lines.indexOfFirstFrom(direction.lineIndex + 1) { line ->
            isPhonePePartyBoundary(line)
        }.let { if (it < 0) lines.size else it }
        val candidates = (direction.lineIndex + 1 until boundaryIndex).mapNotNull { index ->
            val candidate = lines[index].substringBefore("₹").trim()
            candidate.takeIf(::isPhonePePayeeCandidate)?.let { index to it }
        }
        if (candidates.isEmpty()) return null

        val bankingNameIndex = lines.indexOfFirstFrom(direction.lineIndex + 1) {
            it.startsWith("Banking Name", ignoreCase = true)
        }
        val messageIndex = lines.indexOfFirstFrom(direction.lineIndex + 1) {
            it.equals("Message", ignoreCase = true)
        }
        val firstAndSecondAreNameContinuation = candidates.size > 1 &&
            isPayeeContinuation(candidates[0].second, candidates[1].second)
        val selected = if (
            bankingNameIndex >= 0 && messageIndex > bankingNameIndex && candidates.size > 1 &&
            !firstAndSecondAreNameContinuation
        ) {
            candidates.last()
        } else {
            candidates.first()
        }
        val nextLine = lines.getOrNull(selected.first + 1)?.trim().orEmpty()
        val value = if (selected.first + 1 < boundaryIndex && isPayeeContinuation(selected.second, nextLine)) {
            "${selected.second} $nextLine"
        } else {
            selected.second
        }.replace(Regex("\\s{2,}"), " ").trim()
        return PayeeMatch(value, direction.kind, selected.first)
    }

    private fun findPhonePeDirection(lines: List<String>): PhonePeDirection? {
        lines.forEachIndexed { index, rawLine ->
            val line = rawLine.trim()
            when {
                line.startsWith("Received from", ignoreCase = true) ->
                    return PhonePeDirection(index, "Received from", TransactionKind.INCOME)
                line.startsWith("Paid to", ignoreCase = true) ->
                    return PhonePeDirection(index, "Paid to", TransactionKind.EXPENSE)
                line.startsWith("From", ignoreCase = true) &&
                    line.getOrNull(4).let { it == null || it.isWhitespace() || it == ':' } ->
                    return PhonePeDirection(index, "From", TransactionKind.INCOME)
            }
        }
        return null
    }

    private fun isPhonePePayeeCandidate(line: String): Boolean =
        isPayeeCandidate(line) &&
            !phonePeMaskedPhonePattern.matches(line) &&
            !phonePeAccountPattern.containsMatchIn(line) &&
            !line.contains('@') &&
            findTimestampIn(line) == null &&
            findStatus(line) == UpiPaymentStatus.UNKNOWN &&
            !line.startsWith("Banking Name", ignoreCase = true)

    private fun isPhonePePartyBoundary(line: String): Boolean {
        val normalized = line.trim().lowercase(Locale.ROOT)
        return normalized.startsWith("banking name") ||
            normalized == "payment details" ||
            normalized.startsWith("phonepe transaction id") ||
            normalized.startsWith("credited to") ||
            normalized.startsWith("debited from") ||
            normalized.startsWith("transfer details") ||
            normalized.startsWith("e transfer details") ||
            normalized.startsWith("powered by")
    }

    private fun isPayeeContinuation(first: String, next: String): Boolean {
        if (first.isBlank() || next.isBlank() || avatarInitialsPattern.matches(next)) return false
        val finalWord = first.substringAfterLast(' ', "").uppercase(Locale.ROOT)
        val continuationWord = setOf("AND", "OR", "OF", "FOR", "TO", "THE", "FROM")
        return finalWord in continuationWord && next.none { it == '@' }
    }

    private fun findAmount(text: String, payeeLineIndex: Int?, source: UpiSource): Long? {
        val lines = text.lines()
        if (source == UpiSource.PHONEPE) {
            findPhonePeHeaderAmount(lines)?.let { return it }
            findPhonePeAccountAmount(lines)?.let { return it }
            findPhonePeFooterAmount(lines)?.let { return it }
        }
        if (source == UpiSource.GPAY) {
            findGooglePayAmount(lines)?.let { return it }
        }
        if (source == UpiSource.PHONEPE && payeeLineIndex != null) {
            currencyPattern.find(lines[payeeLineIndex])?.let { return it.groupValues[1].toPaiseOrNull() }
            lines.drop(payeeLineIndex + 1).firstNotNullOfOrNull { line ->
                currencyPattern.find(line)?.groupValues?.get(1)?.toPaiseOrNull()
            }?.let { return it }
        }
        return currencyPattern.find(text)?.groupValues?.get(1)?.toPaiseOrNull()
    }

    private fun findPhonePeHeaderAmount(lines: List<String>): Long? {
        val direction = findPhonePeDirection(lines) ?: return null
        val endIndex = lines.indexOfFirstFrom(direction.lineIndex + 1, ::isPhonePePartyBoundary)
            .let { if (it < 0) lines.size else it }
        return (direction.lineIndex until endIndex).firstNotNullOfOrNull { index ->
            if (phonePeMaskedPhonePattern.matches(lines[index])) null else amountFromCurrencyLine(lines[index])
        }
    }

    private fun findPhonePeAccountAmount(lines: List<String>): Long? {
        val labelIndex = lines.indexOfFirst { line ->
            line.trim().startsWith("Credited to", ignoreCase = true) ||
                line.trim().startsWith("Debited from", ignoreCase = true)
        }
        if (labelIndex < 0) return null

        val accountIndex = (labelIndex until minOf(labelIndex + 3, lines.size))
            .firstOrNull { phonePeAccountPattern.containsMatchIn(lines[it]) }
            ?: labelIndex
        val boundaryIndex = lines.indexOfFirstFrom(labelIndex + 1) { line ->
            val normalized = line.lowercase(Locale.ROOT)
            normalized.startsWith("upi ref") ||
                normalized.startsWith("utr") ||
                normalized.startsWith("phonepe transaction id") ||
                normalized.startsWith("powered by")
        }.let { if (it < 0) lines.size else it }
        val endIndex = minOf(boundaryIndex, labelIndex + 4)

        for (index in labelIndex until endIndex) {
            amountFromCurrencyLine(lines[index])?.let { return it }
            if (accountIndex >= 0 && kotlin.math.abs(index - accountIndex) <= 1) {
                bareAmountPattern.matchEntire(lines[index].trim())
                    ?.groupValues
                    ?.get(1)
                    ?.takeIf { it.replace(",", "").length <= MAX_BARE_FOOTER_AMOUNT_DIGITS }
                    ?.toPaiseOrNull()
                    ?.let { return it }
            }
        }
        return null
    }

    private fun amountFromCurrencyLine(line: String): Long? =
        currencyPattern.find(line)?.groupValues?.get(1)?.toPaiseOrNull()

    private fun findPhonePeFooterAmount(lines: List<String>): Long? {
        val poweredByIndex = lines.indexOfFirst { it.contains("powered by", ignoreCase = true) }
        if (poweredByIndex < 0) return null

        val bankIndex = lines.indices.firstOrNull { index ->
            index > poweredByIndex && (Regex("(?i)\\bbank\\b").containsMatchIn(lines[index]) ||
                lines[index].trim().startsWith("LPI", ignoreCase = true))
        } ?: return null

        val footerLines = lines.drop(bankIndex + 1).dropLastWhile(String::isBlank)
        val searchableLines = if (
            footerLines.size >= 2 &&
            footerLines.takeLast(2)[0].trim() == "720" &&
            footerLines.takeLast(2)[1].trim() == "20"
        ) {
            footerLines.dropLast(2)
        } else {
            footerLines
        }

        val candidates = searchableLines.mapNotNull { line ->
            bareAmountPattern.matchEntire(line.trim())?.groupValues?.get(1)
                ?.takeIf { it.replace(",", "").length <= MAX_BARE_FOOTER_AMOUNT_DIGITS }
        }

        candidates.forEachIndexed { longIndex, longCandidate ->
            candidates.drop(longIndex + 1).forEach { shortCandidate ->
                val longDigits = longCandidate.replace(",", "")
                val shortDigits = shortCandidate.replace(",", "")
                if (longDigits.length == shortDigits.length + 1 && longDigits.drop(1) == shortDigits) {
                    return shortCandidate.toPaiseOrNull()
                }
            }
        }

        return candidates.firstNotNullOfOrNull { it.toPaiseOrNull() }
            ?: searchableLines.firstNotNullOfOrNull(::amountFromLine)
    }

    private fun findGooglePayAmount(lines: List<String>): Long? {
        val phoneIndex = lines.indexOfFirst { googlePhoneLinePattern.containsMatchIn(it) }
        if (phoneIndex < 0) return null
        val endIndex = lines.indexOfFirstFrom(phoneIndex + 1) { line ->
            line.equals("pay again", ignoreCase = true) ||
                line.equals("completed", ignoreCase = true) ||
                line.equals("pending", ignoreCase = true) ||
                line.equals("failed", ignoreCase = true) ||
                line.startsWith("upi reference", ignoreCase = true) ||
                Regex("(?i)\\b\\d{1,2}\\s+[A-Z]{3,9}\\s+\\d{4}").containsMatchIn(line)
        }.let { if (it < 0) lines.size else it }
        return lines.subList(phoneIndex + 1, endIndex)
            .firstNotNullOfOrNull(::amountFromLine)
    }

    private fun amountFromLine(line: String): Long? =
        currencyPattern.find(line)?.groupValues?.get(1)?.toPaiseOrNull()
            ?: bareAmountPattern.matchEntire(line)?.groupValues?.get(1)?.toPaiseOrNull()

    private inline fun List<String>.indexOfFirstFrom(startIndex: Int, predicate: (String) -> Boolean): Int {
        for (index in startIndex until size) {
            if (predicate(this[index].trim())) return index
        }
        return -1
    }

    private fun isPayeeCandidate(rawLine: String): Boolean {
        val line = rawLine.trim()
        val normalized = line.lowercase(Locale.ROOT)
        if (line.isEmpty() || line.startsWith("₹")) return false
        if (googlePhoneLinePattern.containsMatchIn(line) || bareAmountPattern.matches(line)) return false
        if (Regex("(?i)(?:[A-Z]{1,2}|[A-Z]\\.\\s*[A-Z]?\\.?)").matches(line)) return false
        if (normalized in NON_PAYEE_LABELS) return false
        return !normalized.startsWith("upi reference") &&
            !normalized.startsWith("phonepe transaction id") &&
            !normalized.startsWith("google transaction id") &&
            !normalized.startsWith("utr:") &&
            !normalized.startsWith("debited from") &&
            !normalized.startsWith("credited to") &&
            !normalized.startsWith("e transfer details") &&
            !normalized.startsWith("powered by") &&
            !normalized.startsWith("bank of")
    }

    private fun findNote(text: String, source: UpiSource): String? {
        val lines = text.lines()
        if (source == UpiSource.PHONEPE) return findPhonePeNote(lines)?.take(MAX_NOTE_LENGTH)

        if (source == UpiSource.GPAY) {
            val payAgainIndex = lines.indexOfFirst { it.trim().equals("pay again", ignoreCase = true) }
            if (payAgainIndex < 0) return null

            val note = lines.take(payAgainIndex).asReversed()
                .map(String::trim)
                .firstOrNull { candidate ->
                    candidate.isNotBlank() &&
                        !bareAmountPattern.matches(candidate) &&
                        !avatarInitialsPattern.matches(candidate) &&
                        isNoteCandidate(candidate)
                }
            return note?.take(MAX_NOTE_LENGTH)
        }

        val labeledMatch = labeledNotePattern.find(text)
        if (labeledMatch != null) {
            val inlineNote = labeledMatch.groupValues[1].trim()
            if (inlineNote.isNotEmpty()) return inlineNote.take(MAX_NOTE_LENGTH)

            val lines = text.lines()
            val labelIndex = lines.indexOfFirst { noteLabelLinePattern.matches(it.trim()) }
            return lines.drop(labelIndex + 1)
                .firstOrNull { it.isNotBlank() && isNoteCandidate(it.trim()) }
                ?.trim()
                ?.take(MAX_NOTE_LENGTH)
        }

        if (source != UpiSource.GPAY) return null
        val amountMatch = currencyPattern.find(text) ?: return null
        val amountLineIndex = text.take(amountMatch.range.first).count { it == '\n' }
        val amountLine = text.lines().getOrNull(amountLineIndex).orEmpty()
        if (Regex("(?i)\\b(?:to|from|paid to)\\b").containsMatchIn(amountLine)) return null

        for (line in text.lines().drop(amountLineIndex + 1)) {
            val candidate = line.trim()
            if (candidate.isEmpty()) continue
            if (!isNoteCandidate(candidate)) return null
            return candidate.take(MAX_NOTE_LENGTH)
        }
        return null
    }

    private fun findPhonePeNote(lines: List<String>): String? {
        val messageIndex = lines.indexOfFirst { it.trim().equals("Message", ignoreCase = true) }
        if (messageIndex < 0) return null
        val payee = findPhonePePayee(lines)?.value

        for (index in messageIndex + 1 until lines.size) {
            val line = lines[index].trim()
            if (isPhonePeNoteBoundary(line)) break
            val isPayeeLine = payee?.let {
                line.equals(it, ignoreCase = true) || it.startsWith("$line ", ignoreCase = true)
            } == true
            if (!isPayeeLine && isPhonePeNoteValue(line)) return line
        }

        val direction = findPhonePeDirection(lines) ?: return null
        val payeeMatch = findPhonePePayee(lines) ?: return null
        val bankingNameIndex = lines.indexOfFirstFrom(direction.lineIndex + 1) {
            it.startsWith("Banking Name", ignoreCase = true)
        }
        if (bankingNameIndex < 0 || messageIndex < bankingNameIndex) return null

        return (direction.lineIndex + 1 until payeeMatch.lineIndex)
            .firstNotNullOfOrNull { index ->
                lines[index].trim().takeIf(::isPhonePeNoteValue)
            }
    }

    private fun isPhonePeNoteBoundary(line: String): Boolean {
        val normalized = line.lowercase(Locale.ROOT)
        return normalized.startsWith("phonepe transaction id") ||
            normalized.startsWith("credited to") ||
            normalized.startsWith("debited from") ||
            normalized.startsWith("upi ref") ||
            normalized.startsWith("utr") ||
            normalized.startsWith("powered by")
    }

    private fun isPhonePeNoteValue(line: String): Boolean =
        line.isNotBlank() &&
            !line.contains('@') &&
            !phonePeMaskedPhonePattern.matches(line) &&
            !phonePeAccountPattern.containsMatchIn(line) &&
            !avatarInitialsPattern.matches(line) &&
            !noteLabelLinePattern.matches(line) &&
            !bareAmountPattern.matches(line) &&
            amountFromCurrencyLine(line) == null &&
            findTimestampIn(line) == null &&
            findStatus(line) == UpiPaymentStatus.UNKNOWN &&
            !line.startsWith("Banking Name", ignoreCase = true) &&
            isNoteCandidate(line)

    private fun isNoteCandidate(line: String): Boolean {
        val normalized = line.lowercase(Locale.ROOT)
        return normalized !in NOTE_BOUNDARY_LABELS &&
            !normalized.startsWith("e transfer details") &&
            !normalized.startsWith("transfer details") &&
            !normalized.startsWith("phonepe transaction id") &&
            !normalized.startsWith("upi reference") &&
            !normalized.startsWith("bank of")
    }

    private fun findPhonePeReference(text: String): String? {
        val lines = text.lines()
        lines.forEachIndexed { index, rawLine ->
            val labelMatch = phonePeReferenceLabelPattern.matchEntire(rawLine) ?: return@forEachIndexed
            val inlineValue = labelMatch.groupValues[1].trim()
            val candidate = inlineValue.ifBlank {
                lines.drop(index + 1).firstOrNull(String::isNotBlank)?.trim().orEmpty()
            }
            val reference = phonePeReferenceValuePattern.matchEntire(candidate)?.groupValues?.get(1)
            if (reference != null) return reference
        }
        return null
    }

    private fun findGoogleReference(text: String): String? {
        val lines = text.lines()
        lines.forEachIndexed { index, rawLine ->
            val line = rawLine.trim()
            val labelMatch = googleReferenceLabelPattern.matchEntire(line) ?: return@forEachIndexed
            val inlineValue = labelMatch.groupValues[1].trim()
            val candidate = inlineValue.ifBlank {
                lines.drop(index + 1).firstOrNull(String::isNotBlank)?.trim().orEmpty()
            }
            googleReferenceValuePattern.matchEntire(candidate)?.groupValues?.get(1)?.let { return it }
        }

        val partyIndex = lines.indexOfFirst { line ->
            val normalized = line.trim()
            normalized.startsWith("To", ignoreCase = true) || normalized.startsWith("From", ignoreCase = true)
        }
        val bankIndex = lines.indexOfFirst { it.trim().startsWith("Bank of", ignoreCase = true) }
        val endIndex = listOf(partyIndex, bankIndex)
            .filter { it >= 0 }
            .minOrNull()
            ?: lines.size
        val phoneIndex = lines.indexOfFirst { googlePhoneLinePattern.containsMatchIn(it) }

        return lines.take(endIndex).withIndex().firstNotNullOfOrNull { (index, rawLine) ->
            val line = rawLine.trim()
            val isAmount = currencyPattern.containsMatchIn(line) ||
                (bareAmountPattern.matches(line) && line.count(Char::isDigit) < MIN_REFERENCE_LENGTH)
            if (googlePhoneLinePattern.containsMatchIn(line) || (phoneIndex >= 0 && index >= phoneIndex) || isAmount) {
                null
            } else {
                googleReferenceValuePattern.matchEntire(line)?.groupValues?.get(1)
            }
        }
    }

    private fun findPhonePeTransactionId(text: String): String? {
        val lines = text.lines()
        val labelIndex = lines.indexOfFirst { it.trim().startsWith("PhonePe Transaction ID", ignoreCase = true) }
        if (labelIndex < 0) return null
        val labelLine = lines[labelIndex].trim()
        val inlineValue = labelLine.substringAfter("PhonePe Transaction ID", "")
            .trim().trimStart(':', '-', '–')
        return inlineValue.takeIf(String::isNotBlank)
            ?: lines.drop(labelIndex + 1)
                .firstOrNull { it.isNotBlank() && !isReceiptLabel(it.trim()) }
                ?.trim()
                ?.takeIf { it.length <= 120 }
    }

    private fun isReceiptLabel(line: String): Boolean {
        val normalized = line.lowercase(Locale.ROOT)
        return normalized.startsWith("debited from") ||
            normalized.startsWith("credited to") ||
            normalized.startsWith("utr") ||
            normalized.startsWith("phonepe transaction id") ||
            normalized.startsWith("message") ||
            normalized.startsWith("powered by")
    }

    private fun String.toPaiseOrNull(): Long? = try {
        BigDecimal(replace(",", ""))
            .movePointRight(2)
            .toBigIntegerExact()
            .longValueExact()
            .takeIf { it > 0L }
    } catch (_: NumberFormatException) {
        null
    } catch (_: ArithmeticException) {
        null
    }

    private fun findTimestamp(text: String): Long? {
        val headerText = text.lineSequence().take(8).joinToString(" ")
        findTimestampIn(headerText)?.let { return it }
        for (line in text.lineSequence()) {
            findTimestampIn(line)?.let { return it }
        }
        return findTimestampIn(text)
    }

    private fun findTimestampIn(text: String): Long? {
        for (pattern in dateTimePatterns) {
            val match = pattern.regex.find(text) ?: continue
            val dateText = match.groupValues[if (pattern.timeFirst) 2 else 1]
            val timeText = match.groupValues[if (pattern.timeFirst) 1 else 2]
            val dateTimeText = "$dateText $timeText"
                .replace(Regex("(?i)\\b(a|p)\\.?m\\.?")) { result ->
                    if (result.value.startsWith("a", ignoreCase = true)) "AM" else "PM"
                }
            for (format in pattern.formats) {
                val parser = SimpleDateFormat(format, Locale.ENGLISH).apply { isLenient = false }
                val position = ParsePosition(0)
                val date: Date? = parser.parse(dateTimeText, position)
                if (date != null && position.index == dateTimeText.length) return date.time
            }
        }
        return null
    }

    private fun findAccountDigits(text: String): String? {
        phonePeAccountPattern.find(text)?.let { return it.groupValues[1].takeLast(4) }
        googleBankAccountPattern.find(text)?.let { return it.groupValues[1].takeLast(4) }
        return bankAccountPattern.find(text)?.groupValues?.get(1)?.takeLast(4)
    }

    private data class PayeeMatch(val value: String, val kind: TransactionKind, val lineIndex: Int)

    private data class PhonePeDirection(
        val lineIndex: Int,
        val label: String,
        val kind: TransactionKind,
    )

    private data class DateTimePattern(
        val regex: Regex,
        val formats: List<String>,
        val timeFirst: Boolean = false,
    )

    private val NON_PAYEE_LABELS = setOf(
        "completed",
        "successful",
        "transaction successful",
        "payment successful",
        "failed",
        "payment failed",
        "pending",
        "processing",
        "transfer details",
        "message",
        "payment details",
        "note",
        "description",
        "pay again",
        "e transfer details",
        "transfer details",
    )
    private val NOTE_BOUNDARY_LABELS = setOf(
        "pay again",
        "completed",
        "successful",
        "transaction successful",
        "payment successful",
        "failed",
        "payment failed",
        "pending",
        "processing",
        "payment details",
    )
    private const val MAX_NOTE_LENGTH = 500
    private const val MAX_RECEIPT_TEXT_LENGTH = 20_000
    private const val MIN_REFERENCE_LENGTH = 12
    private const val MAX_BARE_FOOTER_AMOUNT_DIGITS = 8

}