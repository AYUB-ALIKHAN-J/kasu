package com.example.expensetracker

import androidx.test.platform.app.InstrumentationRegistry
import com.example.expensetracker.data.upi.OnnxRuntimeOcrEngine
import com.example.expensetracker.data.upi.ReceiptParser
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Test

class OnDevicePaymentOcrTest {
    private val fields = listOf(
        "app", "kind", "direction", "amount", "party", "banking_name", "counterparty_bank",
        "account", "note", "datetime", "phonepe_tx_id", "gpay_tx_id", "raw_gpay_tx_id",
        "utr", "dedup_key", "needs_review", "review_reasons",
    )

    @Test
    fun comparePaddleGoldensOnDevice() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val uiAutomation = InstrumentationRegistry.getInstrumentation().uiAutomation
        uiAutomation.executeShellCommand("mkdir -p ${context.filesDir}/upi-test/images").close()
        uiAutomation.executeShellCommand("cp -r /sdcard/upi-test/images/. ${context.filesDir}/upi-test/images/").close()
        uiAutomation.executeShellCommand("cp /sdcard/upi-test/py_paddle.jsonl ${context.filesDir}/upi-test/py_paddle.jsonl").close()
        val engine = OnnxRuntimeOcrEngine(context.assets, context.filesDir)
        val goldenFile = File(context.filesDir, "upi-test/py_paddle.jsonl")
        val goldenLines = if (goldenFile.exists() && goldenFile.canRead()) goldenFile.readLines() else emptyList()
        val goldens = goldenLines.filter(String::isNotBlank).associate { line ->
            val row = JSONObject(line)
            val name = row.optString("_file").substringAfterLast('/')
            name to row
        }
        val roots = listOf(File(context.filesDir, "upi-test/images"))
        val images = roots.flatMap { root -> root.walkTopDown().filter { it.canRead() && it.getName().substringAfterLast('.', "").lowercase() in setOf("jpg", "jpeg", "png", "webp") }.toList() }
            .distinctBy { it.getAbsolutePath() }
        val report = mutableListOf<String>()
        val totals = mutableMapOf<String, Int>()
        val matches = mutableMapOf<String, Int>()
        try {
            images.forEach { image ->
                val golden = goldens[image.getName()]
                if (golden == null) {
                    report += "${image.getName()} MISSING golden"
                    return@forEach
                }
                val parsed = runBlocking { ReceiptParser.parse(engine.recognize(image)) }
                val actual = mapOf(
                    "app" to parsed.app, "kind" to parsed.kind, "direction" to parsed.direction,
                    "amount" to parsed.amount, "party" to parsed.party,
                    "banking_name" to parsed.bankingName, "counterparty_bank" to parsed.counterpartyBank,
                    "account" to parsed.account, "note" to parsed.note, "datetime" to parsed.datetime,
                    "phonepe_tx_id" to parsed.phonepeTxId, "gpay_tx_id" to parsed.gpayTxId,
                    "raw_gpay_tx_id" to parsed.rawGpayTxId, "utr" to parsed.utr,
                    "dedup_key" to parsed.dedupKey, "needs_review" to parsed.needsReview,
                    "review_reasons" to parsed.reviewReasons,
                )
                val app = golden.optString("app")
                fields.forEach { field ->
                    totals[app] = totals.getOrDefault(app, 0) + 1
                    val status = if (compare(golden, field, actual[field])) {
                        matches[app] = matches.getOrDefault(app, 0) + 1
                        "MATCH"
                    } else "MISMATCH"
                    report += "${image.name} $field $status"
                }
            }
        } finally {
            engine.close()
        }
        report.forEach(::println)
        val reportFile = File(context.filesDir, "upi-accuracy-report.txt")
        reportFile.parentFile?.mkdirs()
        reportFile.writeText(report.joinToString("\n") + "\n" + listOf("phonepe", "gpay").joinToString("\n") { app ->
            val total = totals[app] ?: 0
            val match = matches[app] ?: 0
            "ACCURACY $app $match/$total"
        })
    }

    private fun compare(golden: JSONObject, field: String, actual: Any?): Boolean = when (field) {
        "needs_review" -> golden.optBoolean(field, false) == actual
        "amount" -> if (golden.isNull(field) || actual == null) golden.isNull(field) && actual == null
            else kotlin.math.abs(golden.optDouble(field) - (actual as Number).toDouble()) < 0.005
        "review_reasons" -> {
            val expected = golden.optJSONArray(field)?.let { array ->
                (0 until array.length()).map { index -> array.optString(index) }.sorted()
            } ?: emptyList<String>()
            val actualList = actual as? List<*> ?: emptyList<Any?>()
            expected == actualList.map { it.toString() }.sorted()
        }
        else -> if (golden.isNull(field) || actual == null) golden.isNull(field) && actual == null
            else golden.optString(field) == actual.toString()
    }
}
