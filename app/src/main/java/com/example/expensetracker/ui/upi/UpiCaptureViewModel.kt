package com.example.expensetracker.ui.upi

import android.content.Context
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.expensetracker.BuildConfig
import com.example.expensetracker.data.db.AppDatabase
import com.example.expensetracker.data.model.Account
import com.example.expensetracker.data.model.Category
import com.example.expensetracker.data.model.Transaction
import com.example.expensetracker.data.model.TransactionKind
import com.example.expensetracker.data.repository.AccountRepository
import com.example.expensetracker.data.repository.CategoryRepository
import com.example.expensetracker.data.repository.UpiCaptureRepository
import com.example.expensetracker.data.repository.UpiSaveResult
import com.example.expensetracker.data.repository.normalizePayeeName
import com.example.expensetracker.data.upi.ParsedUpiTransaction
import com.example.expensetracker.data.upi.ReceiptParser
import com.example.expensetracker.data.upi.ReceiptResultMapper
import com.example.expensetracker.data.upi.UpiImageProcessor
import com.example.expensetracker.data.upi.UpiPaymentStatus
import com.example.expensetracker.data.upi.UpiSource
import com.example.expensetracker.data.upi.UpiTextParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.math.BigDecimal
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import com.example.expensetracker.data.upi.UpiShareQueueItem
import com.example.expensetracker.data.upi.UpiShareQueuePolicy
import com.example.expensetracker.data.upi.UpiShareQueueStatus
import com.example.expensetracker.data.upi.UpiShareQueueStore

enum class UpiReviewPhase {
    IDLE,
    PROCESSING,
    REVIEW,
    SAVED,
}

enum class UpiReviewNotice {
    VERIFY_STATUS,
    COMPLETE_FIELDS,
    INSUFFICIENT_FUNDS,
    ALREADY_ADDED,
    IMAGE_READ_FAILED,
    SAVE_FAILED,
}

enum class UpiDiagnosticsStage {
    SHARE_RECEIVED,
    IMAGE_COPIED,
    BITMAP_DECODED,
    IMAGE_OPENED,
    OCR_COMPLETE,
    TEXT_RECEIVED,
    PARSED,
}

data class UpiOcrDiagnostics(
    val stage: UpiDiagnosticsStage,
    val failed: Boolean = false,
    val imageOpened: Boolean = false,
    val bitmapWidthPx: Int? = null,
    val bitmapHeightPx: Int? = null,
    val ocrReturnedText: Boolean? = null,
    val ocrLineCount: Int? = null,
    val ocrEngine: String? = null,
    val foundAmount: Boolean? = null,
    val foundPayee: Boolean? = null,
    val foundDate: Boolean? = null,
    val paymentStatus: UpiPaymentStatus? = null,
)

data class UpiReviewUiState(
    val phase: UpiReviewPhase = UpiReviewPhase.IDLE,
    val paymentStatus: UpiPaymentStatus = UpiPaymentStatus.UNKNOWN,
    val source: UpiSource = UpiSource.OTHER_UPI,
    val amountText: String = "",
    val payee: String = "",
    val note: String = "",
    val dateText: String = "",
    val timeText: String = "",
    val kind: TransactionKind? = null,
    val canEditKind: Boolean = true,
    val accountLastFourDigits: String? = null,
    val upiReference: String = "",
    val dedupKey: String? = null,
    val reviewReasons: List<String> = emptyList(),
    val selectedAccountId: Long? = null,
    val selectedCategoryId: Long? = null,
    val accounts: List<Account> = emptyList(),
    val categories: List<Category> = emptyList(),
    val screenshotThumbnail: Bitmap? = null,
    val alreadyAdded: Boolean = false,
    val notice: UpiReviewNotice? = null,
    val isSaving: Boolean = false,
)

class UpiCaptureViewModel(
    context: Context,
    private val categoryRepository: CategoryRepository,
    private val accountRepository: AccountRepository,
    private val captureRepository: UpiCaptureRepository,
    ioDispatcher: CoroutineDispatcher,
    private val queueStore: UpiShareQueueStore,
) : ViewModel() {

    private val imageProcessor = UpiImageProcessor(context.applicationContext, ioDispatcher)
    private val _uiState = MutableStateFlow(UpiReviewUiState())
    val uiState: StateFlow<UpiReviewUiState> = _uiState.asStateFlow()
    private val _diagnostics = MutableStateFlow<UpiOcrDiagnostics?>(null)
    val diagnostics: StateFlow<UpiOcrDiagnostics?> = _diagnostics.asStateFlow()

    private var activeShareId: Long? = null
    private var activeImageFile: File? = null
    private var processingJob: Job? = null
    private var diagnosticsEnabled = false

    fun setDiagnosticsEnabled(enabled: Boolean) {
        diagnosticsEnabled = BuildConfig.DEBUG && enabled
        if (!diagnosticsEnabled) _diagnostics.value = null
    }

    fun onShareReceived(share: IncomingUpiShare, enableDiagnostics: Boolean = diagnosticsEnabled) {
        setDiagnosticsEnabled(enableDiagnostics)
        if (activeShareId == share.id) return
        val previousProcessing = processingJob
        previousProcessing?.cancel()
        activeShareId = share.id
        deleteActiveImage()
        _uiState.value = UpiReviewUiState(phase = UpiReviewPhase.PROCESSING)
        _diagnostics.value = if (diagnosticsEnabled) {
            UpiOcrDiagnostics(UpiDiagnosticsStage.SHARE_RECEIVED)
        } else {
            null
        }

        processingJob = viewModelScope.launch {
            var importedFile: File? = null
            try {
                previousProcessing?.join()
                if (activeShareId != share.id) return@launch
                imageProcessor.cleanupPrivateCopies()
                val parsed: ParsedUpiTransaction
                val thumbnail: Bitmap?
                if (share.imageUri != null) {
                    importedFile = imageProcessor.copyToPrivateStorage(share.imageUri)
                    activeImageFile = importedFile
                    updateDiagnostics { it.copy(stage = UpiDiagnosticsStage.IMAGE_COPIED) }
                    val dimensions = imageProcessor.readImageDimensions(importedFile)
                    updateDiagnostics {
                        it.copy(
                            stage = UpiDiagnosticsStage.BITMAP_DECODED,
                            bitmapWidthPx = dimensions.widthPx,
                            bitmapHeightPx = dimensions.heightPx,
                        )
                    }
                    thumbnail = imageProcessor.thumbnail(importedFile)
                    updateDiagnostics {
                        it.copy(
                            stage = UpiDiagnosticsStage.IMAGE_OPENED,
                            imageOpened = true,
                        )
                    }
                    val recognition = imageProcessor.recognizeReceipt(
                        importedFile,
                        dimensions.widthPx,
                        dimensions.heightPx,
                    )
                    updateDiagnostics {
                        it.copy(
                            stage = UpiDiagnosticsStage.OCR_COMPLETE,
                            ocrReturnedText = recognition.lines.isNotEmpty(),
                            ocrLineCount = recognition.lines.size,
                            ocrEngine = recognition.engine,
                        )
                    }
                    val receipt = ReceiptParser.parse(
                        recognition.lines,
                        dimensions.widthPx.toDouble(),
                        dimensions.heightPx.toDouble(),
                    )
                    parsed = ReceiptResultMapper.toParsedTransaction(receipt, recognition.lines)
                } else {
                    updateDiagnostics {
                        it.copy(
                            stage = UpiDiagnosticsStage.TEXT_RECEIVED,
                            ocrReturnedText = null,
                            ocrLineCount = null,
                            ocrEngine = null,
                        )
                    }
                    parsed = UpiTextParser.parse(share.text.orEmpty())
                    thumbnail = null
                }
                recordParsedDiagnostics(parsed)
                populateReview(share.id, parsed, thumbnail)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                if (activeShareId != share.id) return@launch
                updateDiagnostics { it.copy(failed = true) }
                val thumbnail = importedFile?.let { file ->
                    runCatching { imageProcessor.thumbnail(file) }.getOrNull()
                }
                _uiState.value = UpiReviewUiState(
                    phase = UpiReviewPhase.REVIEW,
                    screenshotThumbnail = thumbnail,
                    accounts = accountRepository.accounts.first(),
                    categories = categoryRepository.categories.first(),
                    notice = UpiReviewNotice.IMAGE_READ_FAILED,
                )
            } finally {
                importedFile?.delete()
                if (activeImageFile == importedFile) activeImageFile = null
            }
        }
    }

    private fun recordParsedDiagnostics(parsed: ParsedUpiTransaction) {
        updateDiagnostics {
            it.copy(
                stage = UpiDiagnosticsStage.PARSED,
                foundAmount = parsed.amountPaise != null,
                foundPayee = !parsed.payee.isNullOrBlank(),
                foundDate = parsed.timestampMillis != null,
                paymentStatus = parsed.status,
            )
        }
    }

    private fun updateDiagnostics(transform: (UpiOcrDiagnostics) -> UpiOcrDiagnostics) {
        if (diagnosticsEnabled) {
            _diagnostics.update { current -> current?.let(transform) }
        }
    }

    private suspend fun populateReview(shareId: Long, parsed: ParsedUpiTransaction, thumbnail: Bitmap?) {
        val accounts = accountRepository.accounts.first()
        val categories = categoryRepository.categories.first()
        val normalizedPayee = parsed.payee?.let(::normalizePayeeName).orEmpty()
        val rememberedCategoryId = parsed.payee?.let { payee -> captureRepository.rememberedCategoryId(payee) }
        val fallbackCategoryId: Long = when {
            normalizedPayee.contains("cinema") || normalizedPayee.contains("movie") ->
                categories.firstOrNull { it.name.equals("Entertainment", ignoreCase = true) }?.id
            else -> null
        } ?: AppDatabase.OTHER_CATEGORY_ID
        val categoryId = rememberedCategoryId
            ?.takeIf { id -> categories.any { it.id == id } }
            ?: fallbackCategoryId.takeIf { id -> categories.any { it.id == id } }
        val accountId = parsed.accountLastFourDigits?.let { digits ->
            accounts.firstOrNull { it.lastFourDigits == digits }?.id
        }
        val duplicate = captureRepository.isAlreadyAdded(parsed.reference) ||
            captureRepository.isDedupKeyAlreadyAdded(parsed.dedupKey)
        if (activeShareId != shareId) return
        val notice = when {
            duplicate -> UpiReviewNotice.ALREADY_ADDED
            parsed.status != UpiPaymentStatus.SUCCESS -> UpiReviewNotice.VERIFY_STATUS
            else -> null
        }
        _uiState.value = UpiReviewUiState(
            phase = UpiReviewPhase.REVIEW,
            paymentStatus = parsed.status,
            source = parsed.source,
            amountText = parsed.amountPaise?.let(::formatPaise).orEmpty(),
            payee = parsed.payee.orEmpty(),
            note = parsed.note.orEmpty(),
            dateText = parsed.timestampMillis?.let(::formatDate).orEmpty(),
            timeText = parsed.timestampMillis?.let(::formatTime).orEmpty(),
            kind = parsed.kind,
            canEditKind = parsed.kind == null,
            accountLastFourDigits = parsed.accountLastFourDigits,
            upiReference = parsed.reference.orEmpty(),
            dedupKey = parsed.dedupKey,
            reviewReasons = parsed.reviewReasons,
            selectedAccountId = accountId,
            selectedCategoryId = categoryId,
            accounts = accounts,
            categories = categories,
            screenshotThumbnail = thumbnail,
            alreadyAdded = duplicate,
            notice = notice,
        )
    }

    fun onAmountChange(value: String) = _uiState.update { it.copy(amountText = value.take(32), notice = null) }
    fun onPayeeChange(value: String) = _uiState.update { it.copy(payee = value.take(120), notice = null) }
    fun onNoteChange(value: String) = _uiState.update { it.copy(note = value.take(500)) }
    fun onDateChange(value: String) = _uiState.update { it.copy(dateText = value.take(10), notice = null) }
    fun onTimeChange(value: String) = _uiState.update { it.copy(timeText = value.take(5), notice = null) }
    fun onReferenceChange(value: String) {
        val normalizedReference = value.filter(Char::isDigit).take(64)
        _uiState.update { it.copy(upiReference = normalizedReference, alreadyAdded = false, notice = null) }
        viewModelScope.launch {
            val alreadyAdded = captureRepository.isAlreadyAdded(normalizedReference)
            _uiState.update { current ->
                if (current.upiReference == normalizedReference) {
                    current.copy(alreadyAdded = alreadyAdded, notice = if (alreadyAdded) UpiReviewNotice.ALREADY_ADDED else null)
                } else {
                    current
                }
            }
        }
    }
    fun onKindChange(value: TransactionKind) {
        if (_uiState.value.canEditKind && (value == TransactionKind.EXPENSE || value == TransactionKind.INCOME)) {
            _uiState.update { it.copy(kind = value, notice = null) }
        }
    }
    fun onAccountChange(value: Long) = _uiState.update { it.copy(selectedAccountId = value, notice = null) }
    fun onCategoryChange(value: Long) = _uiState.update { it.copy(selectedCategoryId = value) }

    fun save() {
        val current = _uiState.value
        if (current.phase != UpiReviewPhase.REVIEW || current.paymentStatus != UpiPaymentStatus.SUCCESS ||
            current.alreadyAdded || current.isSaving
        ) {
            return
        }
        val amountPaise = parsePaise(current.amountText)
        val timestamp = parseTimestamp(current.dateText, current.timeText)
        val account = current.accounts.firstOrNull { it.id == current.selectedAccountId }
        val category = current.categories.firstOrNull { it.id == current.selectedCategoryId }
        val kind = current.kind
        if (amountPaise == null || timestamp == null || account == null || category == null ||
            kind == null || current.payee.isBlank()
        ) {
            _uiState.update { it.copy(notice = UpiReviewNotice.COMPLETE_FIELDS) }
            return
        }

        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = timestamp }
        val transaction = Transaction(
            amountCents = amountPaise,
            note = current.note.trim(),
            categoryId = category.id,
            accountId = account.id,
            kind = kind,
            transferToAccountId = null,
            upiReference = current.upiReference.trim().takeIf(String::isNotEmpty),
            dedupKey = current.dedupKey,
            source = current.source,
            payee = current.payee.trim(),
            categoryName = category.name,
            categoryEmoji = category.emoji,
            utcDay = utc.get(Calendar.DAY_OF_YEAR),
            utcMonth = utc.get(Calendar.MONTH) + 1,
            utcYear = utc.get(Calendar.YEAR),
            localTimestampMs = timestamp,
        )

        _uiState.update { it.copy(isSaving = true, notice = null) }
        viewModelScope.launch {
            try {
                if (!accountRepository.canSave(transaction)) {
                    _uiState.update { it.copy(isSaving = false, notice = UpiReviewNotice.INSUFFICIENT_FUNDS) }
                    return@launch
                }
                when (captureRepository.save(transaction)) {
                    is UpiSaveResult.Saved -> {
                        activeShareId?.let { shareId ->
                            val queueItem = queueStore.get(shareId.toString())
                            if (queueItem != null && UpiShareQueuePolicy.shouldDismissAfterManualSave(queueItem)) {
                                queueStore.dismiss(queueItem.id)
                            }
                        }
                        deleteActiveImage()
                        _uiState.update { it.copy(phase = UpiReviewPhase.SAVED, isSaving = false) }
                    }
                    UpiSaveResult.AlreadyAdded -> {
                        _uiState.update {
                            it.copy(isSaving = false, alreadyAdded = true, notice = UpiReviewNotice.ALREADY_ADDED)
                        }
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _uiState.update { it.copy(isSaving = false, notice = UpiReviewNotice.SAVE_FAILED) }
            }
        }
    }

    fun cancelReview() {
        processingJob?.cancel()
        processingJob = null
        activeShareId = null
        deleteActiveImage()
        _uiState.value = UpiReviewUiState()
    }

    override fun onCleared() {
        processingJob?.cancel()
        deleteActiveImage()
        super.onCleared()
    }

    private fun deleteActiveImage() {
        activeImageFile?.delete()
        activeImageFile = null
    }

    private fun parsePaise(value: String): Long? = try {
        BigDecimal(value.trim())
            .movePointRight(2)
            .toBigIntegerExact()
            .longValueExact()
            .takeIf { it > 0L }
    } catch (_: NumberFormatException) {
        null
    } catch (_: ArithmeticException) {
        null
    }

    private fun parseTimestamp(date: String, time: String): Long? {
        val parser = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).apply { isLenient = false }
        val position = ParsePosition(0)
        val parsed: Date = parser.parse("${date.trim()} ${time.trim()}", position) ?: return null
        return parsed.time.takeIf { position.index == "${date.trim()} ${time.trim()}".length }
    }

    private fun formatDate(timestamp: Long): String =
        SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date(timestamp))

    private fun formatTime(timestamp: Long): String =
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestamp))

    private fun formatPaise(amount: Long): String = BigDecimal.valueOf(amount, 2).toPlainString()

    class Factory(
        private val context: Context,
        private val categoryRepository: CategoryRepository,
        private val accountRepository: AccountRepository,
        private val captureRepository: UpiCaptureRepository,
        private val ioDispatcher: CoroutineDispatcher,
        private val queueStore: UpiShareQueueStore,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            UpiCaptureViewModel(
                context,
                categoryRepository,
                accountRepository,
                captureRepository,
                ioDispatcher,
                queueStore,
            ) as T
    }

    fun onQueueReview(id: String) {
        processingJob?.cancel()
        processingJob = viewModelScope.launch {
            val item = queueStore.get(id) ?: return@launch
            if (item.status != UpiShareQueueStatus.NEEDS_REVIEW) return@launch
            activeShareId = item.id.toLongOrNull()
            val imageFile = item.imagePath?.let(::File)?.takeIf(File::isFile)
            activeImageFile = imageFile
            val thumbnail = imageFile?.let { runCatching { imageProcessor.thumbnail(it) }.getOrNull() }
            val kind = item.kind?.let { runCatching { TransactionKind.valueOf(it) }.getOrNull() }
            val parsed = ParsedUpiTransaction(
                source = item.source,
                status = item.paymentStatus ?: UpiPaymentStatus.UNKNOWN,
                kind = kind,
                amountPaise = item.amountPaise,
                payee = item.payee,
                note = item.note,
                timestampMillis = item.timestampMillis,
                accountLastFourDigits = item.accountLastFourDigits,
                reference = item.reference,
                transactionId = null,
                dedupKey = item.dedupKey,
                reviewReasons = item.reviewReasons,
            )
            populateReview(item.id.toLongOrNull() ?: 0L, parsed, thumbnail)
        }
    }
}

