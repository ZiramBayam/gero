package com.gero.personal.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class CareRulesTest {
    @Test
    fun overdueIntervalRestartsFromActualCompletion() {
        val schedule = MaintenanceCadence(MaintenanceRepeat.MONTHS, every = 3)
        val due = LocalDate.parse("2026-01-01")
        val completion = LocalDate.parse("2026-10-31")
        assertEquals(LocalDate.parse("2027-01-31"), schedule.after(due, completion, completed = true))
    }

    @Test
    fun lateWeekdayOccurrenceAdvancesToNextScheduledDate() {
        val schedule = MaintenanceCadence(MaintenanceRepeat.WEEKDAYS, weekdays = setOf(DayOfWeek.SUNDAY))
        assertEquals(
            LocalDate.parse("2026-12-06"),
            schedule.after(LocalDate.parse("2026-11-08"), LocalDate.parse("2026-12-02"), completed = true),
        )
    }

    @Test
    fun fixedMonthlyDateKeepsItsDayAfterAShortMonth() {
        val schedule = MaintenanceCadence(MaintenanceRepeat.MONTHLY, every = 31)
        assertEquals(
            LocalDate.parse("2026-03-31"),
            schedule.after(LocalDate.parse("2026-02-28"), LocalDate.parse("2026-02-28"), completed = true),
        )
    }

    @Test
    fun skippingBeforeDueDoesNotIssueSameOccurrenceAgain() {
        val schedule = MaintenanceCadence(MaintenanceRepeat.DAYS, every = 14)
        assertEquals(
            LocalDate.parse("2026-12-20"),
            schedule.after(LocalDate.parse("2026-12-06"), LocalDate.parse("2026-12-02"), completed = false),
        )
    }

    @Test
    fun asNeededHasNoNextDueAfterCompletion() {
        val schedule = MaintenanceCadence(MaintenanceRepeat.AS_NEEDED)
        assertNull(schedule.after(null, LocalDate.parse("2026-12-02"), completed = true))
    }

    @Test
    fun affectedStepHidesWithOnlyAPausedProductForThatStep() {
        assertFalse(showCareStep(listOf(CareProductStatus.PAUSED)))
        assertTrue(showCareStep(listOf(CareProductStatus.PAUSED, CareProductStatus.IN_USE)))
        assertTrue(showCareStep(emptyList()))
    }

    @Test
    fun pausedCleanserHidesOnlyTheCleanserStep() {
        assertEquals(
            listOf("Pakai pelembap yang cocok."),
            activeCareSteps(
                CareRoutine.EVENING,
                listOf("Bersihkan wajah dengan lembut.", "Pakai pelembap yang cocok."),
                mapOf(
                    CareProductRole.CLEANSER to listOf(CareProductStatus.PAUSED),
                    CareProductRole.MOISTURIZER to listOf(CareProductStatus.IN_USE),
                ),
            ),
        )
    }

    @Test
    fun pausedToothpasteDoesNotRemoveBasicOralCare() {
        val brush = "Sikat gigi dengan pasta gigi berfluorida."
        assertEquals(
            listOf(brush),
            activeCareSteps(CareRoutine.ORAL, listOf(brush), mapOf(CareProductRole.TOOTHPASTE to listOf(CareProductStatus.PAUSED))),
        )
    }

    @Test
    fun shoppingSuggestionsOnlyUseLowAndEmptyStock() {
        assertEquals(
            listOf(CareProductStatus.LOW, CareProductStatus.EMPTY),
            CareProductStatus.entries.filter { it.needsRestock },
        )
    }
}
