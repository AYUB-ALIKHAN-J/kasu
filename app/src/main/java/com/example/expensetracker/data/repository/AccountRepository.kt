package com.example.expensetracker.data.repository

import com.example.expensetracker.data.db.AccountDao
import com.example.expensetracker.data.db.AccountEntity
import com.example.expensetracker.data.model.Account
import com.example.expensetracker.data.model.AccountBalance
import com.example.expensetracker.data.model.AccountType
import com.example.expensetracker.data.model.Transaction
import com.example.expensetracker.data.model.TransactionKind
import com.example.expensetracker.data.prefs.AccountPreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

class AccountRepository(
    private val dao: AccountDao?,
    private val transactionRepository: TransactionRepository,
    private val preference: AccountPreference? = null,
) {
    val accounts: Flow<List<Account>> = dao?.observeAll()?.map { rows ->
        rows.map { it.toDomain() }
    } ?: flowOf(listOf(defaultCashAccount()))

    val lastUsedAccountId: Flow<Long?> = preference?.lastUsedAccountId ?: flowOf(null)

    val balances: Flow<List<AccountBalance>> = combine(accounts, transactionRepository.transactions) { list, transactions ->
        AccountLedger.balances(list, transactions)
    }

    val totalBalancePaise: Flow<Long> = balances.map(AccountLedger::totalBalance)

    suspend fun save(account: Account): Long {
        val entity = account.toEntity()
        return when {
            dao == null -> account.id
            account.id == 0L -> dao.insert(entity)
            else -> {
                dao.update(entity)
                account.id
            }
        }
    }

    /** Returns false if the account is missing or any transaction references it. */
    suspend fun delete(accountId: Long): Boolean {
        val accountDao = dao ?: return false
        return accountDao.deleteIfUnused(accountId)
    }

    suspend fun rememberLastUsedAccount(accountId: Long) {
        preference?.setLastUsedAccountId(accountId)
    }

    suspend fun canSave(transaction: Transaction, excludingTransactionId: Long = 0L): Boolean {
        val accountList = accounts.first()
        val accountById = accountList.associateBy(Account::id)
        val fromAccount = accountById[transaction.accountId] ?: return false
        if (transaction.kind == TransactionKind.TRANSFER) {
            val destinationId = transaction.transferToAccountId ?: return false
            if (destinationId == transaction.accountId || accountById[destinationId] == null) return false
        } else if (transaction.transferToAccountId != null) {
            return false
        }

        val existing = transactionRepository.transactions.first()
            .filterNot { excludingTransactionId != 0L && it.id == excludingTransactionId }
        val projected = AccountLedger.balances(accountList, existing + transaction)
            .associate { it.account.id to it.balancePaise }
        val projectedFrom = projected[transaction.accountId] ?: return false
        val decreasesBalance = transaction.kind == TransactionKind.EXPENSE || transaction.kind == TransactionKind.TRANSFER
        return !decreasesBalance || fromAccount.allowNegative || projectedFrom >= 0L
    }

    private fun AccountEntity.toDomain() = Account(
        id = id,
        name = name,
        type = runCatching { AccountType.valueOf(type) }.getOrDefault(AccountType.CASH),
        openingBalancePaise = openingBalancePaise,
        lastFourDigits = lastFourDigits,
        allowNegative = allowNegative,
        createdAtMillis = createdAtMillis,
    )

    private fun Account.toEntity() = AccountEntity(
        id = id,
        name = name.trim(),
        type = type.name,
        openingBalancePaise = openingBalancePaise,
        lastFourDigits = lastFourDigits?.filter(Char::isDigit)?.takeLast(4)?.ifBlank { null },
        allowNegative = allowNegative,
        createdAtMillis = createdAtMillis,
    )

    private fun defaultCashAccount() = Account(
        id = 1L,
        name = "Cash",
        type = AccountType.CASH,
        openingBalancePaise = 0L,
        allowNegative = true,
    )
}