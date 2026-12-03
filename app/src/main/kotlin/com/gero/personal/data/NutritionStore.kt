package com.gero.personal.data

import androidx.room.withTransaction
import com.gero.personal.domain.EnergyRange
import com.gero.personal.domain.ExpenseCategory
import com.gero.personal.domain.MealComponent
import com.gero.personal.domain.MealTimestamp
import com.gero.personal.domain.MealUnit
import com.gero.personal.domain.NutritionBalance
import com.gero.personal.domain.NutritionPeriod
import com.gero.personal.domain.StarterPlan
import com.gero.personal.domain.estimateMeal
import com.gero.personal.domain.summarizeNutrition
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.UUID

internal data class MealRecord(
    val id: String,
    val title: String,
    val whenLogged: MealTimestamp,
    val cost: Long?,
    val components: List<MealComponent>,
    val manualEnergy: EnergyRange?,
    val note: String,
    val saved: Boolean = false,
) {
    val energy get() = estimateMeal(components, manualEnergy)

    fun duplicate(whenLogged: MealTimestamp, saved: Boolean = false): MealRecord = copy(
        id = UUID.randomUUID().toString(),
        whenLogged = whenLogged,
        cost = if (saved) cost else null,
        saved = saved,
    )
}

internal data class NutritionDay(
    val meals: List<MealRecord>,
    val recent: List<MealRecord>,
    val saved: List<MealRecord>,
    val budget: NutritionBalance,
) {
    val summary get() = summarizeNutrition(meals.map { it.energy }, meals.map { it.cost })
}

internal data class NutritionExpenses(
    val entries: List<NutritionExpenseEntity>,
    val food: NutritionBalance,
    val care: NutritionBalance,
    val missingFoodPrices: Int,
)

internal class NutritionStore(
    private val database: GeroDatabase,
    private val dao: NutritionDao,
    private val clock: Clock = Clock.systemUTC(),
) {
    suspend fun mealTime(): MealTimestamp {
        val zone = database.dao().settings()?.zoneId?.let(ZoneId::of) ?: clock.zone
        val instant = clock.instant()
        return MealTimestamp(instant.atZone(zone).toLocalDate(), instant.toEpochMilli(), zone)
    }

    suspend fun day(date: LocalDate): NutritionDay = database.withTransaction {
        val meals = loggedMeals(date, date)
        NutritionDay(
            meals,
            dao.recentMeals().map(MealWithComponents::toRecord).distinctBy { it.title.trim().lowercase() },
            dao.savedMeals().map(MealWithComponents::toRecord),
            balance(dao.expenses(date.toString(), date.toString()), ExpenseCategory.FOOD, NutritionPeriod.DAY, dao.budgets()),
        )
    }

    suspend fun loggedMeals(from: LocalDate, through: LocalDate): List<MealRecord> =
        dao.loggedMeals(from.toString(), through.toString()).map(MealWithComponents::toRecord)

    suspend fun history(): List<MealRecord> {
        val start = dao.firstMealDate()?.let(LocalDate::parse) ?: return emptyList()
        return loggedMeals(start, mealTime().date)
    }

    suspend fun meal(id: String): MealRecord? = dao.meal(id)?.toRecord()

    suspend fun journeyMeals(month: YearMonth): Map<LocalDate, List<JourneyMealRecord>> =
        dao.journeyMeals(month.atDay(1).toString(), month.atEndOfMonth().toString())
            .groupBy { LocalDate.parse(it.date) }

    suspend fun saveMeal(record: MealRecord, editing: Boolean = false) = database.withTransaction {
        require(record.title.isNotBlank())
        require(record.cost == null || record.cost in 0..StarterPlan.MAX_BUDGET)
        val (date, millis, zone) = record.whenLogged
        val canonicalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
        require(canonicalDate == date && date <= mealTime().date)
        val existing = dao.meal(record.id)?.meal
        require((!editing || existing != null) && (existing == null || existing.saved == record.saved))
        // Validate the calculated range before writing its input snapshot.
        record.energy
        val entry = MealEntryEntity(
            record.id, record.saved, millis, date.toString(), zone.id, record.title.trim(), record.cost,
            record.manualEnergy?.low, record.manualEnergy?.high, record.note.trim(),
        )
        dao.putMeal(entry)
        dao.clearMealComponents(record.id)
        dao.insertMealComponents(record.components.mapIndexed { index, component ->
            MealComponentEntity(
                record.id, index, component.title.trim(), component.preparation.trim(), component.portion.toPlainString(),
                component.unit.name, component.energy?.low, component.energy?.high, component.source.trim(),
            )
        })
        val expense = entry.linkedExpense()
        if (expense == null) dao.removeMealExpense(record.id) else dao.putExpense(expense)
    }

    suspend fun deleteMeal(id: String) = dao.deleteMeal(id)

    suspend fun expenses(date: LocalDate, period: NutritionPeriod): NutritionExpenses = database.withTransaction {
        val from = when (period) {
            NutritionPeriod.DAY -> date
            NutritionPeriod.WEEK -> date.minusDays(date.dayOfWeek.value.toLong() - 1)
            NutritionPeriod.MONTH -> date.withDayOfMonth(1)
        }
        val through = when (period) {
            NutritionPeriod.DAY -> date
            NutritionPeriod.WEEK -> from.plusDays(6)
            NutritionPeriod.MONTH -> YearMonth.from(date).atEndOfMonth()
        }
        val entries = dao.expenses(from.toString(), through.toString())
        val budgets = dao.budgets()
        NutritionExpenses(
            entries,
            balance(entries, ExpenseCategory.FOOD, period, budgets),
            balance(entries, ExpenseCategory.PERSONAL_CARE, period, budgets),
            loggedMeals(from, through).count { it.cost == null },
        )
    }

    private suspend fun balance(
        entries: List<NutritionExpenseEntity>,
        category: ExpenseCategory,
        period: NutritionPeriod,
        budgets: List<NutritionBudgetEntity>,
    ): NutritionBalance {
        val limit = budgets.firstOrNull { it.category == category.name && it.period == period.name }?.limitIdr
            ?: if (category == ExpenseCategory.FOOD && period == NutritionPeriod.DAY) {
                database.dao().settings()?.dailyFoodBudget ?: StarterPlan().dailyFoodBudget
            } else null
        return NutritionBalance(
            spent = nutritionSpent(entries, category),
            limit = limit,
        )
    }

    suspend fun setBudget(category: ExpenseCategory, period: NutritionPeriod, amount: Long?) {
        require(amount == null || amount in 0..StarterPlan.MAX_BUDGET)
        if (amount == null) {
            dao.removeBudget(category.name, period.name)
        } else {
            dao.putBudget(NutritionBudgetEntity(category.name, period.name, amount))
        }
    }

    suspend fun saveExpense(expense: NutritionExpenseEntity, editing: Boolean = false) = database.withTransaction {
        require(expense.amount in 1..StarterPlan.MAX_BUDGET && expense.title.isNotBlank())
        val zone = ZoneId.of(expense.zoneId)
        val date = LocalDate.parse(expense.date)
        require(Instant.ofEpochMilli(expense.timestampMillis).atZone(zone).toLocalDate() == date && date <= mealTime().date)
        ExpenseCategory.valueOf(expense.category)
        require(expense.mealId == null && expense.sourceId == null && expense.sourceType == null)
        val existing = dao.expense(expense.id)
        require(!editing || existing != null)
        require(existing == null || existing.mealId == null && existing.sourceId == null)
        dao.putExpense(expense.copy(title = expense.title.trim()))
    }

    suspend fun deleteExpense(id: String) = dao.removeStandaloneExpense(id)

    suspend fun recordCarePurchase(purchaseId: Long, date: LocalDate, amount: Long?, name: String) {
        if (amount == null) {
            dao.removeSourceExpense("care_purchase", purchaseId.toString())
            return
        }
        require(amount in 0..StarterPlan.MAX_BUDGET && name.isNotBlank())
        val whenPaid = mealTime()
        val millis = if (date == whenPaid.date) whenPaid.millis else date.atStartOfDay(whenPaid.zone).toInstant().toEpochMilli()
        dao.putExpense(
            NutritionExpenseEntity(
                id = "care_purchase:$purchaseId",
                date = date.toString(),
                timestampMillis = millis,
                zoneId = whenPaid.zone.id,
                category = ExpenseCategory.PERSONAL_CARE.name,
                amount = amount,
                adjustment = false,
                title = name.trim(),
                sourceType = "care_purchase",
                sourceId = purchaseId.toString(),
            ),
        )
    }
}

private fun MealWithComponents.toRecord() = MealRecord(
    id = meal.id,
    title = meal.title,
    whenLogged = MealTimestamp(LocalDate.parse(meal.date), meal.timestampMillis, ZoneId.of(meal.zoneId)),
    cost = meal.cost,
    components = components.sortedBy { it.position }.map {
        MealComponent(
            title = it.title,
            preparation = it.preparation,
            portion = it.amount.toBigDecimal(),
            unit = MealUnit.valueOf(it.unit),
            energy = storedRange(it.energyLow, it.energyHigh),
            source = it.source,
        )
    },
    manualEnergy = storedRange(meal.energyLow, meal.energyHigh),
    note = meal.note,
    saved = meal.saved,
)

private fun storedRange(low: Long?, high: Long?): EnergyRange? = low?.let { EnergyRange(it, high ?: it) }
