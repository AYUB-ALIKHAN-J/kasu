package com.example.expensetracker.data.repository

import com.example.expensetracker.data.model.Account
import com.example.expensetracker.data.model.AccountBalance
import com.example.expensetracker.data.model.Transaction
import com.example.expensetracker.data.model.TransactionKind

object AccountLedger {
    fun balances(accounts: List<Account>, transactions: List<Transaction>): List<AccountBalance> {
        val balances = accounts.associate { it.id to it.openingBalancePaise }.toMutableMap()

        transactions.forEach { transaction ->
            val amount = transaction.amountCents.positivePaise()
            when (transaction.kind) {
                TransactionKind.EXPENSE -> balances.decrease(transaction.accountId, amount)
                TransactionKind.INCOME -> balances.increase(transaction.accountId, amount)
                TransactionKind.TRANSFER -> {
                    balances.decrease(transaction.accountId, amount)
                    transaction.transferToAccountId?.let { balances.increase(it, amount) }
                }
            }
        }

        return accounts.map { account ->
            AccountBalance(account, balances[account.id] ?: account.openingBalancePaise)
        }
    }

    fun totalBalance(balances: List<AccountBalance>): Long = balances.fold(0L) { total, balance ->
        Math.addExact(total, balance.balancePaise)
    }

    private fun Long.positivePaise(): Long = if (this < 0) Math.negateExact(this) else this

    private fun MutableMap<Long, Long>.decrease(accountId: Long, amount: Long) {
        this[accountId]?.let { this[accountId] = Math.subtractExact(it, amount) }
    }

    private fun MutableMap<Long, Long>.increase(accountId: Long, amount: Long) {
        this[accountId]?.let { this[accountId] = Math.addExact(it, amount) }
    }
}