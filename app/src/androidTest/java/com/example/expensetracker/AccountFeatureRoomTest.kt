package com.example.expensetracker

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.expensetracker.data.db.AccountEntity
import com.example.expensetracker.data.db.AppDatabase
import com.example.expensetracker.data.db.CategoryEntity
import com.example.expensetracker.data.db.TransactionEntity
import com.example.expensetracker.data.repository.AccountRepository
import com.example.expensetracker.data.repository.TransactionRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

@RunWith(AndroidJUnit4::class)
class AccountFeatureRoomTest {
    private lateinit var db: AppDatabase
    private lateinit var accountRepository: AccountRepository
    private lateinit var transactionRepository: TransactionRepository

    @Before
    fun setup() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries().build()
        runBlocking {
            db.categoryDao().insert(
                CategoryEntity(id = AppDatabase.OTHER_CATEGORY_ID, name = "Other", emoji = "📦", isSeeded = true),
            )
            db.accountDao().insert(
                AccountEntity(
                    id = AppDatabase.DEFAULT_CASH_ACCOUNT_ID,
                    name = "Cash",
                    type = "CASH",
                    openingBalancePaise = 0,
                    allowNegative = true,
                    createdAtMillis = 0,
                ),
            )
        }
        transactionRepository = TransactionRepository(db.transactionDao())
        accountRepository = AccountRepository(db.accountDao(), transactionRepository)
    }

    @After
    fun teardown() = db.close()

    @Test
    fun transfersConserveTotalAndAreExcludedFromHomeIncomeAndSpending() = runBlocking {
        db.accountDao().insert(account(2, "Bank", "BANK", opening = 10_000, allowNegative = false))
        db.accountDao().insert(account(3, "Wallet", "UPI_WALLET", opening = 5_000, allowNegative = false))
        insertTransaction(amount = 1_000, accountId = 2, kind = "EXPENSE")
        insertTransaction(amount = 2_000, accountId = 3, kind = "INCOME")
        insertTransaction(amount = 3_000, accountId = 2, kind = "TRANSFER", transferToAccountId = 3)

        val balances = accountRepository.balances.first()

        assertEquals(6_000, balances.single { it.account.id == 2L }.balancePaise)
        assertEquals(10_000, balances.single { it.account.id == 3L }.balancePaise)
        assertEquals(16_000, accountRepository.totalBalancePaise.first())
        assertEquals(1_000, transactionRepository.monthTotal(2025, 1).first())
        assertEquals(2_000, transactionRepository.monthIncomeTotal(2025, 1).first())
    }

    @Test
    fun deletionIsBlockedForAccountsReferencedByTransactionsOrTransfers() = runBlocking {
        db.accountDao().insert(account(2, "Bank", "BANK", 10_000, false))
        db.accountDao().insert(account(3, "Wallet", "UPI_WALLET", 0, false))
        db.accountDao().insert(account(4, "Unused", "CASH", 0, true))
        insertTransaction(amount = 500, accountId = 2, kind = "TRANSFER", transferToAccountId = 3)

        assertFalse(accountRepository.delete(2))
        assertFalse(accountRepository.delete(3))
        assertTrue(accountRepository.delete(4))
    }

    private suspend fun insertTransaction(
        amount: Long,
        accountId: Long,
        kind: String,
        transferToAccountId: Long? = null,
    ) {
        db.transactionDao().insert(
            TransactionEntity(
                amountCents = amount,
                note = "Test",
                categoryId = AppDatabase.OTHER_CATEGORY_ID,
                accountId = accountId,
                kind = kind,
                transferToAccountId = transferToAccountId,
                utcDay = 1,
                utcMonth = 1,
                utcYear = 2025,
                localTimestampMs = amount,
            ),
        )
    }

    private fun account(
        id: Long,
        name: String,
        type: String,
        opening: Long,
        allowNegative: Boolean,
    ) = AccountEntity(
        id = id,
        name = name,
        type = type,
        openingBalancePaise = opening,
        allowNegative = allowNegative,
        createdAtMillis = id,
    )
}
