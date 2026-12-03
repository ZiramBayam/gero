package com.gero.personal.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.withTransaction
import com.gero.personal.domain.DayMode
import com.gero.personal.domain.HabitCadence
import com.gero.personal.domain.HabitConfig
import com.gero.personal.domain.HabitMeasure
import com.gero.personal.domain.HabitVersion
import com.gero.personal.domain.StreakStats
import com.gero.personal.domain.habitStats
import java.time.Clock
import java.time.LocalDate

@Entity(tableName = "habit_template", primaryKeys = ["habitId", "effective"])
internal data class HabitTemplate(
    val habitId: String,
    val effective: String,
    val title: String,
    val measure: String,
    val target: Int,
    val unit: String,
    val cadence: String,
    val start: String,
    val weekdays: String,
    val interval: Int,
    val trackStreak: Boolean,
    val description: String,
    val guide: String,
    val category: String,
    val icon: String,
    val windowStart: Int?,
    val windowEnd: Int?,
    val reminderMinutes: Int?,
    val showOnBusy: Boolean,
    val showOnRecovery: Boolean,
    val progressionIncrement: Int?,
    val progressionCap: Int?,
    val archived: Boolean,
) {
    fun version(): HabitVersion = HabitVersion(
        LocalDate.parse(effective),
        HabitConfig(
            title, HabitMeasure.valueOf(measure), target, unit, HabitCadence.valueOf(cadence), LocalDate.parse(start),
            weekdays.filter { it in '1'..'7' }.map { it.digitToInt() }.toSet(), interval, trackStreak,
            description, guide, category, icon, windowStart, windowEnd, reminderMinutes, showOnBusy,
            showOnRecovery, progressionIncrement, progressionCap, archived,
        ),
    )

    companion object {
        fun of(id: String, date: LocalDate, config: HabitConfig) = with(config) {
            HabitTemplate(
                id, date.toString(), title, measure.name, target, unit, cadence.name, start.toString(),
                weekdays.sorted().joinToString(""), interval, trackStreak, description, guide, category, icon,
                windowStart, windowEnd, reminderMinutes, showOnBusy, showOnRecovery, progressionIncrement,
                progressionCap, archived,
            )
        }
    }
}

@Entity(tableName = "habit_session", indices = [Index(value = ["habitId", "date"])])
internal data class HabitSession(
    @PrimaryKey val id: String,
    val habitId: String,
    val date: String,
    val amount: Int,
    val note: String,
    val recordedAtMillis: Long,
    val changedAtMillis: Long,
    val removed: Boolean = false,
)

@Entity(tableName = "habit_skip", primaryKeys = ["habitId", "date"])
internal data class HabitSkip(val habitId: String, val date: String, val skippedAtMillis: Long)

internal data class HabitActivity(
    val date: String,
    val habitId: String,
    val title: String,
    val amount: Long,
    val unit: String,
    val measure: String,
)

@Dao
internal interface HabitDao {
    @Query("SELECT * FROM habit_template ORDER BY effective")
    suspend fun templates(): List<HabitTemplate>

    @Query("SELECT * FROM habit_template WHERE habitId = :id AND effective <= :date ORDER BY effective DESC LIMIT 1")
    suspend fun template(id: String, date: String): HabitTemplate?

    @Query("SELECT * FROM habit_template WHERE habitId = :id ORDER BY effective DESC LIMIT 1")
    suspend fun latestTemplate(id: String): HabitTemplate?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveTemplate(template: HabitTemplate)

    @Query("SELECT * FROM habit_session WHERE removed = 0 AND date <= :through ORDER BY date, recordedAtMillis")
    suspend fun sessions(through: String): List<HabitSession>

    @Query("SELECT * FROM habit_session WHERE id = :id")
    suspend fun session(id: String): HabitSession?

    @Query(
        "SELECT s.date, s.habitId, t.title, SUM(s.amount) AS amount, t.unit, t.measure " +
            "FROM habit_session s JOIN habit_template t ON t.habitId = s.habitId " +
            "AND t.effective = (SELECT MAX(v.effective) FROM habit_template v " +
            "WHERE v.habitId = s.habitId AND v.effective <= s.date) " +
            "WHERE s.date BETWEEN :first AND :through AND s.removed = 0 " +
            "GROUP BY s.date, s.habitId ORDER BY s.date, t.title",
    )
    suspend fun activity(first: String, through: String): List<HabitActivity>

    @Insert
    suspend fun insertSession(session: HabitSession)

    @Query("UPDATE habit_session SET amount = :amount, note = :note, changedAtMillis = :at WHERE id = :id AND removed = 0")
    suspend fun editSession(id: String, amount: Int, note: String, at: Long)

    @Query("UPDATE habit_session SET removed = 1, changedAtMillis = :at WHERE id = :id AND removed = 0")
    suspend fun removeSession(id: String, at: Long)

    @Query("SELECT EXISTS(SELECT 1 FROM habit_session WHERE habitId = :id AND date = :date AND removed = 0)")
    suspend fun hasSession(id: String, date: String): Boolean

    @Query("SELECT * FROM habit_skip WHERE date <= :through")
    suspend fun skips(through: String): List<HabitSkip>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun skip(value: HabitSkip)

    @Query("DELETE FROM habit_skip WHERE habitId = :id AND date = :date")
    suspend fun unskip(id: String, date: String)
}

internal data class HabitOverview(
    val id: String,
    val today: HabitConfig?,
    val next: HabitConfig,
    val sessions: List<HabitSession>,
    val totalToday: Long,
    val currentWeekTotal: Long,
    val skippedToday: Boolean,
    val visibleToday: Boolean,
    val streak: StreakStats,
    val versions: List<HabitVersion>,
) {
    fun configAt(date: LocalDate): HabitConfig? = versions.lastOrNull { it.effective <= date }?.config
}

internal class CustomHabitsStore(
    private val db: GeroDatabase,
    private val dao: HabitDao,
    private val clock: Clock = Clock.systemUTC(),
) {
    suspend fun overview(date: LocalDate, mode: DayMode): List<HabitOverview> = db.withTransaction {
        val day = date.toString()
        val recovery = db.dao().recoveryDates(day).map(LocalDate::parse).toSet()
        val sessions = dao.sessions(day).groupBy { it.habitId }
        val skips = dao.skips(day).groupBy { it.habitId }
        val firstWeekDay = date.minusDays(date.dayOfWeek.value.toLong() - 1).toString()
        dao.templates().groupBy { it.habitId }.map { (id, versions) ->
            val timeline = versions.map(HabitTemplate::version)
            val current = timeline.lastOrNull { it.effective <= date }?.config
            val logs = sessions[id].orEmpty()
            val totals = logs.groupBy { LocalDate.parse(it.date) }.mapValues { (_, values) ->
                values.sumOf { it.amount.toLong() }
            }
            val skipped = skips[id].orEmpty().map { LocalDate.parse(it.date) }.toSet()
            val visibleInMode = when (mode) {
                DayMode.NORMAL -> true
                DayMode.BUSY -> current?.showOnBusy == true
                DayMode.RECOVERY -> current?.showOnRecovery == true
            }
            HabitOverview(
                id, current, timeline.last().config, logs, totals[date] ?: 0L,
                logs.count { it.date >= firstWeekDay }.toLong(), date in skipped,
                visibleInMode && current?.loggable(date) == true && !timeline.last().config.archived,
                habitStats(timeline, date, totals, recovery, skipped), timeline,
            )
        }.sortedBy { it.next.title.lowercase() }
    }

    suspend fun save(id: String, today: LocalDate, config: HabitConfig) = db.withTransaction {
        config.validate()
        val existing = dao.latestTemplate(id)
        if (existing?.version()?.config == config) return@withTransaction
        val effective = if (existing == null) today else today.plusDays(1)
        dao.saveTemplate(HabitTemplate.of(id, effective, config))
    }

    suspend fun addSession(
        id: String, habitId: String, date: LocalDate, today: LocalDate, amount: Int, note: String,
    ) = db.withTransaction {
        require(date <= today && note.length <= 500)
        val day = date.toString()
        val config = requireNotNull(dao.template(habitId, day)).version().config
        require(config.loggable(date))
        require(amount in 1..1_000_000 && (config.measure != HabitMeasure.DONE || amount == 1))
        if (dao.session(id) != null) return@withTransaction
        if (config.measure == HabitMeasure.DONE && dao.hasSession(habitId, day)) return@withTransaction
        val now = clock.millis()
        dao.insertSession(HabitSession(id, habitId, day, amount, note.trim(), now, now))
        dao.unskip(habitId, day)
    }

    suspend fun editSession(sessionId: String, amount: Int, note: String) = db.withTransaction {
        val session = dao.session(sessionId) ?: return@withTransaction
        val config = requireNotNull(dao.template(session.habitId, session.date)).version().config
        require(amount in 1..1_000_000 && (config.measure != HabitMeasure.DONE || amount == 1))
        require(note.length <= 500)
        dao.editSession(sessionId, amount, note.trim(), clock.millis())
    }

    suspend fun removeSession(sessionId: String) {
        dao.removeSession(sessionId, clock.millis())
    }

    suspend fun skip(habitId: String, date: LocalDate, today: LocalDate) = db.withTransaction {
        require(date <= today)
        val day = date.toString()
        val config = requireNotNull(dao.template(habitId, day)).version().config
        if (config.scheduled(date) && !dao.hasSession(habitId, day)) {
            dao.skip(HabitSkip(habitId, day, clock.millis()))
        }
    }
}
