package com.example.expensetracker

import com.example.expensetracker.util.MoneyFormatter
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

class MoneyFormatterTest {

    private val us = Locale.US

    @Test
    fun `formats whole dollars`() {
        assertEquals("$10.00", MoneyFormatter.format(1000L, us))
    }

    @Test
    fun `formats cents with padding`() {
        assertEquals("$0.05", MoneyFormatter.format(5L, us))
    }

    @Test
    fun `formats negative amount`() {
        assertEquals("-$5.50", MoneyFormatter.format(-550L, us))
    }

    @Test
    fun `formats zero`() {
        assertEquals("$0.00", MoneyFormatter.format(0L, us))
    }

    @Test
    fun `formatSigned adds plus for positive`() {
        assertEquals("+$1.00", MoneyFormatter.formatSigned(100L, us))
    }

    @Test
    fun `formatSigned adds minus for negative`() {
        assertEquals("-$1.00", MoneyFormatter.formatSigned(-100L, us))
    }
}
