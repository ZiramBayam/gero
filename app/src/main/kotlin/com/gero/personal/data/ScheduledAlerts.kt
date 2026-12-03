package com.gero.personal.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

@Entity(tableName = "scheduled_alert")
internal data class ScheduledAlert(
    @PrimaryKey val id: String,
    val date: String,
    val group: String,
    val target: String?,
    val millis: Long,
    val delivered: Boolean = false,
    val snoozed: Boolean = false,
)

@Entity(tableName = "outdoor_session")
internal data class OutdoorSession(
    @PrimaryKey val id: Int = 1,
    val date: String,
    val startedAtMillis: Long,
    val nextAtMillis: Long,
    val endsAtMillis: Long,
)

@Dao
internal interface AlertDao {
    @Query("SELECT * FROM scheduled_alert")
    suspend fun all(): List<ScheduledAlert>

    @Query("SELECT * FROM scheduled_alert WHERE id = :id")
    suspend fun find(id: String): ScheduledAlert?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(alert: ScheduledAlert)

    @Query("DELETE FROM scheduled_alert WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT * FROM outdoor_session WHERE id = 1")
    suspend fun outdoor(): OutdoorSession?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun startOutdoor(session: OutdoorSession)

    @Query("DELETE FROM outdoor_session")
    suspend fun stopOutdoor()
}
