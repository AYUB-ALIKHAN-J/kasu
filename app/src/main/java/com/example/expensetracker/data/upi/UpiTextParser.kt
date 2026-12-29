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
)

/** Parses receipt text only; it deliberately has no Android or ML Kit dependencies. */
object UpiTextParser {
    private val currencyPattern = Regex("₹\\s*([0-9][0-9,]*(?:\\.[0-9]+)?)")
    private val googleReferencePattern = Regex(
        "(?is)UPI\\s+reference\\s+number\\s*:?\\s*(?:\\r?\\n\\s*)?(\\d{6,64})\\b",
    )
    private val phonePeReferencePattern = Regex("(?i)\\bUTR\\s*:\\s*(\\d{12})\\b")
    private val labeledNotePattern = Regex("(?im)^\\s*(?:note|message|description)\\s*:?\\s*(.*?)\\s*$")
    private val noteLabelLinePattern = Regex("(?i)^(?:note|message|description)\\s*:?$")
    private val phonePeAccountPattern = Regex("(?i)\\bXX\\s*(\\d{4})\\b")
    private val bankAccountPattern = Regex("(?im)^.*\\bBANK\\b.*?(\\d{4})\\s*$")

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
            listOf("h:mm a d MMM yyyy", "h:mm a d MMMM yyyy"),
            timeFirst = true,
        ),
    )

    fun parse(text: String): ParsedUpiTransaction {
        val receiptText = text.take(MAX_RECEIPT_TEXT_LENGTH)
        val reference = phonePeReferencePattern.find(receiptText)?.groupValues?.get(1)
            ?: googleReferencePattern.find(receiptText)?.groupValues?.get(1)
        val source = when {
            phonePeReferencePattern.containsMatchIn(receiptText) || receiptText.contains("phonepe", ignoreCase = true) -> UpiSource.PHONEPE
            googleReferencePattern.containsMatchIn(receiptText) || receiptText.contains("google pay", ignoreCase = true) ||
                receiptText.contains("gpay", ignoreCase = true) -> UpiSource.GPAY
            else -> UpiSource.OTHER_UPI
        }
        val name = findPayee(receiptText)
        val status = findStatus(receiptText)

        return ParsedUpiTransaction(
            source = source,
            status = status,
            kind = name?.kind,
            amountPaise = findAmount(receiptText, name?.lineIndex, source),
            payee = name?.value,
            note = findNote(receiptText, source),
            timestampMillis = findTimestamp(receiptText),
            accountLastFourDigits = findAccountDigits(receiptText),
            reference = reference,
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

    private fun findPayee(text: String): PayeeMatch? {
        val lines = text.lines()
        lines.forEachIndexed { index, rawLine ->
            val line = rawLine.trim()
            val prefix = when {
                line.startsWith("Paid to", ignoreCase = true) -> Pair("Paid to", TransactionKind.EXPENSE)
                line.startsWith("To", ignoreCase = true) && line.getOrNull(2).let { it == null || it.isWhitespace() || it == ':' } ->
                    Pair("To", TransactionKind.EXPENSE)
                line.startsWith("From", ignoreCase = true) && line.getOrNull(4).let { it == null || it.isWhitespace() || it == ':' } ->
                    Pair("From", TransactionKind.INCOME)
                else -> null
            } ?: return@forEachIndexed

            val remainder = line.substring(prefix.first.length).trim().trimStart(':', '-', '–')
            val candidate = remainder.substringBefore("₹").trim()
                .ifEmpty {
                    lines.drop(index + 1)
                        .firstOrNull(::isPayeeCandidate)
                        ?.substringBefore("₹")
                        ?.trim()
                        .orEmpty()
                }
            val cleanName = candidate
                .replace(Regex("\\s{2,}"), " ")
                .trim(' ', ':', '-', '–', '|')
                .takeIf { it.isNotBlank() && it.length <= 120 }
                ?: return@forEachIndexed
            return PayeeMatch(cleanName, prefix.second, index)
        }
        return null
    }

    private fun findAmount(text: String, payeeLineIndex: Int?, source: UpiSource): Long? {
        val lines = text.lines()
        if (source == UpiSource.PHONEPE && payeeLineIndex != null) {
            currencyPattern.find(lines[payeeLineIndex])?.let { return it.groupValues[1].toPaiseOrNull() }
            lines.drop(payeeLineIndex + 1).firstNotNullOfOrNull { line ->
                currencyPattern.find(line)?.groupValues?.get(1)?.toPaiseOrNull()
            }?.let { return it }
        }
        return currencyPattern.find(text)?.groupValues?.get(1)?.toPaiseOrNull()
    }

    private fun isPayeeCandidate(rawLine: String): Boolean {
        val line = rawLine.trim()
        val normalized = line.lowercase(Locale.ROOT)
        if (line.isEmpty() || line.startsWith("₹")) return false
        if (normalized in NON_PAYEE_LABELS) return false
        return !normalized.startsWith("upi reference") &&
            !normalized.startsWith("phonepe transaction id") &&
            !normalized.startsWith("google transaction id") &&
            !normalized.startsWith("utr:") &&
            !normalized.startsWith("debited from") &&
            !normalized.startsWith("credited to")
    }

    private fun findNote(text: String, source: UpiSource): String? {
        val labeledMatch = labeledNotePattern.find(text)
        if (labeledMatch != null) {
            val inlineNote = labeledMatch.groupValues[1].trim()
            if (inlineNote.isNotEmpty()) return inlineNote.take(MAX_NOTE_LENGTH)

            val lines = text.lines()
            val labelIndex = lines.indexOfFirst { noteLabelLinePattern.matches(it.trim()) }
            return lines.drop(labelIndex + 1)
                .firstOrNull(String::isNotBlank)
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
            if (candidate.lowercase(Locale.ROOT) in NOTE_BOUNDARY_LABELS) return null
            return candidate.take(MAX_NOTE_LENGTH)
        }
        return null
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
        for (pattern in dateTimePatterns) {
            val match = pattern.regex.find(text) ?: continue
            val dateTimeText = "${match.groupValues[1]} ${match.groupValues[2]}"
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
        phonePeAccountPattern.find(text)?.let { return it.groupValues[1] }
        return bankAccountPattern.find(text)?.groupValues?.get(1)
    }

    private data class PayeeMatch(val value: String, val kind: TransactionKind, val lineIndex: Int)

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
        "note",
        "description",
        "pay again",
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
    )
    private const val MAX_NOTE_LENGTH = 500
    private const val MAX_RECEIPT_TEXT_LENGTH = 20_000
}