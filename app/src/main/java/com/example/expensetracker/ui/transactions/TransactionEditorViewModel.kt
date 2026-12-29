package com.example.expensetracker.ui.transactions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.expensetracker.data.db.AppDatabase
import com.example.expensetracker.data.model.Account
import com.example.expensetracker.data.model.Category
import com.example.expensetracker.data.model.Transaction
import com.example.expensetracker.data.model.TransactionKind
import com.example.expensetracker.data.upi.UpiSource
import com.example.expensetracker.data.repository.AccountRepository
import com.example.expensetracker.data.repository.CategoryRepository
import com.example.expensetracker.data.repository.TransactionRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Calendar
import java.util.TimeZone

data class EditorUiState(
    val amountText: String = "",
    val note: String = "",
    val selectedCategoryId: Long = AppDatabase.OTHER_CATEGORY_ID,
    val selectedKind: TransactionKind = TransactionKind.EXPENSE,
    val selectedAccountId: Long = AppDatabase.DEFAULT_CASH_ACCOUNT_ID,
    val transferToAccountId: Long? = null,
    val upiReference: String? = null,
    val source: UpiSource? = null,
    val payee: String? = null,
    val utcDay: Int = 0,
    val utcMonth: Int = 1,
    val utcYear: Int = 2024,
    val isSaving: Boolean = false,
    val saved: Boolean = false,
    val saveError: EditorSaveError? = null,
)

enum class EditorSaveError {
    INVALID_AMOUNT,
    ACCOUNT_REQUIRED,
    INVALID_TRANSFER,
    INSUFFICIENT_FUNDS,
}

class TransactionEditorViewModel(
    private val transactionRepo: TransactionRepository,
    categoryRepo: CategoryRepository,
    private val accountRepo: AccountRepository,
    private val editId: Long = 0L,
) : ViewModel() {

    val categories: StateFlow<List<Category>> = categoryRepo.categories.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    val accounts: StateFlow<List<Account>> = accountRepo.accounts.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    private val _state = MutableStateFlow(EditorUiState())
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    init {
        val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        _state.update {
            it.copy(
                utcDay = utcCal.get(Calendar.DAY_OF_YEAR),
                utcMonth = utcCal.get(Calendar.MONTH) + 1,
                utcYear = utcCal.get(Calendar.YEAR),
            )
        }
        if (editId != 0L) {
            viewModelScope.launch {
                transactionRepo.getById(editId)?.let { tx ->
                    _state.update { _ ->
                        EditorUiState(
                            amountText = BigDecimal.valueOf(tx.amountCents, 2).abs().toPlainString(),
                            note = tx.note,
                            selectedCategoryId = tx.categoryId,
                            selectedKind = tx.kind,
                            selectedAccountId = tx.accountId,
                            transferToAccountId = tx.transferToAccountId,
                            upiReference = tx.upiReference,
                            source = tx.source,
                            payee = tx.payee,
                            utcDay = tx.utcDay,
                            utcMonth = tx.utcMonth,
                            utcYear = tx.utcYear,
                        )
                    }
                }
            }
        } else {
            viewModelScope.launch {
                var initialized = false
                combine(accountRepo.accounts, accountRepo.lastUsedAccountId) { accountList, lastUsedId ->
                    accountList to lastUsedId
                }.collect { (accountList, lastUsedId) ->
                    if (!initialized && accountList.isNotEmpty()) {
                        val selectedId = lastUsedId?.takeIf { id -> accountList.any { it.id == id } }
                            ?: accountList.first().id
                        _state.update { it.copy(selectedAccountId = selectedId) }
                        initialized = true
                    }
                }
            }
        }
    }

    fun onAmountChange(v: String) = _state.update { it.copy(amountText = v, saveError = null) }
    fun onNoteChange(v: String) = _state.update { it.copy(note = v) }
    fun onCategoryChange(id: Long) = _state.update { it.copy(selectedCategoryId = id) }
    fun onKindChange(kind: TransactionKind) = _state.update { current ->
        val target = if (kind == TransactionKind.TRANSFER &&
            (current.transferToAccountId == null || current.transferToAccountId == current.selectedAccountId)
        ) {
            accounts.value.firstOrNull { it.id != current.selectedAccountId }?.id
        } else {
            current.transferToAccountId
        }
        current.copy(selectedKind = kind, transferToAccountId = target, saveError = null)
    }
    fun onAccountChange(id: Long) = _state.update { current ->
        val target = if (current.selectedKind == TransactionKind.TRANSFER &&
            (current.transferToAccountId == null || current.transferToAccountId == id)
        ) {
            accounts.value.firstOrNull { it.id != id }?.id
        } else {
            current.transferToAccountId
        }
        current.copy(selectedAccountId = id, transferToAccountId = target, saveError = null)
    }
    fun onTransferTargetChange(id: Long) = _state.update { it.copy(transferToAccountId = id, saveError = null) }
    fun onDateChange(utcDay: Int, utcMonth: Int, utcYear: Int) =
        _state.update { it.copy(utcDay = utcDay, utcMonth = utcMonth, utcYear = utcYear) }

    fun save() {
        val s = _state.value
        val cents = parsePaise(s.amountText)
        if (cents == null) {
            _state.update { it.copy(saveError = EditorSaveError.INVALID_AMOUNT) }
            return
        }
        if (cents <= 0L) {
            _state.update { it.copy(saveError = EditorSaveError.INVALID_AMOUNT) }
            return
        }
        _state.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            try {
                val transaction = Transaction(
                        id = editId,
                        amountCents = cents,
                        note = s.note.trim(),
                        categoryId = if (s.selectedKind == TransactionKind.TRANSFER) {
                            AppDatabase.OTHER_CATEGORY_ID
                        } else {
                            s.selectedCategoryId
                        },
                        accountId = s.selectedAccountId,
                        kind = s.selectedKind,
                        transferToAccountId = if (s.selectedKind == TransactionKind.TRANSFER) s.transferToAccountId else null,
                        upiReference = s.upiReference,
                        source = s.source,
                        payee = s.payee,
                        categoryName = "",
                        categoryEmoji = "",
                        utcDay = s.utcDay,
                        utcMonth = s.utcMonth,
                        utcYear = s.utcYear,
                        localTimestampMs = System.currentTimeMillis(),
                    )
                val accountList = accountRepo.accounts.first()
                val error = when {
                    accountList.none { it.id == s.selectedAccountId } -> EditorSaveError.ACCOUNT_REQUIRED
                    s.selectedKind == TransactionKind.TRANSFER &&
                        (s.transferToAccountId == null || s.transferToAccountId == s.selectedAccountId) ->
                        EditorSaveError.INVALID_TRANSFER
                    !accountRepo.canSave(transaction, excludingTransactionId = editId) ->
                        EditorSaveError.INSUFFICIENT_FUNDS
                    else -> null
                }
                if (error != null) {
                    _state.update { it.copy(isSaving = false, saveError = error) }
                    return@launch
                }
                transactionRepo.save(transaction)
                accountRepo.rememberLastUsedAccount(s.selectedAccountId)
                _state.update { it.copy(isSaving = false, saved = true) }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _state.update { it.copy(isSaving = false) }
            }
        }
    }

    private fun parsePaise(value: String): Long? = try {
        BigDecimal(value)
            .movePointRight(2)
            .setScale(0, RoundingMode.DOWN)
            .longValueExact()
    } catch (_: NumberFormatException) {
        null
    } catch (_: ArithmeticException) {
        null
    }

    class Factory(
        private val transactionRepo: TransactionRepository,
        private val categoryRepo: CategoryRepository,
        private val accountRepo: AccountRepository,
        private val editId: Long = 0L,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            TransactionEditorViewModel(transactionRepo, categoryRepo, accountRepo, editId) as T
    }
}
