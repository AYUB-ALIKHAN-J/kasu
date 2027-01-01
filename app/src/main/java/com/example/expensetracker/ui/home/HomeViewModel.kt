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
)

class HomeViewModel(
    private val repo: TransactionRepository,
    accountRepository: AccountRepository,
) : ViewModel() {

    private val cal = Calendar.getInstance()
    private val year = cal.get(Calendar.YEAR)
    private val month = cal.get(Calendar.MONTH) + 1

    val uiState: StateFlow<HomeUiState> = combine(
        repo.monthTotal(year, month),
        repo.monthIncomeTotal(year, month),
        repo.transactions,
        accountRepository.balances,
    ) { total, income, txns, balances ->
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
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState(),
    )

    class Factory(
        private val repo: TransactionRepository,
        private val accountRepository: AccountRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            HomeViewModel(repo, accountRepository) as T
    }
}
