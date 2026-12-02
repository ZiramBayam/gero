package com.gero.personal.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class HabitScheduleTest {
    private val monday = LocalDate.of(2026, 11, 30)

    @Test
    fun weekdaysAndRecoveryPreserveTheIndependentStreak() {
        val config = HabitConfig(
            "Read", HabitMeasure.MINUTES, 30, "", HabitCadence.WEEKDAYS, monday,
            weekdays = setOf(1, 3, 5), trackStreak = true,
        )
        val friday = monday.plusDays(4)
        val totals = mapOf(monday to 30L, friday to 30L)
        val result = habitStats(listOf(HabitVersion(monday, config)), friday, totals, setOf(monday.plusDays(2)))
        assertEquals(StreakStats(2, 2, 2), result)
        assertEquals(StreakStats(1, 1, 2), habitStats(listOf(HabitVersion(monday, config)), friday, totals, emptySet()))
        assertEquals(1, habitStats(listOf(HabitVersion(monday, config)), friday, totals + (friday to 20L), setOf(monday.plusDays(2))).current)
    }

    @Test
    fun everyNDaysUsesTheSelectedStartAndFlexibleHabitHasNoScheduledOccurrence() {
        val config = HabitConfig("Check", HabitMeasure.DONE, 1, "", HabitCadence.INTERVAL, monday, interval = 3)
        assertFalse(config.scheduled(monday.minusDays(3)))
        assertFalse(config.scheduled(monday.plusDays(2)))
        assertTrue(config.scheduled(monday.plusDays(3)))
        assertFalse(config.copy(cadence = HabitCadence.AS_NEEDED).scheduled(monday))
    }

    @Test
    fun oldTargetSurvivesEditAndArchivePausesFutureEligibility() {
        val original = HabitConfig("Practice", HabitMeasure.QUANTITY, 5, "pages", HabitCadence.DAILY, monday, trackStreak = true)
        val tuesday = monday.plusDays(1)
        val wednesday = monday.plusDays(2)
        val versions = listOf(
            HabitVersion(monday, original),
            HabitVersion(tuesday, original.copy(target = 10)),
            HabitVersion(wednesday, original.copy(target = 10, archived = true)),
        )
        assertEquals(StreakStats(0, 1, 1), habitStats(versions, wednesday, mapOf(monday to 5L, tuesday to 5L), emptySet()))
    }
}
