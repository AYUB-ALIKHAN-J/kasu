package com.example.expensetracker.data.upi

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.expensetracker.data.db.AppDatabase
import com.example.expensetracker.data.model.Transaction
import com.example.expensetracker.data.repository.UpiCaptureRepository
import com.example.expensetracker.data.repository.UpiSaveResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.util.Calendar
import java.util.TimeZone

class UpiShareWorker(appContext: Context, parameters: WorkerParameters) :
    CoroutineWorker(appContext, parameters) {

    override suspend fun doWork(): Result {
        val queueId = inputData.getString(KEY_QUEUE_ID) ?: return Result.failure()
        val queueStore = UpiShareQueueStore(applicationContext)
        val initial = queueStore.get(queueId)
            ?: return Result.failure()
        val started = queueStore.updateIfActive(queueId) {
            it.copy(status = UpiShareQueueStatus.PROCESSING, stage = "WORK_STARTED", resultCode = 110)
        }
        if (!started) return Result.success()
        SharePipelineTrace.log("WORK_STARTED", 110)

        return try {
            withTimeout(UpiShareTimeoutPolicy.TIMEOUT_MILLIS) {
                process(queueId, queueStore, initial)
            }
        } catch (_: TimeoutCancellationException) {
            val changed = withContext(NonCancellable) {
                queueStore.failIfActive(
                    queueId,
                    UpiShareTimeoutPolicy.TIMEOUT_STAGE,
                    UpiShareTimeoutPolicy.TIMEOUT_RESULT_CODE,
                )
            }
            if (changed) {
                SharePipelineTrace.log(
                    UpiShareTimeoutPolicy.TIMEOUT_STAGE,
                    UpiShareTimeoutPolicy.TIMEOUT_RESULT_CODE,
                )
            }
            Result.failure()
        } catch (error: CancellationException) {
            val changed = withContext(NonCancellable) {
                queueStore.failIfActive(queueId, "JOB_CANCELLED", 190)
            }
            if (changed) SharePipelineTrace.log("JOB_CANCELLED", 190)
            throw error
        } catch (_: Exception) {
            val changed = withContext(NonCancellable) {
                queueStore.failIfActive(queueId, "JOB_FAILED", 199)
            }
            if (changed) SharePipelineTrace.log("JOB_FAILED", 199)
            Result.failure()
        } finally {
            withContext(NonCancellable) {
                val finalItem = queueStore.get(queueId)
                if (finalItem?.status !in ACTIVE_STATUSES) {
                    WorkManager.getInstance(applicationContext)
                        .cancelUniqueWork(UpiShareTimeoutWorker.uniqueWorkName(queueId))
                }
            }
        }
    }

    private suspend fun process(
        queueId: String,
        queueStore: UpiShareQueueStore,
        initial: UpiShareQueueItem,
    ): Result {
        val imagePath = initial.imagePath
            ?: throw IllegalStateException("Private screenshot path missing")
        val file = File(imagePath)
        if (!file.isFile || !file.canRead()) {
            queueStore.updateIfActive(queueId) {
                it.copy(status = UpiShareQueueStatus.FAILED, stage = "URI_READ", resultCode = 201)
            }
            SharePipelineTrace.log("URI_READ", 201)
            return Result.failure()
        }

        val processor = UpiImageProcessor(applicationContext, Dispatchers.IO)
        val dimensions = processor.readImageDimensions(file)
        if (!queueStore.updateIfActive(queueId) {
                it.copy(stage = "IMAGE_COPIED", resultCode = 120, imagePath = file.absolutePath)
            }
        ) return Result.failure()
        SharePipelineTrace.log("IMAGE_COPIED", 120)

        if (!queueStore.updateIfActive(queueId) {
                it.copy(stage = "OCR_STARTED", resultCode = 125)
            }
        ) return Result.failure()
        SharePipelineTrace.log("OCR_STARTED", 125)

        val recognition = processor.recognizeReceipt(file, dimensions.widthPx, dimensions.heightPx)
        if (!queueStore.isActive(queueId)) return Result.failure()
        queueStore.updateIfActive(queueId) {
            it.copy(stage = "OCR_COMPLETE", resultCode = 130)
        }
        SharePipelineTrace.log("OCR_COMPLETE", 130)

        if (recognition.lines.isEmpty()) {
            queueStore.updateIfActive(queueId) {
                it.copy(
                    status = UpiShareQueueStatus.NEEDS_REVIEW,
                    stage = "PARSER_RESULT",
                    resultCode = 141,
                    imagePath = file.absolutePath,
                    reviewReasons = listOf("no_text_detected"),
                )
            }
            SharePipelineTrace.log("PARSER_RESULT", 141)
            return Result.success()
        }

        val receipt = ReceiptParser.parse(
            recognition.lines,
            dimensions.widthPx.toDouble(),
            dimensions.heightPx.toDouble(),
        )
        val parsed = ReceiptResultMapper.toParsedTransaction(receipt, recognition.lines)
        val database = AppDatabase.getInstance(applicationContext)
        val captureRepository = UpiCaptureRepository(database, Dispatchers.IO)
        val referenceId = captureRepository.existingId(parsed.reference)
        val existingId = UpiShareQueuePolicy.selectDuplicateTransactionId(
            referenceId = referenceId,
            dedupKeyId = if (referenceId == null) {
                captureRepository.existingIdByDedupKey(parsed.dedupKey)
            } else {
                null
            },
        )
        if (existingId != null) {
            queueStore.updateIfActive(queueId) {
                it.copy(
                    status = UpiShareOutcomeResolver.duplicate(),
                    stage = "DUPLICATE",
                    resultCode = 160,
                    imagePath = null,
                    source = parsed.source,
                    reference = parsed.reference,
                    existingTransactionId = existingId,
                )
            }
            SharePipelineTrace.log("DUPLICATE", 160)
            file.delete()
            return Result.success()
        }

        val gate = UpiShareAutoSaveGate.evaluate(
            receipt = receipt,
            lines = recognition.lines,
            parsed = parsed,
            referenceAlreadySaved = false,
        )
        if (!gate.canAutoSave || parsed.payee.isNullOrBlank()) {
            val reviewReasons = (gate.reviewReasons +
                if (parsed.payee.isNullOrBlank()) listOf("missing_payee") else emptyList()).distinct().sorted()
            queueStore.updateIfActive(queueId) {
                it.copy(
                    status = UpiShareQueueStatus.NEEDS_REVIEW,
                    stage = "PARSER_RESULT",
                    resultCode = 140,
                    imagePath = file.absolutePath,
                    source = parsed.source,
                    amountPaise = parsed.amountPaise,
                    payee = parsed.payee,
                    note = parsed.note,
                    timestampMillis = parsed.timestampMillis,
                    accountLastFourDigits = parsed.accountLastFourDigits,
                    reference = parsed.reference,
                    kind = parsed.kind?.name,
                    reviewReasons = reviewReasons,
                    paymentStatus = parsed.status,
                )
            }
            SharePipelineTrace.log("PARSER_RESULT", 140)
            return Result.success()
        }

        val timestamp = requireNotNull(parsed.timestampMillis)
        val savedAtMillis = System.currentTimeMillis()
        val calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = timestamp }
        val transaction = Transaction(
            amountCents = requireNotNull(parsed.amountPaise),
            note = parsed.note.orEmpty(),
            categoryId = AppDatabase.OTHER_CATEGORY_ID,
            accountId = AppDatabase.DEFAULT_CASH_ACCOUNT_ID,
            kind = requireNotNull(parsed.kind),
            upiReference = parsed.reference,
            dedupKey = receipt.dedupKey,
            source = parsed.source,
            payee = requireNotNull(parsed.payee),
            categoryName = "Other",
            categoryEmoji = "📦",
            utcDay = calendar.get(Calendar.DAY_OF_YEAR),
            utcMonth = calendar.get(Calendar.MONTH) + 1,
            utcYear = calendar.get(Calendar.YEAR),
            localTimestampMs = timestamp,
        )

        val saveResult = captureRepository.save(transaction)
        when (saveResult) {
            is UpiSaveResult.Saved -> {
                val updated = queueStore.updateIfActive(queueId) {
                    it.copy(
                        status = UpiShareQueueStatus.SAVED,
                        stage = "SAVED",
                        resultCode = 150,
                        imagePath = null,
                        amountPaise = parsed.amountPaise,
                        payee = parsed.payee,
                        timestampMillis = savedAtMillis,
                        existingTransactionId = saveResult.transactionId,
                        paymentStatus = parsed.status,
                    )
                }
                if (updated) {
                    val undoRequest = OneTimeWorkRequestBuilder<UpiShareUndoTimeoutWorker>()
                        .setInputData(workDataOf(UpiShareUndoTimeoutWorker.KEY_QUEUE_ID to queueId))
                        .setInitialDelay(UpiShareQueuePolicy.AUTO_SAVE_UNDO_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)
                        .build()
                    WorkManager.getInstance(applicationContext).enqueueUniqueWork(
                        UpiShareUndoTimeoutWorker.uniqueWorkName(queueId),
                        ExistingWorkPolicy.REPLACE,
                        undoRequest,
                    )
                    SharePipelineTrace.log("SAVED", 150)
                }
                file.delete()
            }
            UpiSaveResult.AlreadyAdded -> {
                val existingId = captureRepository.existingId(parsed.reference)
                queueStore.updateIfActive(queueId) {
                    it.copy(
                        status = UpiShareQueueStatus.DUPLICATE,
                        stage = "DUPLICATE",
                        resultCode = 161,
                        imagePath = null,
                        reference = parsed.reference,
                        existingTransactionId = existingId,
                        source = parsed.source,
                    )
                }
                SharePipelineTrace.log("DUPLICATE", 161)
                file.delete()
            }
        }
        return Result.success()
    }

    companion object {
        const val KEY_QUEUE_ID = "upi_queue_id"
        private val ACTIVE_STATUSES = setOf(UpiShareQueueStatus.QUEUED, UpiShareQueueStatus.PROCESSING)
    }
}