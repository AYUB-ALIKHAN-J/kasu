package com.example.expensetracker.data.model

import com.example.expensetracker.data.upi.UpiSource

data class Transaction(
    val id: Long = 0,
    val amountCents: Long,
    val note: String,
    val categoryId: Long,
    val accountId: Long = 1L,
    val kind: TransactionKind = TransactionKind.EXPENSE,
    val transferToAccountId: Long? = null,
    val upiReference: String? = null,
    val dedupKey: String? = null,
    val source: UpiSource? = null,
    val payee: String? = null,
    val categoryName: String,
    val categoryEmoji: String,
    /** UTC epoch-day (days since 1970-01-01) */
    val utcDay: Int,
    /** UTC month-of-year 1..12 */
    val utcMonth: Int,
    /** UTC year */
    val utcYear: Int,
    /** Local epoch-millis for display ordering within a day */
    val localTimestampMs: Long,
)
