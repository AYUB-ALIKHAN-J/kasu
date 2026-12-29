package com.example.expensetracker

import com.example.expensetracker.util.MoneyFormatter
import kotlin.test.Test
import kotlin.test.assertEquals

class MoneyFormatterTest {

    @Test
    fun `formats 250 rupees with two decimal places`() {
        assertEquals("₹250.00", MoneyFormatter.format(25_000L))
    }

    @Test
    fun `formats 1250 rupees with Indian digit grouping`() {
        assertEquals("₹1,250.00", MoneyFormatter.format(125_000L))
    }

    @Test
    fun `formats 125000 rupees and paise with Indian digit grouping`() {
        assertEquals("₹1,25,000.50", MoneyFormatter.format(12_500_050L))
    }

    @Test
    fun `formats zero as rupees`() {
        assertEquals("₹0", MoneyFormatter.format(0L))
    }

    @Test
    fun `formats a negative expense with minus sign before rupee symbol`() {
        assertEquals("-₹250.00", MoneyFormatter.format(-25_000L))
    }

    @Test
    fun `formatSigned adds plus for positive`() {
        assertEquals("+₹1.00", MoneyFormatter.formatSigned(100L))
    }

    @Test
    fun `formatSigned adds minus for negative`() {
        assertEquals("-₹1.00", MoneyFormatter.formatSigned(-100L))
    }
}
