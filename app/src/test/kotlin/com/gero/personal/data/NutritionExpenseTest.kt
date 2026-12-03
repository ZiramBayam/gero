package com.gero.personal.data

import com.gero.personal.domain.ExpenseCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NutritionExpenseTest {
    private val meal = MealEntryEntity(
        id = "test-meal",
        saved = false,
        timestampMillis = 1_782_020_000_000,
        date = "2026-06-21",
        zoneId = "Asia/Jakarta",
        title = "Soto ayam",
        cost = 12_000,
        energyLow = null,
        energyHigh = null,
        note = "",
    )

    @Test fun resaveOrPriceEditKeepsOneExpenseIdentity() {
        val original = checkNotNull(meal.linkedExpense())
        val moved = checkNotNull(meal.copy(cost = 9_000, date = "2026-06-20").linkedExpense())

        assertEquals(original.id, moved.id)
        assertEquals(meal.id, moved.mealId)
        assertEquals(9_000L, moved.amount)
        assertEquals("2026-06-20", moved.date)
        assertEquals(ExpenseCategory.FOOD.name, moved.category)
    }

    @Test fun unknownPriceOrSavedFavoriteDoesNotCreateAnExpense() {
        assertNull(meal.copy(cost = null).linkedExpense())
        assertNull(meal.copy(saved = true).linkedExpense())
        assertEquals(0L, checkNotNull(meal.copy(cost = 0).linkedExpense()).amount)
    }

    @Test fun refundChangesOnlyTheMatchingCategory() {
        val food = checkNotNull(meal.linkedExpense())
        val refund = food.copy(id = "refund", mealId = null, amount = 2_000, adjustment = true)
        val care = food.copy(id = "care", mealId = null, amount = 50_000, category = ExpenseCategory.PERSONAL_CARE.name)
        val entries = listOf(food, refund, care)

        assertEquals(10_000L, nutritionSpent(entries, ExpenseCategory.FOOD))
        assertEquals(50_000L, nutritionSpent(entries, ExpenseCategory.PERSONAL_CARE))
    }
}
