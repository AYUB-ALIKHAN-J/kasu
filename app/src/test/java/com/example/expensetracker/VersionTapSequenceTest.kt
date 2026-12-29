package com.example.expensetracker

import com.example.expensetracker.ui.settings.VersionTapSequence
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VersionTapSequenceTest {
    @Test
    fun `unlocks on seventh tap within the window`() {
        val sequence = VersionTapSequence()

        repeat(6) { index ->
            assertFalse(sequence.registerTap(index * 500L))
        }
        assertTrue(sequence.registerTap(3_000L))
    }

    @Test
    fun `expired tap sequence starts over`() {
        val sequence = VersionTapSequence()

        repeat(6) { index ->
            assertFalse(sequence.registerTap(index * 500L))
        }
        assertFalse(sequence.registerTap(6_501L))
        repeat(5) { index ->
            assertFalse(sequence.registerTap(7_001L + index * 500L))
        }
        assertTrue(sequence.registerTap(9_501L))
    }
}