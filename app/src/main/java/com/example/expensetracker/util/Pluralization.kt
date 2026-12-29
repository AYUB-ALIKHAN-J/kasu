package com.example.expensetracker.util

fun formatPluralCount(count: Int, singular: String, plural: String): String =
    "$count ${if (count == 1) singular else plural}"