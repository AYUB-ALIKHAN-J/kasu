package com.example.expensetracker.data.upi

import android.content.ContentResolver
import android.net.Uri
import com.example.expensetracker.data.db.AccountDao
import com.example.expensetracker.data.db.CategoryDao
import com.example.expensetracker.data.db.PaymentShareQueueDao
import com.example.expensetracker.data.db.PaymentShareQueueEntity
import com.example.expensetracker.data.model.Transaction
import com.example.expensetracker.data.model.TransactionKind
import com.example.expensetracker.data.repository.AccountRepository
import com.example.expensetracker.data.repository.ImportedTransactionOutcome
import com.example.expensetracker.data.repository.TransactionRepository
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

sealed interface ShareOutcome {
    val queueId: String
    data class Saved(override val queueId: String, val transactionId: Long) : ShareOutcome
    data class Duplicate(override val queueId: String) : ShareOutcome
    data class Review(override val queueId: String) : ShareOutcome
    data class Failed(override val queueId: String, val reason: String) : ShareOutcome
}

/** Copies a temporary grant into app-private storage before OCR or persistence work begins. */
class SharedImageImporter(
    private val contentResolver: ContentResolver,
    private val privateDirectory: File,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    suspend fun copy(uri: Uri, shareId: String): File = withContext(dispatcher) {
        val directory = File(privateDirectory, "payment-shares").apply { check(mkdirs() || isDirectory) }
        val target = File(directory, "$shareId.image")
        val temporary = File(directory, "$shareId.tmp")
        try {
            val input = contentResolver.openInputStream(uri) ?: throw IOException("share_uri_unreadable")
            input.use { source -> temporary.outputStream().use(source::copyTo) }
            check(temporary.renameTo(target)) { "share_copy_failed" }
            target
        } catch (error: Exception) {
            temporary.delete()
            target.delete()
            throw error
        }
    }
}

/** Caller-owned suspending share job; all non-cancellation exits persist a terminal state. */
class PaymentShareProcessor(
    private val importer: SharedImageImporter,
    private val ocrEngine: OcrEngine,
    private val queueDao: PaymentShareQueueDao,
    private val transactionRepository: TransactionRepository,
    private val accountDao: AccountDao,
    private val categoryDao: CategoryDao,
    private val accountRepository: AccountRepository,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val createId: () -> String = { UUID.randomUUID().toString() },
) {
    suspend fun process(uri: Uri): ShareOutcome {
        val id = createId()
        return execute(id, SHARE_TIMEOUT_MILLIS) { importer.copy(uri, id) }
    }

    suspend fun processCopied(queueId: String, image: File, remainingTimeoutMillis: Long): ShareOutcome =
        execute(queueId, remainingTimeoutMillis.coerceAtLeast(1L)) { image }

    private suspend fun execute(
        id: String,
        timeoutMillis: Long,
        copyImage: suspend () -> File,
    ): ShareOutcome {
        var row: PaymentShareQueueEntity? = null
        return try {
            withTimeout(timeoutMillis) {
                // The first blocking operation is the private copy; no URI grant is retained.
                val privateImage = copyImage()
                val now = clockMillis()
                row = PaymentShareQueueEntity(
                    id = id,
                    status = QueueStatus.PROCESSING.name,
                    imagePath = privateImage.absolutePath,
                    createdAtMillis = now,
                    updatedAtMillis = now,
                )
                queueDao.insert(row!!)
                runOcrAndRoute(row!!, privateImage)
            }
        } catch (error: TimeoutCancellationException) {
            markFailed(row, id, "timeout")
            ShareOutcome.Failed(id, "timeout")
        } catch (error: CancellationException) {
            markFailed(row, id, "cancelled")
            throw error
        } catch (error: Exception) {
            val safeCode = safeFailureCode(error)
            markFailed(row, id, safeCode)
            ShareOutcome.Failed(id, safeCode)
        }
    }

    suspend fun retry(queueId: String): ShareOutcome {
        val current = queueDao.getById(queueId)
            ?: return ShareOutcome.Failed(queueId, "share_not_found")
        val path = current.imagePath?.let(::File)
            ?: return failExisting(current, "image_unavailable")
        if (!path.isFile) return failExisting(current, "image_unavailable")
        var active = current.copy(
            status = QueueStatus.PROCESSING.name,
            failureCode = null,
            updatedAtMillis = clockMillis(),
        )
        queueDao.update(active)
        return try {
            withTimeout(SHARE_TIMEOUT_MILLIS) { runOcrAndRoute(active, path) }
        } catch (error: TimeoutCancellationException) {
            markFailed(active, queueId, "timeout")
            ShareOutcome.Failed(queueId, "timeout")
        } catch (error: CancellationException) {
            markFailed(active, queueId, "cancelled")
            throw error
        } catch (error: Exception) {
            val safeCode = safeFailureCode(error)
            markFailed(active, queueId, safeCode)
            ShareOutcome.Failed(queueId, safeCode)
        }
    }

    suspend fun recoverStaleProcessing() {
        val cutoff = clockMillis() - SHARE_TIMEOUT_MILLIS
        queueDao.getStaleProcessing(cutoff).forEach { item ->
            queueDao.update(item.copy(
                status = QueueStatus.FAILED.name,
                failureCode = "interrupted",
                updatedAtMillis = clockMillis(),
            ))
        }
    }

    private suspend fun runOcrAndRoute(
        current: PaymentShareQueueEntity,
        image: File,
    ): ShareOutcome {
        val parsed = ReceiptParser.parse(ocrEngine.recognize(image))
        val accountRows = accountDao.observeAll().first()
        val matchedAccount = findMatchingAccount(parsed.account, accountRows)
        var guarded = PaymentLedgerGuard.apply(parsed, accountMatched = matchedAccount != null)
        if (guarded.dedupKey.isNullOrBlank()) {
            guarded = guarded.copy(needsReview = true, reviewReasons = (guarded.reviewReasons + "missing_dedup_key").distinct().sorted())
        }
        val categoryId = categoryDao.getById(DEFAULT_CATEGORY_ID)?.id ?: DEFAULT_CATEGORY_ID
        val populated = current.copy(
            app = guarded.app,
            kind = guarded.kind,
            direction = guarded.direction,
            amountMajor = guarded.amount,
            party = guarded.party,
            bankingName = guarded.bankingName,
            counterpartyBank = guarded.counterpartyBank,
            account = guarded.account,
            note = guarded.note,
            datetime = guarded.datetime,
            phonepeTxId = guarded.phonepeTxId,
            gpayTxId = guarded.gpayTxId,
            rawGpayTxId = guarded.rawGpayTxId,
            utr = guarded.utr,
            dedupKey = guarded.dedupKey,
            needsReview = guarded.needsReview,
            reviewReasons = guarded.reviewReasons.joinToString(REASON_SEPARATOR),
            selectedAccountId = matchedAccount?.id,
            selectedCategoryId = categoryId,
            updatedAtMillis = clockMillis(),
        )
        if (ReceiptStorageRules.disposition(guarded) == ReceiptDisposition.REVIEW) {
            val review = populated.copy(status = QueueStatus.REVIEW.name)
            queueDao.update(review)
            return ShareOutcome.Review(review.id)
        }

        val amount = guarded.amount ?: return failExisting(populated, "missing_amount")
        val account = matchedAccount ?: return failExisting(populated, "account_unmatched")
        val datetimeMillis = ReceiptDateTime.parse(guarded.datetime) ?: run {
            val review = populated.copy(
                status = QueueStatus.REVIEW.name,
                needsReview = true,
                reviewReasons = (guarded.reviewReasons + "invalid_datetime").distinct().sorted().joinToString(REASON_SEPARATOR),
            )
            queueDao.update(review)
            return ShareOutcome.Review(review.id)
        }
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = datetimeMillis }
        val transaction = Transaction(
            amountCents = (amount * MINOR_UNITS_PER_MAJOR).toLong(),
            note = guarded.note?.takeIf(String::isNotEmpty) ?: guarded.party.orEmpty(),
            categoryId = categoryId,
            accountId = account.id,
            kind = if (guarded.direction == "credit" || guarded.kind == "reward") TransactionKind.INCOME else TransactionKind.EXPENSE,
            upiReference = guarded.utr,
            dedupKey = guarded.dedupKey,
            source = when (guarded.app) {
                "phonepe" -> UpiSource.PHONEPE
                "gpay" -> UpiSource.GPAY
                else -> UpiSource.OTHER_UPI
            },
            payee = guarded.party,
            categoryName = "Other",
            categoryEmoji = "📦",
            utcDay = utc.get(Calendar.DAY_OF_MONTH),
            utcMonth = utc.get(Calendar.MONTH) + 1,
            utcYear = utc.get(Calendar.YEAR),
            localTimestampMs = datetimeMillis,
        )
        if (!accountRepository.canSave(transaction)) {
            val review = populated.copy(
                status = QueueStatus.REVIEW.name,
                needsReview = true,
                reviewReasons = (guarded.reviewReasons + "ledger_balance_guard").distinct().sorted().joinToString(REASON_SEPARATOR),
            )
            queueDao.update(review)
            return ShareOutcome.Review(review.id)
        }
        return when (val saved = transactionRepository.saveImported(transaction)) {
            is ImportedTransactionOutcome.Saved -> {
                queueDao.update(populated.copy(
                    status = QueueStatus.SAVED.name,
                    transactionId = saved.transactionId,
                    imagePath = null,
                    updatedAtMillis = clockMillis(),
                ))
                image.delete()
                ShareOutcome.Saved(populated.id, saved.transactionId)
            }
            is ImportedTransactionOutcome.Duplicate -> {
                queueDao.update(populated.copy(
                    status = QueueStatus.DUPLICATE.name,
                    transactionId = saved.transactionId,
                    imagePath = null,
                    updatedAtMillis = clockMillis(),
                ))
                image.delete()
                ShareOutcome.Duplicate(populated.id)
            }
        }
    }

    private suspend fun findMatchingAccount(
        descriptor: String?,
        accounts: List<com.example.expensetracker.data.db.AccountEntity>,
    ): com.example.expensetracker.data.db.AccountEntity? {
        if (descriptor.isNullOrBlank()) return null
        val lastFour = Regex("(?:X+|\\*+|•+)\\s*(\\d{3,4})$", RegexOption.IGNORE_CASE)
            .find(descriptor)?.groupValues?.get(1)?.takeLast(4)
            ?: Regex("(\\d{4})$").find(descriptor)?.groupValues?.get(1)
        return accounts.firstOrNull { account ->
            (lastFour != null && account.lastFourDigits?.takeLast(4) == lastFour) ||
                account.name.trim().equals(descriptor.trim(), ignoreCase = true)
        }
    }

    private suspend fun markFailed(existing: PaymentShareQueueEntity?, id: String, reason: String) {
        if (existing == null) return
        withContext(NonCancellable) {
            val latest = queueDao.getById(id) ?: existing
            if (latest.status == QueueStatus.SAVED.name || latest.status == QueueStatus.DUPLICATE.name || latest.status == QueueStatus.REVIEW.name) return@withContext
            queueDao.update(latest.copy(
                status = QueueStatus.FAILED.name,
                failureCode = reason,
                updatedAtMillis = clockMillis(),
            ))
        }
    }

    private suspend fun failExisting(existing: PaymentShareQueueEntity, reason: String): ShareOutcome.Failed {
        val failed = existing.copy(
            status = QueueStatus.FAILED.name,
            failureCode = reason,
            updatedAtMillis = clockMillis(),
        )
        queueDao.update(failed)
        return ShareOutcome.Failed(existing.id, reason)
    }

    private fun safeFailureCode(error: Exception): String = when (error) {
        is SecurityException -> "share_permission_denied"
        is IOException -> "share_uri_unreadable"
        else -> "processing_failed"
    }

    enum class QueueStatus { PROCESSING, SAVED, DUPLICATE, REVIEW, FAILED }

    companion object {
        const val SHARE_TIMEOUT_MILLIS = 60_000L
        private const val MINOR_UNITS_PER_MAJOR = 100.0
        private const val DEFAULT_CATEGORY_ID = 1L
        private const val REASON_SEPARATOR = "\n"
    }
}

object ReceiptDateTime {
    fun parse(value: String?): Long? {
        if (value.isNullOrBlank()) return null
        val text = value.replace(Regex("(?i)(\\d)(am|pm)\\b"), "\$1 \$2").trim()
        val formats = listOf("hh:mm a 'on' d MMM yyyy", "d MMM yyyy, hh:mm a")
        return formats.firstNotNullOfOrNull { pattern ->
            runCatching {
                SimpleDateFormat(pattern, Locale.ENGLISH).apply {
                    isLenient = false
                    timeZone = TimeZone.getDefault()
                }.parse(text)?.time
            }.getOrNull()
        }
    }
}
