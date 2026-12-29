package com.example.expensetracker

import com.example.expensetracker.data.model.Account
import com.example.expensetracker.data.model.AccountType
import com.example.expensetracker.data.model.Transaction
import com.example.expensetracker.data.model.TransactionKind
import com.example.expensetracker.data.repository.AccountLedger
import kotlin.test.Test
import kotlin.test.assertEquals

class AccountLedgerTest {
    @Test
    fun transferChangesPerAccountBalancesButNotTheOverallTotal() {
        val bank = Account(
            id = 1,
            name = "Bank",
            type = AccountType.BANK,
            openingBalancePaise = 10_000,
        )
        val wallet = Account(
            id = 2,
            name = "Wallet",
            type = AccountType.UPI_WALLET,
            openingBalancePaise = 5_000,
        )
        val transactions = listOf(
            transaction(id = 1, amount = 1_000, accountId = 1, kind = TransactionKind.EXPENSE),
            transaction(id = 2, amount = 2_000, accountId = 2, kind = TransactionKind.INCOME),
            transaction(
                id = 3,
                amount = 3_000,
                accountId = 1,
                kind = TransactionKind.TRANSFER,
                transferToAccountId = 2,
            ),
        )

        val balances = AccountLedger.balances(listOf(bank, wallet), transactions)

        assertEquals(6_000, balances.single { it.account.id == 1L }.balancePaise)
        assertEquals(10_000, balances.single { it.account.id == 2L }.balancePaise)
        assertEquals(16_000, AccountLedger.totalBalance(balances))
    }

    private fun transaction(
        id: Long,
        amount: Long,
        accountId: Long,
        kind: TransactionKind,
        transferToAccountId: Long? = null,
    ) = Transaction(
        id = id,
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
        localTimestampMs = id,
    )
}
