package com.example.expensetracker.ui.payments

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.expensetracker.data.db.AccountDao
import com.example.expensetracker.data.db.AccountEntity
import com.example.expensetracker.data.db.CategoryDao
import com.example.expensetracker.data.db.CategoryEntity
import com.example.expensetracker.data.db.PaymentShareQueueDao
import com.example.expensetracker.data.db.PaymentShareQueueEntity
import com.example.expensetracker.data.model.Transaction
import com.example.expensetracker.data.model.TransactionKind
import com.example.expensetracker.data.repository.AccountRepository
import com.example.expensetracker.data.repository.ImportedTransactionOutcome
import com.example.expensetracker.data.repository.TransactionRepository
import com.example.expensetracker.data.upi.ReceiptDateTime
import com.example.expensetracker.data.upi.UpiSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.TimeZone

data class PaymentReviewUiState(
    val loading: Boolean = true,
    val item: PaymentShareQueueEntity? = null,
    val accounts: List<AccountEntity> = emptyList(),
    val categories: List<CategoryEntity> = emptyList(),
    val amount: String = "",
    val party: String = "",
    val note: String = "",
    val datetime: String = "",
    val utr: String = "",
    val accountId: Long? = null,
    val categoryId: Long? = null,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val error: String? = null,
)

class PaymentReviewViewModel(
    private val queueId: String,
    private val queueDao: PaymentShareQueueDao,
    private val accountDao: AccountDao,
    private val categoryDao: CategoryDao,
    private val accountRepository: AccountRepository,
    private val transactionRepository: TransactionRepository,
) : ViewModel() {
    private val mutableUiState = MutableStateFlow(PaymentReviewUiState())
    val uiState = mutableUiState.asStateFlow()

    init {
        viewModelScope.launch {
            val item = queueDao.getById(queueId)
            val accounts = accountDao.observeAll().first()
            val categories = categoryDao.observeAll().first()
            mutableUiState.value = PaymentReviewUiState(
                loading = false,
                item = item,
                accounts = accounts,
                categories = categories,
                amount = item?.amountMajor?.let(::formatAmount).orEmpty(),
                party = item?.party.orEmpty(),
                note = item?.note.orEmpty(),
                datetime = item?.datetime.orEmpty(),
                utr = item?.utr.orEmpty(),
                accountId = item?.selectedAccountId ?: accounts.singleOrNull { it.id == 1L }?.id,
                categoryId = item?.selectedCategoryId ?: categories.firstOrNull { it.id == 1L }?.id,
            )
        }
    }

    fun onAmountChanged(value: String) = mutableUiState.update { it.copy(amount = value, error = null) }
    fun onPartyChanged(value: String) = mutableUiState.update { it.copy(party = value, error = null) }
    fun onNoteChanged(value: String) = mutableUiState.update { it.copy(note = value, error = null) }
    fun onDatetimeChanged(value: String) = mutableUiState.update { it.copy(datetime = value, error = null) }
    fun onUtrChanged(value: String) = mutableUiState.update { it.copy(utr = value, error = null) }
    fun onAccountChanged(value: Long) = mutableUiState.update { it.copy(accountId = value, error = null) }
    fun onCategoryChanged(value: Long) = mutableUiState.update { it.copy(categoryId = value, error = null) }

    fun save() {
        val state = mutableUiState.value
        val item = state.item ?: return
        val amount = state.amount.replace(",", "").toBigDecimalOrNull()
        if (amount == null || amount <= java.math.BigDecimal.ZERO || amount.scale().coerceAtLeast(0) > 2) {
            mutableUiState.update { it.copy(error = "payment_review_error_amount") }
            return
        }
        val selectedAccount = state.accounts.firstOrNull { it.id == state.accountId }
        val selectedCategory = state.categories.firstOrNull { it.id == state.categoryId }
        if (selectedAccount == null || selectedCategory == null) {
            mutableUiState.update { it.copy(error = "payment_review_error_selection") }
            return
        }
        val datetimeMillis = ReceiptDateTime.parse(state.datetime)
        if (datetimeMillis == null) {
            mutableUiState.update { it.copy(error = "payment_review_error_datetime") }
            return
        }
        mutableUiState.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = datetimeMillis }
            val transaction = Transaction(
                amountCents = amount.movePointRight(2).longValueExact(),
                note = state.note.ifBlank { state.party },
                categoryId = selectedCategory.id,
                accountId = selectedAccount.id,
                kind = if (item.direction == "credit" || item.kind == "reward") TransactionKind.INCOME else TransactionKind.EXPENSE,
                upiReference = state.utr.filter(Char::isDigit).takeIf { it.length == 12 },
                dedupKey = dedupKey(item, state.utr),
                source = when (item.app) {
                    "phonepe" -> UpiSource.PHONEPE
                    "gpay" -> UpiSource.GPAY
                    else -> UpiSource.OTHER_UPI
                },
                payee = state.party.ifBlank { null },
                categoryName = selectedCategory.name,
                categoryEmoji = selectedCategory.emoji,
                utcDay = utc.get(Calendar.DAY_OF_MONTH),
                utcMonth = utc.get(Calendar.MONTH) + 1,
                utcYear = utc.get(Calendar.YEAR),
                localTimestampMs = utc.timeInMillis,
            )
            if (!accountRepository.canSave(transaction)) {
                mutableUiState.update { it.copy(saving = false, error = "payment_review_error_balance") }
                return@launch
            }
            when (val result = transactionRepository.saveImported(transaction)) {
                is ImportedTransactionOutcome.Saved -> {
                    queueDao.update(item.copy(
                        status = "SAVED",
                        amountMajor = amount.toDouble(),
                        party = state.party,
                        note = state.note,
                        datetime = state.datetime,
                        utr = transaction.upiReference,
                        dedupKey = transaction.dedupKey,
                        selectedAccountId = selectedAccount.id,
                        selectedCategoryId = selectedCategory.id,
                        transactionId = result.transactionId,
                        needsReview = false,
                        reviewReasons = "",
                        imagePath = null,
                        updatedAtMillis = System.currentTimeMillis(),
                    ))
                    item.imagePath?.let { java.io.File(it).delete() }
                    mutableUiState.update { it.copy(saving = false, saved = true) }
                }
                is ImportedTransactionOutcome.Duplicate -> {
                    queueDao.update(item.copy(
                        status = "DUPLICATE",
                        amountMajor = amount.toDouble(),
                        utr = transaction.upiReference,
                        dedupKey = transaction.dedupKey,
                        transactionId = result.transactionId,
                        selectedAccountId = selectedAccount.id,
                        selectedCategoryId = selectedCategory.id,
                        needsReview = false,
                        reviewReasons = "",
                        imagePath = null,
                        updatedAtMillis = System.currentTimeMillis(),
                    ))
                    item.imagePath?.let { java.io.File(it).delete() }
                    mutableUiState.update { it.copy(saving = false, saved = true) }
                }
            }
        }
    }

    private fun dedupKey(item: PaymentShareQueueEntity, rawUtr: String): String? {
        val utr = rawUtr.filter(Char::isDigit).takeIf { it.length == 12 }
        val app = item.app ?: "unknown"
        return when {
            utr != null -> "$app:utr:$utr"
            !item.phonepeTxId.isNullOrBlank() -> "$app:tx:${item.phonepeTxId}"
            !item.gpayTxId.isNullOrBlank() -> "$app:gpay:${item.gpayTxId}"
            else -> null
        }
    }

    class Factory(
        private val queueId: String,
        private val queueDao: PaymentShareQueueDao,
        private val accountDao: AccountDao,
        private val categoryDao: CategoryDao,
        private val accountRepository: AccountRepository,
        private val transactionRepository: TransactionRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            PaymentReviewViewModel(queueId, queueDao, accountDao, categoryDao, accountRepository, transactionRepository) as T
    }

    private companion object {
        fun formatAmount(value: Double): String = java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
    }
}
