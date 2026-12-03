package com.gero.personal.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class JourneyLogsTest {
    @Test fun overnightSleepBelongsToWakeDate() {
        val wakeDate = LocalDate.of(2026, 1, 1)
        val sleep = journeySleepRange(wakeDate, LocalTime.of(23, 30), LocalTime.of(6, 0), ZoneId.of("Asia/Jakarta"))!!
        assertEquals(wakeDate.minusDays(1), sleep.start.toLocalDate())
        assertEquals(wakeDate, sleep.end.toLocalDate())
        assertEquals(390, sleep.minutes)
    }

    @Test fun sleepDurationAccountsForDaylightSaving() {
        val wakeDate = LocalDate.of(2026, 3, 8)
        val sleep = journeySleepRange(wakeDate, LocalTime.of(1, 0), LocalTime.of(4, 0), ZoneId.of("America/New_York"))!!
        assertEquals(120, sleep.minutes)
    }

    @Test fun identicalSleepTimesDoNotMeanAnEntireDayOfSleep() {
        val time = LocalTime.of(6, 0)
        assertNull(journeySleepRange(LocalDate.of(2026, 1, 1), time, time, ZoneId.of("UTC")))
    }

    @Test fun weeklyStatsRetainUnknownWeeksAndCountActualMeasurements() {
        val monday = LocalDate.of(2026, 1, 5)
        val stats = journeyWeeklyStats(
            monday, monday.plusDays(20),
            mapOf(monday to listOf(80.0, 90.0, 130.0), monday.plusWeeks(2) to listOf(91.0)),
        )
        assertEquals(3, stats.size)
        assertEquals(100.0, stats[0].mean)
        assertEquals(90.0, stats[0].median)
        assertEquals(3, stats[0].count)
        assertNull(stats[1].mean)
        assertEquals(0, stats[1].count)
        assertEquals(91.0, stats[2].mean)
    }
}
