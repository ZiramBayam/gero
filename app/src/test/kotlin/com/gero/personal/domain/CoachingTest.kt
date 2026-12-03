package com.gero.personal.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

class CoachingTest {
    private val start = LocalDate.of(2026, 2, 4)
    private val sunday = LocalDate.of(2026, 3, 1)

    @Test fun calibrationHasSevenLocalDatesAndDoesNotOverlapWeeklyReview() {
        assertNull(coachingWindow(start, start.plusDays(6).atTime(23, 59), start.plusDays(6), null, false))
        val calibration = coachingWindow(start, start.plusDays(7).atStartOfDay(), start.plusDays(6), null, false)
        assertEquals(CoachingWindow(start, start.plusDays(6), true), calibration)
        assertEquals(
            CoachingWindow(start.plusDays(7), start.plusDays(11), false),
            coachingWindow(start, start.plusDays(12).atStartOfDay(), start.plusDays(6), calibration!!.last, false),
        )
    }

    @Test fun reviewRespectsEditableCutoffAndRemainsAvailableAfterIt() {
        val previous = LocalDate.of(2026, 2, 17)
        val tuesday = previous.plusWeeks(1)
        assertNull(coachingWindow(start, tuesday.atTime(8, 59), start.plusDays(6), previous, false, DayOfWeek.TUESDAY, LocalTime.of(9, 0)))
        assertEquals(
            CoachingWindow(previous.plusDays(1), tuesday, false),
            coachingWindow(start, tuesday.plusDays(2).atStartOfDay(), start.plusDays(6), previous, false, DayOfWeek.TUESDAY, LocalTime.of(9, 0)),
        )
    }

    @Test fun calibrationRecognizesLongWalksWithoutPrescribingTheirDuration() {
        val window = CoachingWindow(start, start.plusDays(6), true)
        val days = (0L..3L).map { CoachingDay(start.plusDays(it), walksMinutes = listOf(60)) }
        val suggestions = CoachingEngine.suggest(window, days)
        assertEquals(60, coachingCoverage(window, days).typicalWalkMinutes)
        val walking = suggestions.single { it.domain == CoachingDomain.WALKING }
        assertEquals(3, walking.proposed)
        assertEquals("sesi/minggu", walking.unit)
    }

    @Test fun insufficientSleepSuppressesWalkingIncrease() {
        val days = walkingWeeks().map { it.copy(sleepMinutes = null) }
        val suggestions = CoachingEngine.suggest(weeklyWindow(), days, walkingTarget())
        val walking = suggestions.single { it.domain == CoachingDomain.WALKING }
        assertEquals(CoachingPriority.KEEP, walking.priority)
        assertNull(walking.proposed)
        assertTrue(suggestions.any { it.domain == CoachingDomain.SLEEP })
    }

    @Test fun twoComfortableWeeksCanSuggestSmallIncrease() {
        val walking = CoachingEngine.suggest(weeklyWindow(), walkingWeeks(), walkingTarget())
            .single { it.domain == CoachingDomain.WALKING }
        assertEquals(4, walking.proposed)
        assertEquals(3, walking.current)
    }

    @Test fun painAndPoorSleepSuppressIncreaseEvenWithCompletedSessions() {
        val pain = walkingWeeks().map { if (it.date == sunday) it.copy(painOrIllness = true) else it }
        val poorSleep = walkingWeeks().map { it.copy(sleepMinutes = 360) }
        for (days in listOf(pain, poorSleep)) {
            val suggestion = CoachingEngine.suggest(weeklyWindow(), days, walkingTarget())
                .single { it.domain == CoachingDomain.WALKING }
            assertTrue(suggestion.guarded)
            assertNull(suggestion.proposed)
            assertEquals(2, suggestion.easier)
        }
    }

    @Test fun newMovementGuardSuppressesAnIncreaseAfterTheCutoff() {
        val suggestion = CoachingEngine.suggest(
            weeklyWindow(), walkingWeeks(), walkingTarget(), currentMovementGuard = true,
        ).single { it.domain == CoachingDomain.WALKING }
        assertTrue(suggestion.guarded)
        assertNull(suggestion.proposed)
    }

    @Test fun aThreeSessionGoalNeedsAllThreeSessionsInEachWeek() {
        val days = walkingWeeks().map { if (it.date == sunday.minusDays(5)) it.copy(walksMinutes = emptyList()) else it }
        val suggestion = CoachingEngine.suggest(weeklyWindow(), days, walkingTarget())
            .single { it.domain == CoachingDomain.WALKING }
        assertEquals(CoachingPriority.ADJUST, suggestion.priority)
        assertNull(suggestion.proposed)
    }

    @Test fun missingSpendingAndSleepRemainUnknown() {
        val coverage = coachingCoverage(weeklyWindow(), listOf(CoachingDay(sunday, mealsLogged = true)))
        assertEquals(1, coverage.mealDays)
        assertEquals(0, coverage.pricedDays)
        assertNull(coverage.observedFoodSpend)
        assertNull(coverage.typicalSleepMinutes)
    }

    @Test fun aRecentTargetRevisionPreventsIncrease() {
        val suggestion = CoachingEngine.suggest(
            weeklyWindow(), walkingWeeks(), walkingTarget().copy(effective = sunday.minusWeeks(1)),
        ).single { it.domain == CoachingDomain.WALKING }
        assertNull(suggestion.proposed)
    }

    @Test fun customHabitMustOptInAndRespectsItsCap() {
        val first = sunday.minusDays(13)
        val config = HabitConfig("Membaca", HabitMeasure.MINUTES, 20, "menit", HabitCadence.DAILY, first)
        val optedOut = CoachingHabit("out", HabitVersion(first, config), walkingWeeks().associate { it.date to 25L })
        val optedIn = optedOut.copy(id = "in", version = HabitVersion(first, config.copy(progressionIncrement = 5, progressionCap = 22)))
        val suggestions = CoachingEngine.suggest(weeklyWindow(), walkingWeeks(), habits = listOf(optedOut, optedIn))
        assertFalse(suggestions.any { it.goalId == "out" })
        val increase = suggestions.single { it.goalId == "in" }
        assertEquals(22, increase.proposed)
        assertEquals(first, increase.targetEffective)
    }

    @Test fun recoveryOpportunitiesAreExcludedFromHabitAdherence() {
        val first = sunday.minusDays(13)
        val config = HabitConfig("Membaca", HabitMeasure.MINUTES, 20, "menit", HabitCadence.DAILY, first, progressionIncrement = 5)
        val recovery = setOf(first, first.plusDays(1), first.plusDays(7), first.plusDays(8))
        val days = walkingWeeks().map { it.copy(recovery = it.date in recovery) }
        val habit = CoachingHabit("reading", HabitVersion(first, config), days.filterNot { it.recovery }.associate { it.date to 25L })
        val suggestion = CoachingEngine.suggest(weeklyWindow(), days, habits = listOf(habit)).single { it.goalId == "reading" }
        assertEquals(25, suggestion.proposed)
        assertEquals("10 dari 10 kesempatan tercapai", suggestion.evidence)
    }

    private fun walkingTarget() = CoachingWalkingTarget(3, sunday.minusDays(20))
    private fun weeklyWindow() = CoachingWindow(sunday.minusDays(6), sunday, false)
    private fun walkingWeeks() = (0L..13L).map { offset ->
        CoachingDay(
            sunday.minusDays(13 - offset), sleepMinutes = 480,
            walksMinutes = if (offset % 7 < 3) listOf(30) else emptyList(),
            movementComfortable = true,
        )
    }
}
