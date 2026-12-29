package com.example.expensetracker.data.repository

import java.util.Locale

fun normalizePayeeName(payee: String): String = payee
    .trim()
    .lowercase(Locale.ROOT)
    .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
    .replace(Regex("\\s+"), " ")
