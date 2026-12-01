package com.gero.personal.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class StreakTest {
    @Test
    fun lastRequiredTaskEarnsTodayAndUndoReopensIt() {
        assertEquals(DayStatus.EARNED, dayStatus(4, 4, isClosed = false))
        assertEquals(DayStatus.OPEN, dayStatus(4, 3, isClosed = false))
    }

    @Test
    fun zeroRequirementsNeedExplicitIntent() {
        assertEquals(DayStatus.NEUTRAL, dayStatus(0, 0, isClosed = true, neutral = true))
        assertEquals(DayStatus.MISSED, dayStatus(0, 0, isClosed = true))
    }

    @Test
    fun recoveryPreservesStreakEvenWhenAllTasksAreDone() {
        assertEquals(DayStatus.PROTECTED, dayStatus(4, 4, isClosed = false, isProtected = true))
    }

    @Test
    fun protectedAndNeutralDaysPreserveStreakAndMissesResetOnlyCurrent() {
        val days = listOf(
            DayStatus.EARNED,
            DayStatus.EARNED,
            DayStatus.PROTECTED,
            DayStatus.NEUTRAL,
            DayStatus.EARNED,
        )
        assertEquals(StreakStats(current = 3, longest = 3, earned = 3), streakStats(days))
        assertEquals(
            StreakStats(current = 0, longest = 3, earned = 3),
            streakStats(days + DayStatus.MISSED),
        )
    }
}
