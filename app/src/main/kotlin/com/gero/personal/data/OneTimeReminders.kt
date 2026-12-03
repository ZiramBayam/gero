package com.gero.personal.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.withTransaction
import com.gero.personal.domain.QuietHours
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

@Entity(tableName = "reminder_preferences")
internal data class ReminderPreferences(
    @PrimaryKey val id: Int = 1,
    val quietEnabled: Boolean = true,
    val quietStart: Int = 23 * 60,
    val quietEnd: Int = 7 * 60,
    val snoozeMinutes: Int = 15,
    val preciseOptIn: Boolean = false,
    val showPreview: Boolean = false,
    val mealNudge: Boolean = false,
    val movementNudge: Boolean = false,
    val movementMinute: Int = 16 * 60,
    val streakNudge: Boolean = false,
    val maintenanceNudge: Boolean = true,
    val reviewNudge: Boolean = true,
    val stockNudge: Boolean = false,
    val activeBreaks: Boolean = false,
    val focusStart: Int = 9 * 60,
    val focusEnd: Int = 16 * 60,
    val breakMinutes: Int = 90,
    val dailyNudgeLimit: Int = 4,
) {
    fun quietHours(): QuietHours = QuietHours(quietStart, quietEnd, quietEnabled)
}

@Entity(tableName = "one_time_reminder")
internal data class OneTimeReminder(
    @PrimaryKey val id: String,
    val title: String,
    val note: String,
    val date: String,
    val minute: Int,
    val notify: Boolean,
    val allowQuietHours: Boolean,
    val status: String = "PENDING",
    val revision: Long = 0,
    val changedAtMillis: Long = 0,
    val deliveredAtMillis: Long? = null,
    val scheduledForMillis: Long? = null,
) {
    fun localTime(): LocalDateTime = LocalDate.parse(date).atTime(LocalTime.of(minute / 60, minute % 60))
}

@Dao
internal interface ReminderDao {
    @Query("SELECT * FROM reminder_preferences WHERE id = 1")
    suspend fun preferences(): ReminderPreferences?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun savePreferences(value: ReminderPreferences)

    @Query("SELECT * FROM one_time_reminder ORDER BY (status != 'PENDING'), date, minute")
    suspend fun reminders(): List<OneTimeReminder>

    @Query("SELECT * FROM one_time_reminder WHERE id = :id")
    suspend fun reminder(id: String): OneTimeReminder?

    @Insert
    suspend fun insert(value: OneTimeReminder)

    @Query(
        "UPDATE one_time_reminder SET title = :title, note = :note, date = :date, minute = :minute, notify = :notify, " +
            "allowQuietHours = :override, revision = revision + 1, changedAtMillis = :at, deliveredAtMillis = NULL, " +
            "scheduledForMillis = NULL WHERE id = :id AND status = 'PENDING' AND revision = :revision",
    )
    suspend fun edit(
        id: String, revision: Long, title: String, note: String, date: String, minute: Int,
        notify: Boolean, override: Boolean, at: Long,
    ): Int

    @Query(
        "UPDATE one_time_reminder SET status = :status, revision = revision + 1, changedAtMillis = :at, " +
            "scheduledForMillis = NULL WHERE id = :id AND status = 'PENDING' AND revision = :revision",
    )
    suspend fun finish(id: String, revision: Long, status: String, at: Long): Int

    @Query("UPDATE one_time_reminder SET scheduledForMillis = :due WHERE id = :id AND revision = :revision")
    suspend fun recordSchedule(id: String, revision: Long, due: Long?): Int

    @Query(
        "UPDATE one_time_reminder SET deliveredAtMillis = :at, scheduledForMillis = NULL " +
            "WHERE id = :id AND revision = :revision AND status = 'PENDING' AND notify = 1 " +
            "AND deliveredAtMillis IS NULL AND scheduledForMillis = :due",
    )
    suspend fun markDelivered(id: String, revision: Long, due: Long, at: Long): Int
}

internal class OneTimeReminders(
    private val db: GeroDatabase,
    private val dao: ReminderDao,
    private val clock: Clock = Clock.systemUTC(),
) {
    suspend fun all() = dao.reminders()

    suspend fun save(value: OneTimeReminder): Boolean = db.withTransaction {
        require(value.title.isNotBlank() && value.title.length <= 100 && value.note.length <= 500)
        require(value.minute in 0..1439)
        LocalDate.parse(value.date)
        val old = dao.reminder(value.id)
        val cleaned = value.copy(title = value.title.trim(), note = value.note.trim())
        if (old == null) {
            dao.insert(cleaned.copy(status = "PENDING", revision = 0, changedAtMillis = clock.millis()))
            true
        } else {
            dao.edit(
                cleaned.id, cleaned.revision, cleaned.title, cleaned.note, cleaned.date, cleaned.minute,
                cleaned.notify, cleaned.allowQuietHours, clock.millis(),
            ) != 0
        }
    }

    suspend fun finish(id: String, revision: Long, complete: Boolean): Boolean =
        dao.finish(id, revision, if (complete) "DONE" else "CANCELLED", clock.millis()) != 0

    suspend fun snooze(id: String, revision: Long, minutes: Int, zone: ZoneId): Boolean = db.withTransaction {
        require(minutes in setOf(15, 30, 60))
        val entry = dao.reminder(id) ?: return@withTransaction false
        if (entry.revision != revision || entry.status != "PENDING") return@withTransaction false
        val preferences = dao.preferences() ?: ReminderPreferences()
        val requested = LocalDateTime.now(clock.withZone(zone)).plusMinutes(minutes.toLong()).withSecond(0).withNano(0)
        val time = if (entry.allowQuietHours) requested else preferences.quietHours().defer(requested)
        save(entry.copy(date = time.toLocalDate().toString(), minute = time.hour * 60 + time.minute))
    }
}
