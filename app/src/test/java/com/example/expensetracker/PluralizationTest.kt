package com.example.expensetracker

import com.example.expensetracker.util.formatPluralCount
import kotlin.test.Test
import kotlin.test.assertEquals

class PluralizationTest {
    @Test
    fun `uses singular form for one`() {
        assertEquals("1 transaction", formatPluralCount(1, "transaction", "transactions"))
    }

    @Test
    fun `uses plural form for zero and multiple counts`() {
        assertEquals("0 transactions", formatPluralCount(0, "transaction", "transactions"))
        assertEquals("12 transactions", formatPluralCount(12, "transaction", "transactions"))
    }
}