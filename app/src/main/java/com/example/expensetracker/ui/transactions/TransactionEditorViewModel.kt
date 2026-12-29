package com.example.expensetracker.ui.transactions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.expensetracker.data.db.AppDatabase
import com.example.expensetracker.data.model.Category
import com.example.expensetracker.data.model.Transaction
import com.example.expensetracker.data.repository.CategoryRepository
import com.example.expensetracker.data.repository.TransactionRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    val utcDay: Int = 0,
    val utcMonth: Int = 1,
    val utcYear: Int = 2024,
    val isSaving: Boolean = false,
    val saved: Boolean = false,
)

class TransactionEditorViewModel(
    private val transactionRepo: TransactionRepository,
    categoryRepo: CategoryRepository,
    private val editId: Long = 0L,
) : ViewModel() {

    val categories: StateFlow<List<Category>> = categoryRepo.categories.stateIn(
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
                            amountText = BigDecimal.valueOf(tx.amountCents, 2).toPlainString(),
                            note = tx.note,
                            selectedCategoryId = tx.categoryId,
                            utcDay = tx.utcDay,
                            utcMonth = tx.utcMonth,
                            utcYear = tx.utcYear,
                        )
                    }
                }
            }
        }
    }

    fun onAmountChange(v: String) = _state.update { it.copy(amountText = v) }
    fun onNoteChange(v: String) = _state.update { it.copy(note = v) }
    fun onCategoryChange(id: Long) = _state.update { it.copy(selectedCategoryId = id) }
    fun onDateChange(utcDay: Int, utcMonth: Int, utcYear: Int) =
        _state.update { it.copy(utcDay = utcDay, utcMonth = utcMonth, utcYear = utcYear) }

    fun save() {
        val s = _state.value
        val cents = parsePaise(s.amountText) ?: return
        _state.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            try {
                transactionRepo.save(
                    Transaction(
                        id = editId,
                        amountCents = cents,
                        note = s.note.trim(),
                        categoryId = s.selectedCategoryId,
                        categoryName = "",
                        categoryEmoji = "",
                        utcDay = s.utcDay,
                        utcMonth = s.utcMonth,
                        utcYear = s.utcYear,
                        localTimestampMs = System.currentTimeMillis(),
                    )
                )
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
        private val editId: Long = 0L,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            TransactionEditorViewModel(transactionRepo, categoryRepo, editId) as T
    }
}
