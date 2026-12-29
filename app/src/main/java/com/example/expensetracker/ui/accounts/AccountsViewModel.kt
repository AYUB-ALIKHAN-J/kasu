package com.example.expensetracker.ui.accounts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.expensetracker.data.model.Account
import com.example.expensetracker.data.model.AccountBalance
import com.example.expensetracker.data.repository.AccountRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AccountsUiState(
    val accounts: List<AccountBalance> = emptyList(),
    val deletionBlocked: Boolean = false,
)

class AccountsViewModel(private val repository: AccountRepository) : ViewModel() {
    val accounts: StateFlow<List<AccountBalance>> = repository.balances.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    private val _deletionBlocked = MutableStateFlow(false)
    val deletionBlocked: StateFlow<Boolean> = _deletionBlocked.asStateFlow()

    fun save(account: Account) {
        viewModelScope.launch { repository.save(account) }
    }

    fun delete(accountId: Long) {
        viewModelScope.launch {
            _deletionBlocked.value = !repository.delete(accountId)
        }
    }

    fun clearDeletionWarning() {
        _deletionBlocked.value = false
    }

    class Factory(private val repository: AccountRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            AccountsViewModel(repository) as T
    }
}