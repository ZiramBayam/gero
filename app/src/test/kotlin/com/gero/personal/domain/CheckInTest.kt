package com.gero.personal.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CheckInTest {
    @Test
    fun computesSleepAcrossMidnightAndRejectsEqualTimes() {
        assertEquals(420, overnightMinutes(23 * 60, 6 * 60))
        assertEquals(180, overnightMinutes(60, 4 * 60))
        assertNull(overnightMinutes(60, 60))
    }

    @Test
    fun usesSleepThresholdsAndComfort() {
        assertEquals(DayMode.RECOVERY, suggestMode(299, Comfort.GOOD, DayMode.NORMAL, false))
        assertEquals(DayMode.BUSY, suggestMode(300, Comfort.GOOD, DayMode.NORMAL, false))
        assertEquals(DayMode.BUSY, suggestMode(419, Comfort.GOOD, DayMode.NORMAL, false))
        assertEquals(DayMode.NORMAL, suggestMode(420, Comfort.OKAY, DayMode.NORMAL, false))
        assertEquals(DayMode.RECOVERY, suggestMode(480, Comfort.LOW, DayMode.BUSY, false))
        assertEquals(DayMode.RECOVERY, suggestMode(480, Comfort.GOOD, DayMode.NORMAL, true))
    }

    @Test
    fun unknownSleepDoesNotSuggestNormalAndAvailabilityStillApplies() {
        assertNull(suggestMode(null, null, DayMode.NORMAL, false))
        assertEquals(DayMode.BUSY, suggestMode(null, null, DayMode.BUSY, false))
        assertEquals(DayMode.RECOVERY, suggestMode(480, Comfort.GOOD, DayMode.RECOVERY, false))
    }
}
