package com.example.expensetracker.ui.transactions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.expensetracker.data.model.Transaction
import com.example.expensetracker.data.repository.CategoryRepository
import com.example.expensetracker.data.repository.TransactionRepository
import com.example.expensetracker.util.MoneyFormatter
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.TimeZone

data class TransactionGroup(
    val label: String,
    val items: List<Transaction>,
)

data class TransactionsUiState(
    val groups: List<TransactionGroup> = emptyList(),
    val isLoading: Boolean = true,
)

class TransactionsViewModel(
    private val transactionRepo: TransactionRepository,
    private val categoryRepo: CategoryRepository,
) : ViewModel() {

    val uiState: StateFlow<TransactionsUiState> = transactionRepo.transactions
        .combine(categoryRepo.categories) { txns, _ -> txns }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = null,
        )
        .let { flow ->
            combine(flow, categoryRepo.categories) { txns, _ ->
                if (txns == null) {
                    TransactionsUiState(isLoading = true)
                } else {
                    TransactionsUiState(
                        groups = txns.groupByDay(),
                        isLoading = false,
                    )
                }
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = TransactionsUiState(),
            )
        }

    fun delete(id: Long) {
        viewModelScope.launch { transactionRepo.delete(id) }
    }

    class Factory(
        private val transactionRepo: TransactionRepository,
        private val categoryRepo: CategoryRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            TransactionsViewModel(transactionRepo, categoryRepo) as T
    }
}

private fun List<Transaction>.groupByDay(): List<TransactionGroup> {
    val todayCal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
    val todayDay = todayCal.get(Calendar.DAY_OF_YEAR)
    val todayYear = todayCal.get(Calendar.YEAR)
    todayCal.add(Calendar.DAY_OF_YEAR, -1)
    val yesterdayDay = todayCal.get(Calendar.DAY_OF_YEAR)
    val yesterdayYear = todayCal.get(Calendar.YEAR)

    return groupBy { it.utcDay + it.utcYear * 1000 }
        .entries
        .sortedByDescending { it.key }
        .map { (_, items) ->
            val first = items.first()
            val label = when {
                first.utcDay == todayDay && first.utcYear == todayYear -> "Today"
                first.utcDay == yesterdayDay && first.utcYear == yesterdayYear -> "Yesterday"
                else -> "%02d/%02d/%d".format(
                    first.utcDay % 31 + 1, first.utcMonth, first.utcYear
                )
            }
            TransactionGroup(label = label, items = items)
        }
}
