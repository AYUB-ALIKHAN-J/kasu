package com.example.expensetracker.data.model

data class Transaction(
    val id: Long = 0,
    val amountCents: Long,
    val note: String,
    val categoryId: Long,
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
