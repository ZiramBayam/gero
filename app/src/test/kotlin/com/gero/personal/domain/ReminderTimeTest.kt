package com.gero.personal.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class ReminderTimeTest {
    private val base = LocalDateTime.of(2026, 12, 4, 23, 30)
    private val quiet = QuietHours(23 * 60, 7 * 60)

    @Test
    fun handlesQuietHoursAcrossMidnight() {
        assertTrue(quiet.contains(60))
        assertTrue(quiet.contains(23 * 60))
        assertFalse(quiet.contains(7 * 60))
        assertFalse(quiet.contains(15 * 60))
        assertEquals(base.plusDays(1).withHour(7).withMinute(0), quiet.defer(base))
    }

    @Test
    fun oneTimeOverrideAndDueNotificationsUseTheirOwnClock() {
        assertEquals(base, quiet.schedule(base, base.minusMinutes(1), override = true, sameDate = false))
        assertNull(quiet.schedule(base, base.minusMinutes(1), override = false, sameDate = true))
        assertNull(quiet.schedule(base, base.plusMinutes(1), override = true, sameDate = false))
    }
}
