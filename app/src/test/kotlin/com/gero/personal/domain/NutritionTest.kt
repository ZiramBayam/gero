package com.gero.personal.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class NutritionTest {
    @Test fun anyMealTimeKeepsTheLocalDateAndZone() {
        val date = LocalDate.of(2026, 6, 21)
        val zone = ZoneId.of("Asia/Jakarta")
        val first = MealTimestamp.at(date, LocalTime.NOON, zone)
        val second = MealTimestamp.at(date, LocalTime.of(18, 30), zone)

        assertEquals(date, first.date)
        assertEquals(LocalTime.NOON, first.time)
        assertEquals(zone, first.zone)
        assertEquals(23_400_000L, second.millis - first.millis)
    }

    @Test fun fractionalPortionsContributeToTheKnownRange() {
        val components = listOf(
            MealComponent("Nasi", portion = "1.5".toBigDecimal(), energy = EnergyRange(100, 120)),
            MealComponent("Kuah"),
        )
        assertEquals(MealEnergy(EnergyRange(150, 180), partial = true), estimateMeal(components))
        assertEquals(MealEnergy(null, partial = true), estimateMeal(listOf(components.last())))
    }

    @Test fun explicitMealEstimateOverridesMissingComponentData() {
        assertEquals(
            MealEnergy(EnergyRange(300, 300), partial = false),
            estimateMeal(listOf(MealComponent("Nasi")), EnergyRange(300, 300)),
        )
    }

    @Test fun dailySummaryCountsMissingMealsAlongsideKnownEnergy() {
        val result = summarizeNutrition(
            listOf(MealEnergy(EnergyRange(150, 180), partial = true), MealEnergy(null, partial = true)),
            listOf(12_000L, null),
        )

        assertEquals(EnergyRange(150, 180), result.knownEnergy)
        assertEquals(2, result.incompleteEnergyMeals)
        assertEquals(1, result.missingPrices)
        assertNull(summarizeNutrition(listOf(MealEnergy(null, true)), listOf(null)).knownEnergy)
    }

    @Test fun budgetCanBeExceededAndAdvisorStillOffersPracticalChoices() {
        val budget = NutritionBalance(spent = 36_000L, limit = 30_000L)
        assertEquals(-6_000L, budget.remaining)
        assertEquals(
            listOf(MealAdvice.CHEAPER_IF_AVAILABLE, MealAdvice.CHOOSE_VEGETABLES, MealAdvice.FOLLOW_HUNGER),
            adviseMeal(price = 12_000L, remaining = budget.remaining, protein = true, vegetables = true),
        )
        assertTrue(MealAdvice.KEEP_PROTEIN in adviseMeal(null, null, protein = false))
    }

    @Test fun advisorOffersTwoOptionsWhenBudgetAndProteinAreCovered() {
        assertEquals(
            listOf(MealAdvice.CHOOSE_WATER, MealAdvice.FOLLOW_HUNGER),
            adviseMeal(10_000L, 20_000L, protein = true, vegetables = false),
        )
    }

    @Test fun unsetBudgetKeepsRemainingUnknown() {
        assertNull(NutritionBalance(spent = 0L, limit = null).remaining)
    }
}
