package com.example.expensetracker

import com.example.expensetracker.data.upi.OcrLine
import com.example.expensetracker.data.upi.OcrPage
import com.example.expensetracker.data.upi.PaymentLedgerGuard
import com.example.expensetracker.data.upi.ReceiptData
import com.example.expensetracker.data.upi.ReceiptParser
import com.example.expensetracker.data.upi.ReceiptDisposition
import com.example.expensetracker.data.upi.ReceiptStorageRules
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import java.io.File
import kotlin.math.roundToInt

class ReceiptParserReplayTest {
    private val referenceDirectory = File("../reference/receipt-parser")
    private val contractFields = listOf(
        "app", "kind", "direction", "amount", "party", "banking_name", "counterparty_bank",
        "account", "note", "datetime", "phonepe_tx_id", "gpay_tx_id", "raw_gpay_tx_id",
        "utr", "dedup_key", "needs_review", "review_reasons",
    )

    @Test
    fun v6SmallOnnxReplayMatchesEveryParserContractField() {
        val expected = readJsonLines(File(referenceDirectory, "py_v6_small_onnx.jsonl"))
        val lineRows = readJsonLines(File(referenceDirectory, "onnx_v6_small_lines.jsonl"))
            .associateBy { File(it.getValue("_file").asString()).name }
        val differences = mutableListOf<String>()

        expected.forEach { golden ->
            val fileName = File(golden.getValue("_file").asString()).name
            val lineRow = lineRows[fileName]
            if (lineRow == null) {
                differences += "$fileName:lines_missing"
                return@forEach
            }
            val rawLines = lineRow.getValue("_lines").asList().map { it.asObject() }
            val page = pageFrom(rawLines)
            val actual = ReceiptParser.parse(page)
            val actualFields = actual.toContractMap()
            contractFields.forEach { field ->
                val expectedValue = golden[field]
                val actualValue = actualFields[field]
                if (field == "datetime") {
                    if (ReceiptParser.normalizedDatetimeForComparison(expectedValue as? String) !=
                        ReceiptParser.normalizedDatetimeForComparison(actualValue as? String)
                    ) differences += "$fileName:$field"
                } else if (field == "review_reasons") {
                    val expectedReasons = (expectedValue as? List<*>)
                        ?.map { it.toString() }
                        ?.toMutableSet()
                        ?: mutableSetOf()
                    if (golden["app"] == "phonepe") {
                        val utr = golden["utr"] as? String
                        if (utr?.matches(Regex("^\\d{12}$")) != true) expectedReasons += "missing_utr"
                        if ((golden["party"] as? String).isNullOrBlank()) expectedReasons += "missing_party"
                        if ((golden["account"] as? String).isNullOrBlank()) expectedReasons += "missing_account"
                    }
                    val actualReasons = (actualValue as? List<*>)?.map { it.toString() }?.sorted() ?: emptyList()
                    if (expectedReasons != actualReasons.toSet()) differences += "$fileName:$field"
                } else if (normalizeNumber(expectedValue) != normalizeNumber(actualValue)) {
                    differences += "$fileName:$field"
                }
            }
            val storage = PaymentLedgerGuard.apply(actual, accountMatched = true)
            if (storage.needsReview != actual.needsReview || storage.dedupKey != actual.dedupKey) {
                differences += "$fileName:storage_decision"
            }
            val expectedDisposition = if (golden["needs_review"] == true || golden["dedup_key"] == null) {
                ReceiptDisposition.REVIEW
            } else {
                ReceiptDisposition.SAVE
            }
            if (ReceiptStorageRules.disposition(storage) != expectedDisposition) {
                differences += "$fileName:storage_route"
            }
        }
        assertTrue(differences.isEmpty(), differences.distinct().sorted().joinToString("\n"))
    }

    @Test
    fun paddleAndLegacyOnnxFilesDoNotContainParserInputLines() {
        listOf("py_paddle.jsonl", "py_onnx.jsonl").forEach { name ->
            val rows = readJsonLines(File(referenceDirectory, name))
            assertTrue(rows.isNotEmpty(), "$name is empty")
            assertTrue(rows.none { "_lines" in it }, "$name unexpectedly has replay input lines")
        }
    }

    @Test
    fun amountMisreadAgainstAccountRowIsRoutedToReview() {
        val page = OcrPage(
            width = 1080,
            height = 1600,
            lines = listOf(
                line("Transaction Successful", 0.1f, 0.02f),
                line("06:43 pm on 31 Dec 2026", 0.1f, 0.06f),
                line("Received from", 0.05f, 0.14f),
                line("₹31", 0.89f, 0.21f),
                line("Ammi", 0.19f, 0.21f),
                line("Banking Name", 0.05f, 0.34f),
                line("FAKE BANK", 0.34f, 0.34f),
                line("PhonePe Transaction ID", 0.05f, 0.58f),
                line("TFAKE0000000000000001", 0.05f, 0.62f),
                line("Credited to", 0.05f, 0.68f),
                line("XX0001 ₹1", 0.19f, 0.72f),
                line("UPI Ref No: 123456789012", 0.19f, 0.79f),
            ),
        )
        val parsed = ReceiptParser.parse(page)
        val guarded = PaymentLedgerGuard.apply(parsed)
        assertEquals(31.0, guarded.amount)
        assertTrue(guarded.needsReview)
        assertTrue("account_row_amount_mismatch" in guarded.reviewReasons)
    }

    @Test
    fun phonePeMissingUtrPartyAndAccountHaveSpecificReviewReasons() {
        val page = OcrPage(
            width = 1080,
            height = 1600,
            lines = listOf(
                line("PhonePe Transaction ID", 0.05f, 0.02f),
                line("T1234567890123456", 0.05f, 0.04f),
                line("09:30 am on 31 Dec 2026", 0.05f, 0.06f),
                line("Paid to", 0.05f, 0.14f),
                line("₹25", 0.89f, 0.21f),
            ),
        )

        val parsed = ReceiptParser.parse(page)

        assertTrue(parsed.needsReview)
        assertTrue(setOf("missing_utr", "missing_party", "missing_account").all(parsed.reviewReasons::contains))
    }

    @Test
    fun gpayIdContainingZeroAndLowercaseLIsNotFlaggedForThoseCharacters() {
        val page = OcrPage(
            width = 1080,
            height = 1600,
            lines = listOf(
                line("To Example Store", 0.3f, 0.16f),
                line("₹25", 0.3f, 0.23f, heightNorm = 0.06f),
                line("Completed", 0.4f, 0.40f),
                line("31 Dec 2026, 6:43 pm", 0.3f, 0.45f),
                line("Bank of Baroda 8107", 0.2f, 0.55f),
                line("UPI reference number", 0.09f, 0.62f),
                line("123456789012", 0.09f, 0.65f),
                line("To: EXAMPLE STORE", 0.09f, 0.71f),
                line("Google transaction ID", 0.09f, 0.78f),
                line("CICAg0lCAgAA12345", 0.09f, 0.81f),
            ),
        )
        val parsed = ReceiptParser.parse(page)
        assertEquals("CICAg0lCAgAA12345", parsed.gpayTxId)
        assertFalse("gpay_tx_id_ambiguous" in parsed.reviewReasons)
    }

    @Test
    fun comparisonTimestampNormalizationOnlyChangesAmPmSpacing() {
        assertEquals(
            ReceiptParser.normalizedDatetimeForComparison("27 Dec 2026, 6:45pm"),
            ReceiptParser.normalizedDatetimeForComparison("27 Dec 2026, 6:45 pm"),
        )
    }

    private fun pageFrom(rawLines: List<Map<String, Any?>>): OcrPage {
        val width = inferDimension(rawLines, "x", "x_norm")
        val height = inferDimension(rawLines, "y", "y_norm")
        val lines = rawLines.map { raw ->
            OcrLine(
                text = raw.getValue("text").asString(),
                conf = raw.getValue("conf").asNumber().toFloat(),
                xNorm = raw.getValue("x_norm").asNumber().toFloat(),
                yNorm = raw.getValue("y_norm").asNumber().toFloat(),
                hNorm = raw.getValue("h_norm").asNumber().toFloat(),
            )
        }
        return OcrPage(width, height, lines)
    }

    private fun inferDimension(lines: List<Map<String, Any?>>, pixelsKey: String, normKey: String): Int {
        val estimates = lines.mapNotNull { line ->
            val pixels = line[pixelsKey]?.asNumber() ?: return@mapNotNull null
            val normalized = line[normKey]?.asNumber()?.takeIf { it > 0.0 } ?: return@mapNotNull null
            (pixels / normalized).roundToInt()
        }
        assertTrue(estimates.isNotEmpty())
        return estimates.sorted()[estimates.size / 2]
    }

    private fun line(text: String, x: Float, y: Float, heightNorm: Float = 0.025f) = OcrLine(
        text = text,
        conf = 0.99f,
        xNorm = x,
        yNorm = y,
        hNorm = heightNorm,
    )

    private fun ReceiptData.toContractMap(): Map<String, Any?> = mapOf(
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

    private fun normalizeNumber(value: Any?): Any? = when (value) {
        is Number -> value.toDouble()
        is List<*> -> value.map(::normalizeNumber)
        is Map<*, *> -> value.entries.associate { (key, child) -> key.toString() to normalizeNumber(child) }
        else -> value
    }

    private fun readJsonLines(file: File): List<Map<String, Any?>> {
        assertTrue(file.isFile, "required reference input missing: ${file.name}")
        return file.readLines().filter(String::isNotBlank).map { JsonReader(it).read().asObject() }
    }

    private fun Any?.asObject(): Map<String, Any?> = this as? Map<String, Any?> ?: error("expected JSON object")
    private fun Any?.asList(): List<Any?> = this as? List<Any?> ?: error("expected JSON array")
    private fun Any?.asString(): String = this as? String ?: error("expected JSON string")
    private fun Any?.asNumber(): Double = (this as? Number)?.toDouble() ?: error("expected JSON number")

    /** Minimal JSON reader for reference replay; no parser output values are written into the repo. */
    private class JsonReader(private val source: String) {
        private var position = 0

        fun read(): Any? {
            skipWhitespace()
            val value = parseValue()
            skipWhitespace()
            require(position == source.length)
            return value
        }

        private fun parseValue(): Any? {
            skipWhitespace()
            return when (source[position]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> { literal("true"); true }
                'f' -> { literal("false"); false }
                'n' -> { literal("null"); null }
                else -> parseNumber()
            }
        }

        private fun parseObject(): Map<String, Any?> {
            position++
            skipWhitespace()
            val result = linkedMapOf<String, Any?>()
            if (source[position] == '}') { position++; return result }
            while (true) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                require(source[position++] == ':')
                result[key] = parseValue()
                skipWhitespace()
                val separator = source[position++]
                if (separator == '}') return result
                require(separator == ',')
            }
        }

        private fun parseArray(): List<Any?> {
            position++
            skipWhitespace()
            val result = mutableListOf<Any?>()
            if (source[position] == ']') { position++; return result }
            while (true) {
                result += parseValue()
                skipWhitespace()
                val separator = source[position++]
                if (separator == ']') return result
                require(separator == ',')
            }
        }

        private fun parseString(): String {
            require(source[position++] == '"')
            val result = StringBuilder()
            while (true) {
                val char = source[position++]
                when (char) {
                    '"' -> return result.toString()
                    '\\' -> {
                        when (val escaped = source[position++]) {
                            '"', '\\', '/' -> result.append(escaped)
                            'b' -> result.append('\b')
                            'f' -> result.append('\u000c')
                            'n' -> result.append('\n')
                            'r' -> result.append('\r')
                            't' -> result.append('\t')
                            'u' -> result.append(source.substring(position, position + 4).toInt(16).toChar()).also { position += 4 }
                            else -> error("invalid JSON escape")
                        }
                    }
                    else -> result.append(char)
                }
            }
        }

        private fun parseNumber(): Number {
            val start = position
            while (position < source.length && source[position] in "-+0123456789.eE") position++
            val value = source.substring(start, position)
            return value.toLongOrNull() ?: value.toDouble()
        }

        private fun literal(value: String) {
            require(source.startsWith(value, position))
            position += value.length
        }

        private fun skipWhitespace() {
            while (position < source.length && source[position].isWhitespace()) position++
        }
    }

    @Test
    fun paddleReplayReportEveryFieldMatchOrMismatch() {
        replayComparisonReport("py_paddle.jsonl")
    }

    @Test
    fun legacyOnnxReplayReportEveryFieldDifference() {
        replayComparisonReport("py_onnx.jsonl")
    }

    private fun replayComparisonReport(goldenName: String) {
        val goldenRows = readJsonLines(File(referenceDirectory, goldenName))
        val lineRows = readJsonLines(File(referenceDirectory, "onnx_v6_small_lines.jsonl"))
            .associateBy { File(it.getValue("_file").asString()).name }
        var matchedFields = 0
        var comparedFields = 0
        val mismatches = mutableListOf<String>()
        val priorityFields = listOf("amount", "utr", "phonepe_tx_id", "gpay_tx_id", "dedup_key")
        goldenRows.forEach { golden ->
            val fileName = File(golden.getValue("_file").asString()).name
            val lineRow = lineRows[fileName]
            if (lineRow == null) {
                mismatches += "$fileName MISSING lines"
                return@forEach
            }
            val rawLines = lineRow.getValue("_lines").asList().map { it.asObject() }
            val actual = ReceiptParser.parse(pageFrom(rawLines)).toContractMap()
            contractFields.forEach { field ->
                comparedFields++
                val equal = if (field == "datetime") {
                    ReceiptParser.normalizedDatetimeForComparison(golden[field] as? String) ==
                        ReceiptParser.normalizedDatetimeForComparison(actual[field] as? String)
                } else if (field == "review_reasons") {
                    (golden[field] as? List<*>)?.map { it.toString() }?.sorted() ==
                        (actual[field] as? List<*>)?.map { it.toString() }?.sorted()
                } else normalizeNumber(golden[field]) == normalizeNumber(actual[field])
                if (equal) matchedFields++ else mismatches += "$fileName $field MISMATCH"
            }
        }
        println("REPLAY $goldenName comparedFields=$comparedFields matchedFields=$matchedFields")
        mismatches.sorted().forEach { println("REPLAY $goldenName $it") }
        priorityFields.forEach { priority ->
            val mismatchedPriority = mismatches.count { it.contains(" $priority MISMATCH") }
            println("REPLAY $goldenName $priority mismatches=$mismatchedPriority")
        }
    }
}
