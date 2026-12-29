package com.example.expensetracker.ui.settings

internal class VersionTapSequence(
    private val requiredTaps: Int = REQUIRED_TAPS,
    private val windowMillis: Long = WINDOW_MILLIS,
) {
    private var firstTapAtMillis: Long? = null
    private var tapCount = 0

    fun registerTap(nowMillis: Long): Boolean {
        val firstTap = firstTapAtMillis
        if (firstTap == null || nowMillis < firstTap || nowMillis - firstTap > windowMillis) {
            firstTapAtMillis = nowMillis
            tapCount = 0
        }

        tapCount++
        if (tapCount < requiredTaps) return false

        firstTapAtMillis = null
        tapCount = 0
        return true
    }

    private companion object {
        const val REQUIRED_TAPS = 7
        const val WINDOW_MILLIS = 4_000L
    }
}