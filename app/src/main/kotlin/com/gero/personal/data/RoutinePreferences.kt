package com.gero.personal.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

@Entity(tableName = "routine_template", primaryKeys = ["key", "effective"])
internal data class RoutineTemplate(
    val key: String,
    val effective: String,
    val title: String,
    val guide: String,
    val required: Boolean,
    val enabled: Boolean = true,
    val weekdays: Int = 127,
    val scheduledMinute: Int? = null,
)

@Entity(tableName = "day_override")
internal data class DayOverride(@PrimaryKey val date: String, val protection: String)

@Dao
internal interface RoutinePreferencesDao {
    @Query("SELECT EXISTS(SELECT 1 FROM routine_template WHERE `key` = :id)")
    suspend fun hasVersion(id: String): Boolean
    @Query(
        "SELECT * FROM routine_template AS t WHERE effective <= :date AND NOT EXISTS (" +
            "SELECT 1 FROM routine_template v WHERE v.key = t.key AND v.effective > t.effective AND v.effective <= :date)",
    )
    suspend fun effective(date: String): List<RoutineTemplate>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(value: RoutineTemplate)

    @Query("SELECT * FROM day_override WHERE date <= :date")
    suspend fun overrides(date: String): List<DayOverride>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun setOverride(value: DayOverride)

    @Query("DELETE FROM day_override WHERE date = :date")
    suspend fun clearOverride(date: String)
}
