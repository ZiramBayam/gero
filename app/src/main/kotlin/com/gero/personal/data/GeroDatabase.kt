package com.gero.personal.data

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
)

@Entity(tableName = "daily_plan")
internal data class DailyPlan(
    @PrimaryKey val date: String,
    val mode: String = "NORMAL",
    val checkedIn: Boolean = false,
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

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDay(day: DailyPlan): Long

    @Query("SELECT * FROM daily_plan WHERE date = :date")
    suspend fun day(date: String): DailyPlan

    @Insert
    suspend fun insertRoutines(routines: List<RoutineInstance>)

    @Query("SELECT * FROM routine_instance WHERE date = :date ORDER BY position")
    suspend fun routines(date: String): List<RoutineInstance>

    @Query("SELECT * FROM routine_instance WHERE date = :date AND routineKey = :key")
    suspend fun routine(date: String, key: String): RoutineInstance?

    @Query(
        "UPDATE routine_instance SET status = :status, revision = revision + 1 " +
            "WHERE date = :date AND routineKey = :key AND revision = :revision",
    )
    suspend fun transition(date: String, key: String, revision: Long, status: String): Int

    @Insert
    suspend fun appendChange(change: RoutineChange)

    @Query(
        "SELECT date, COUNT(*) AS required, SUM(CASE status WHEN 'DONE' THEN 1 ELSE 0 END) AS completed " +
            "FROM routine_instance WHERE required = 1 AND date <= :toDate GROUP BY date ORDER BY date",
    )
    suspend fun requiredProgress(toDate: String): List<RequiredProgress>
}

@Database(
    entities = [PlanSettings::class, DailyPlan::class, RoutineInstance::class, RoutineChange::class],
    version = 1,
    exportSchema = true,
)
internal abstract class GeroDatabase : RoomDatabase() {
    abstract fun dao(): GeroDao
}
