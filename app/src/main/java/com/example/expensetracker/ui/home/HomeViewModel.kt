package com.example.expensetracker.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.expensetracker.data.model.AccountBalance
import com.example.expensetracker.data.model.Transaction
import com.example.expensetracker.data.model.TransactionKind
import com.example.expensetracker.data.repository.AccountLedger
import com.example.expensetracker.data.repository.AccountRepository
import com.example.expensetracker.data.repository.TransactionRepository
import com.example.expensetracker.data.upi.UpiShareQueueItem
import com.example.expensetracker.data.upi.UpiShareQueueStatus
import com.example.expensetracker.data.upi.UpiShareQueueStore
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.math.BigInteger
import java.util.Calendar

data class HomeUiState(
    val monthTotalCents: Long = 0L,
    val monthIncomeCents: Long = 0L,
    val monthTransactionCount: Int = 0,
    val largestTransactionCents: Long? = null,
    val recentTransactions: List<Transaction> = emptyList(),
    val accountBalances: List<AccountBalance> = emptyList(),
    val totalBalancePaise: Long = 0L,
    val isLoading: Boolean = true,
    val upiQueueItems: List<UpiShareQueueItem> = emptyList(),
    val needsReviewCount: Int = 0,
)

class HomeViewModel(
    repo: TransactionRepository,
    accountRepository: AccountRepository,
    private val queueStore: UpiShareQueueStore,
) : ViewModel() {

    private val cal = Calendar.getInstance()
    private val year = cal.get(Calendar.YEAR)
    private val month = cal.get(Calendar.MONTH) + 1

    val uiState: StateFlow<HomeUiState> = combine(
        repo.monthTotal(year, month),
        repo.monthIncomeTotal(year, month),
        repo.transactions,
        accountRepository.balances,
        queueStore.items,
    ) { total, income, txns, balances, queueItems ->
        val monthTransactions = txns.filter { it.utcYear == year && it.utcMonth == month }
        HomeUiState(
            monthTotalCents = total,
            monthIncomeCents = income,
            monthTransactionCount = monthTransactions.size,
            largestTransactionCents = monthTransactions
                .filter { it.kind != TransactionKind.TRANSFER }
                .maxByOrNull { BigInteger.valueOf(it.amountCents).abs() }
                ?.amountCents,
            recentTransactions = txns.take(5),
            accountBalances = balances,
            totalBalancePaise = AccountLedger.totalBalance(balances),
            isLoading = false,
            upiQueueItems = queueItems,
            needsReviewCount = queueItems.count { it.status == UpiShareQueueStatus.NEEDS_REVIEW },
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState(),
    )

    fun dismissQueueItem(item: UpiShareQueueItem) {
        dismissQueueItem(item.id)
    }

    fun dismissQueueItem(id: String) {
        viewModelScope.launch { queueStore.dismiss(id) }
    }

    class Factory(
        private val repo: TransactionRepository,
        private val accountRepository: AccountRepository,
        private val queueStore: UpiShareQueueStore,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            HomeViewModel(repo, accountRepository, queueStore) as T
    }
}
