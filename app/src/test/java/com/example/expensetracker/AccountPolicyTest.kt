package com.example.expensetracker

import com.example.expensetracker.data.db.AccountDao
import com.example.expensetracker.data.db.AccountEntity
import com.example.expensetracker.data.model.AccountType
import com.example.expensetracker.data.model.Transaction
import com.example.expensetracker.data.model.TransactionKind
import com.example.expensetracker.data.repository.AccountRepository
import com.example.expensetracker.data.repository.TransactionRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AccountPolicyTest {
    private val transactionRepository = TransactionRepository(null)
    private val accountRepository = AccountRepository(
        dao = MemoryAccountDao(
            listOf(
                account(id = 1, type = AccountType.BANK, opening = 10_000, allowNegative = false),
                account(id = 2, type = AccountType.CASH, opening = 0, allowNegative = true),
            ),
        ),
        transactionRepository = transactionRepository,
    )

    @Test
    fun nonNegativeBankRejectsOverspendingButCashAllowsIt() = runBlocking {
        assertFalse(accountRepository.canSave(transaction(1, TransactionKind.EXPENSE, 10_001)))
        assertTrue(accountRepository.canSave(transaction(2, TransactionKind.EXPENSE, 10_001)))
    }

    @Test
    fun transferRequiresDifferentAccountsAndSufficientSourceBalance() = runBlocking {
        assertTrue(
            accountRepository.canSave(
                transaction(1, TransactionKind.TRANSFER, 5_000, transferToAccountId = 2),
            ),
        )
        assertFalse(
            accountRepository.canSave(
                transaction(1, TransactionKind.TRANSFER, 10_001, transferToAccountId = 2),
            ),
        )
        assertFalse(
            accountRepository.canSave(
                transaction(1, TransactionKind.TRANSFER, 1_000, transferToAccountId = 1),
            ),
        )
    }

    @Test
    fun accountTypeDefaultsMatchTheRequestedPolicy() {
        assertFalse(AccountType.BANK.defaultAllowNegative)
        assertFalse(AccountType.UPI_WALLET.defaultAllowNegative)
        assertTrue(AccountType.CASH.defaultAllowNegative)
    }

    private fun transaction(
        accountId: Long,
        kind: TransactionKind,
        amount: Long,
        transferToAccountId: Long? = null,
    ) = Transaction(
        amountCents = amount,
        note = "",
        categoryId = 1,
        accountId = accountId,
        kind = kind,
        transferToAccountId = transferToAccountId,
        categoryName = "Other",
        categoryEmoji = "📦",
        utcDay = 1,
        utcMonth = 1,
        utcYear = 2025,
        localTimestampMs = 0,
    )

    private fun account(id: Long, type: AccountType, opening: Long, allowNegative: Boolean) = AccountEntity(
        id = id,
        name = type.name,
        type = type.name,
        openingBalancePaise = opening,
        allowNegative = allowNegative,
        createdAtMillis = id,
    )

    private class MemoryAccountDao(initial: List<AccountEntity>) : AccountDao {
        private val rows = MutableStateFlow(initial)

        override fun observeAll(): Flow<List<AccountEntity>> = rows
        override suspend fun getById(id: Long): AccountEntity? = rows.value.firstOrNull { it.id == id }
        override suspend fun insert(account: AccountEntity): Long {
            rows.value = rows.value + account
            return account.id
        }
        override suspend fun update(account: AccountEntity) {
            rows.value = rows.value.map { if (it.id == account.id) account else it }
        }
        override suspend fun deleteById(id: Long) {
            rows.value = rows.value.filterNot { it.id == id }
        }
        override suspend fun countTransactions(id: Long): Int = 0
        override suspend fun countAccounts(): Int = rows.value.size
    }
}
