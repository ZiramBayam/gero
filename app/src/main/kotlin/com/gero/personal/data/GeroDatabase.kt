package com.gero.personal.data

import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase

@Entity(tableName = "plan_settings")
internal data class PlanSettings(
    @PrimaryKey val id: Int = 1,
    val wakeMinutes: Int,
    val bedtimeMinutes: Int,
    val dailyFoodBudget: Long,
    val remindersEnabled: Boolean,
    val startDate: String,
    val zoneId: String,
    @ColumnInfo(defaultValue = "1") val weightVisible: Boolean = true,
)

@Entity(tableName = "daily_plan")
internal data class DailyPlan(
    @PrimaryKey val date: String,
    val mode: String = "NORMAL",
    val checkedIn: Boolean = false,
)

@Entity(tableName = "daily_check_in")
internal data class DailyCheckIn(
    @PrimaryKey val date: String,
    val sleepStart: Int?,
    val sleepEnd: Int?,
    val sleepMinutes: Int?,
    val comfort: String?,
    val availability: String,
    val discomfort: Boolean,
    val note: String,
)

@Entity(tableName = "routine_instance", primaryKeys = ["date", "routineKey"])
internal data class RoutineInstance(
    val date: String,
    val routineKey: String,
    val position: Int,
    val title: String,
    val guide: String,
    val required: Boolean,
    val status: String = "PENDING",
    val revision: Long = 0,
    val scheduledMinute: Int? = null,
    val editedAtMillis: Long? = null,
)

@Entity(tableName = "routine_change")
internal data class RoutineChange(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: String,
    val routineKey: String,
    val fromStatus: String,
    val toStatus: String,
    val changedAtMillis: Long,
)

internal data class RequiredProgress(val date: String, val required: Int, val completed: Int)

@Dao
internal interface GeroDao {
    @Query("SELECT * FROM plan_settings WHERE id = 1")
    suspend fun settings(): PlanSettings?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSettings(settings: PlanSettings)

    @Query(
        "UPDATE plan_settings SET wakeMinutes = :wake, bedtimeMinutes = :bed, dailyFoodBudget = :budget, " +
            "remindersEnabled = :reminders, zoneId = :zone, weightVisible = :weight WHERE id = 1",
    )
    suspend fun updateProfile(wake: Int, bed: Int, budget: Long, reminders: Boolean, zone: String, weight: Boolean)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDay(day: DailyPlan): Long

    @Query("SELECT * FROM daily_plan WHERE date = :date")
    suspend fun day(date: String): DailyPlan

    @Query("SELECT date FROM daily_plan WHERE mode = 'RECOVERY' AND date <= :toDate")
    suspend fun recoveryDates(toDate: String): List<String>

    @Query("SELECT * FROM daily_plan WHERE date BETWEEN :first AND :through")
    suspend fun days(first: String, through: String): List<DailyPlan>

    @Query("SELECT * FROM daily_check_in WHERE date BETWEEN :first AND :through")
    suspend fun checkIns(first: String, through: String): List<DailyCheckIn>

    @Query("UPDATE daily_plan SET checkedIn = 1 WHERE date = :date")
    suspend fun skipCheckIn(date: String)

    @Query("UPDATE daily_plan SET mode = :mode, checkedIn = 1 WHERE date = :date")
    suspend fun applyDayMode(date: String, mode: String)

    @Query("SELECT * FROM daily_check_in WHERE date = :date")
    suspend fun checkIn(date: String): DailyCheckIn?

    @Query("SELECT * FROM daily_check_in WHERE date BETWEEN :from AND :through AND sleepMinutes IS NOT NULL")
    suspend fun sleepRecords(from: String, through: String): List<DailyCheckIn>

    @Query("""
        SELECT MIN(date) FROM (
            SELECT date FROM routine_instance WHERE status = 'DONE'
            UNION ALL SELECT date FROM daily_check_in WHERE sleepMinutes IS NOT NULL
            UNION ALL SELECT date FROM habit_session WHERE removed = 0
            UNION ALL SELECT date FROM meal_entry WHERE saved = 0
            UNION ALL SELECT localDate AS date FROM journey_log
                WHERE removedAt IS NULL AND (:showWeight OR kind != 'WEIGHT')
        )
    """)
    suspend fun earliestJourneyDate(showWeight: Boolean): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveCheckIn(value: DailyCheckIn)

    @Insert
    suspend fun insertRoutines(routines: List<RoutineInstance>)

    @Query("SELECT * FROM routine_instance WHERE date = :date ORDER BY position")
    suspend fun routines(date: String): List<RoutineInstance>

    @Query("SELECT * FROM routine_instance WHERE date BETWEEN :from AND :through AND status = 'DONE' ORDER BY date, position")
    suspend fun completedRoutines(from: String, through: String): List<RoutineInstance>

    @Query("SELECT * FROM routine_instance WHERE date = :date AND routineKey = :key")
    suspend fun routine(date: String, key: String): RoutineInstance?

    @Query(
        "UPDATE routine_instance SET status = :status, revision = revision + 1, editedAtMillis = COALESCE(:at, editedAtMillis) " +
            "WHERE date = :date AND routineKey = :key AND revision = :revision",
    )
    suspend fun transition(date: String, key: String, revision: Long, status: String, at: Long?): Int

    @Query("UPDATE routine_instance SET required = :required WHERE date = :date AND routineKey = :key")
    suspend fun setRequired(date: String, key: String, required: Boolean)

    @Query(
        "UPDATE routine_instance SET scheduledMinute = :minute, revision = revision + 1 " +
            "WHERE date = :date AND routineKey = :key AND status = 'PENDING'",
    )
    suspend fun reschedule(date: String, key: String, minute: Int?)

    @Insert
    suspend fun appendChange(change: RoutineChange)

    @Query(
        "SELECT date, COUNT(*) AS required, SUM(CASE status WHEN 'DONE' THEN 1 ELSE 0 END) AS completed " +
            "FROM routine_instance WHERE required = 1 AND date <= :toDate GROUP BY date ORDER BY date",
    )
    suspend fun requiredProgress(toDate: String): List<RequiredProgress>
}

@Database(
    entities = [
        PlanSettings::class, DailyPlan::class, DailyCheckIn::class, RoutineInstance::class,
        RoutineChange::class, HabitTemplate::class, HabitSession::class, HabitSkip::class,
        ReminderPreferences::class, OneTimeReminder::class,
        MealEntryEntity::class, MealComponentEntity::class, NutritionExpenseEntity::class, NutritionBudgetEntity::class,
        MaintenanceTask::class, MaintenanceEvent::class, CareProduct::class, CareShoppingItem::class,
        CareHealthTodo::class, CareProductPurchase::class,
        CoachingSettingsEntity::class, CoachingReviewEntity::class, CoachingSuggestionEntity::class,
        CoachingGoalRevisionEntity::class,
        RoutineTemplate::class, DayOverride::class,
        JourneyLogEntity::class, JourneyPhotoEntity::class,
        HealthStepDay::class,
        ScheduledAlert::class, OutdoorSession::class,
    ],
    version = 2,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
internal abstract class GeroDatabase : RoomDatabase() {
    abstract fun dao(): GeroDao
    abstract fun habits(): HabitDao
    abstract fun reminders(): ReminderDao
    abstract fun nutritionDao(): NutritionDao
    abstract fun careDao(): CareDao
    abstract fun coaching(): CoachingDao
    abstract fun routinePreferences(): RoutinePreferencesDao
    abstract fun journeyLogs(): JourneyLogsDao
    abstract fun healthSteps(): HealthStepDao
    abstract fun alerts(): AlertDao
}
