package com.gero.personal.data

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Upsert
import com.gero.personal.domain.ExpenseCategory

@Entity(tableName = "meal_entry", indices = [Index(value = ["saved", "date"])])
internal data class MealEntryEntity(
    @PrimaryKey val id: String,
    val saved: Boolean,
    val timestampMillis: Long,
    val date: String,
    val zoneId: String,
    val title: String,
    val cost: Long?,
    val energyLow: Long?,
    val energyHigh: Long?,
    val note: String,
)

@Entity(
    tableName = "meal_component",
    primaryKeys = ["mealId", "position"],
    foreignKeys = [ForeignKey(
        entity = MealEntryEntity::class,
        parentColumns = ["id"],
        childColumns = ["mealId"],
        onDelete = ForeignKey.CASCADE,
    )],
)
internal data class MealComponentEntity(
    val mealId: String,
    val position: Int,
    val title: String,
    val preparation: String,
    val amount: String,
    val unit: String,
    val energyLow: Long?,
    val energyHigh: Long?,
    val source: String,
)

@Entity(
    tableName = "nutrition_expense",
    indices = [
        Index(value = ["date", "category"]),
        Index(value = ["mealId"], unique = true),
        Index(value = ["sourceType", "sourceId"], unique = true),
    ],
    foreignKeys = [ForeignKey(
        entity = MealEntryEntity::class,
        parentColumns = ["id"],
        childColumns = ["mealId"],
        onDelete = ForeignKey.CASCADE,
    )],
)
internal data class NutritionExpenseEntity(
    @PrimaryKey val id: String,
    val date: String,
    val timestampMillis: Long,
    val zoneId: String,
    val category: String,
    val amount: Long,
    val adjustment: Boolean,
    val title: String,
    val mealId: String? = null,
    val sourceType: String? = null,
    val sourceId: String? = null,
)

@Entity(tableName = "nutrition_budget", primaryKeys = ["category", "period"])
internal data class NutritionBudgetEntity(val category: String, val period: String, val limitIdr: Long)

internal data class MealWithComponents(
    @Embedded val meal: MealEntryEntity,
    @Relation(parentColumn = "id", entityColumn = "mealId") val components: List<MealComponentEntity>,
)

internal data class JourneyMealRecord(val date: String, val title: String, val cost: Long?)

@Dao
internal interface NutritionDao {
    @Transaction
    @Query("SELECT * FROM meal_entry WHERE saved = 0 AND date BETWEEN :from AND :through ORDER BY timestampMillis DESC, id")
    suspend fun loggedMeals(from: String, through: String): List<MealWithComponents>

    @Transaction
    @Query("SELECT * FROM meal_entry WHERE saved = 0 ORDER BY timestampMillis DESC, id LIMIT 24")
    suspend fun recentMeals(): List<MealWithComponents>

    @Transaction
    @Query("SELECT * FROM meal_entry WHERE saved = 1 ORDER BY title COLLATE NOCASE, id")
    suspend fun savedMeals(): List<MealWithComponents>

    @Transaction
    @Query("SELECT * FROM meal_entry WHERE id = :id")
    suspend fun meal(id: String): MealWithComponents?

    @Query("SELECT date, title, cost FROM meal_entry WHERE saved = 0 AND date BETWEEN :from AND :through ORDER BY timestampMillis")
    suspend fun journeyMeals(from: String, through: String): List<JourneyMealRecord>

    @Query("SELECT date FROM meal_entry WHERE saved = 0 ORDER BY date LIMIT 1")
    suspend fun firstMealDate(): String?

    @Upsert
    suspend fun putMeal(meal: MealEntryEntity)

    @Query("DELETE FROM meal_entry WHERE id = :id")
    suspend fun deleteMeal(id: String)

    @Query("DELETE FROM meal_component WHERE mealId = :id")
    suspend fun clearMealComponents(id: String)

    @Insert
    suspend fun insertMealComponents(components: List<MealComponentEntity>)

    @Query("SELECT * FROM nutrition_expense WHERE date BETWEEN :from AND :through ORDER BY timestampMillis DESC, id")
    suspend fun expenses(from: String, through: String): List<NutritionExpenseEntity>

    @Query("SELECT * FROM nutrition_expense WHERE id = :id")
    suspend fun expense(id: String): NutritionExpenseEntity?

    @Upsert
    suspend fun putExpense(expense: NutritionExpenseEntity)

    @Query("DELETE FROM nutrition_expense WHERE mealId = :mealId")
    suspend fun removeMealExpense(mealId: String)

    @Query("DELETE FROM nutrition_expense WHERE id = :id AND mealId IS NULL AND sourceId IS NULL")
    suspend fun removeStandaloneExpense(id: String)

    @Query("DELETE FROM nutrition_expense WHERE sourceType = :sourceType AND sourceId = :sourceId")
    suspend fun removeSourceExpense(sourceType: String, sourceId: String)

    @Query("SELECT * FROM nutrition_budget")
    suspend fun budgets(): List<NutritionBudgetEntity>

    @Upsert
    suspend fun putBudget(budget: NutritionBudgetEntity)

    @Query("DELETE FROM nutrition_budget WHERE category = :category AND period = :period")
    suspend fun removeBudget(category: String, period: String)
}


internal fun MealEntryEntity.linkedExpense(): NutritionExpenseEntity? {
    val amount = cost ?: return null
    if (saved) return null
    return NutritionExpenseEntity(
        id = "meal:$id",
        date = date,
        timestampMillis = timestampMillis,
        zoneId = zoneId,
        category = ExpenseCategory.FOOD.name,
        amount = amount,
        adjustment = false,
        title = title,
        mealId = id,
    )
}

internal fun nutritionSpent(entries: List<NutritionExpenseEntity>, category: ExpenseCategory): Long =
    entries.asSequence().filter { it.category == category.name }.sumOf { if (it.adjustment) -it.amount else it.amount }
