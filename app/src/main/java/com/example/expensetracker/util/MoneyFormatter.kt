package com.example.expensetracker.util

import java.util.Currency
import java.util.Locale

object MoneyFormatter {

    fun format(cents: Long, locale: Locale = Locale.getDefault()): String {
        val currency = Currency.getInstance(locale)
        val symbol = currency.symbol
        val negative = cents < 0
        val abs = Math.abs(cents)
        val whole = abs / 100
        val fraction = abs % 100
        val formatted = "$symbol$whole.${fraction.toString().padStart(2, '0')}"
        return if (negative) "-$formatted" else formatted
    }

    /** Returns the absolute value formatted, prefixed with a sign character. */
    fun formatSigned(cents: Long, locale: Locale = Locale.getDefault()): String {
        val sign = if (cents >= 0) "+" else "-"
        return "$sign${format(Math.abs(cents), locale)}"
    }
}
