package com.example.expensetracker.data.model

enum class AccountType(val defaultAllowNegative: Boolean) {
    BANK(defaultAllowNegative = false),
    UPI_WALLET(defaultAllowNegative = false),
    CASH(defaultAllowNegative = true),
    CREDIT_CARD(defaultAllowNegative = true),
}

enum class TransactionKind {
    EXPENSE,
    INCOME,
    TRANSFER,
}

data class Account(
    val id: Long = 0,
    val name: String,
    val type: AccountType,
    val openingBalancePaise: Long,
    val lastFourDigits: String? = null,
    val allowNegative: Boolean = type.defaultAllowNegative,
    val createdAtMillis: Long = 0,
)

data class AccountBalance(
    val account: Account,
    val balancePaise: Long,
)