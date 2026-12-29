package com.example.expensetracker.util

import java.math.BigInteger

object MoneyFormatter {

    private const val RUPEE_SYMBOL = "₹"
    private val PAISE_PER_RUPEE = BigInteger.valueOf(100)

    /** Formats a whole-paise amount as Indian-grouped rupees. */
    fun format(paise: Long): String {
        val amount = BigInteger.valueOf(paise)
        val sign = if (amount.signum() < 0) "-" else ""
        return "$sign$RUPEE_SYMBOL${formatMagnitude(amount.abs())}"
    }

    /** Returns the amount with an explicit positive or negative sign. */
    fun formatSigned(paise: Long): String {
        val amount = BigInteger.valueOf(paise)
        val sign = if (amount.signum() < 0) "-" else "+"
        return "$sign$RUPEE_SYMBOL${formatMagnitude(amount.abs())}"
    }

    private fun formatMagnitude(amount: BigInteger): String {
        if (amount.signum() == 0) return "0"

        val (wholeRupees, paise) = amount.divideAndRemainder(PAISE_PER_RUPEE)
        val wholeText = wholeRupees.toString()
        val groupedWhole = buildString {
            if (wholeText.length <= 3) {
                append(wholeText)
                return@buildString
            }
            val remainderAfterLastGroup = (wholeText.length - 3) % 2
            val firstGroupEnd = if (remainderAfterLastGroup == 0) 2 else 1
            append(wholeText, 0, firstGroupEnd)
            var index = firstGroupEnd
            while (wholeText.length - index > 3) {
                append(',')
                append(wholeText, index, index + 2)
                index += 2
            }
            append(',')
            append(wholeText, index, wholeText.length)
        }
        return "$groupedWhole.${paise.toString().padStart(2, '0')}"
    }
}
