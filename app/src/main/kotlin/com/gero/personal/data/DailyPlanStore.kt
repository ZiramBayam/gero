package com.gero.personal.data

import androidx.room.withTransaction
import com.gero.personal.domain.DayStatus
import com.gero.personal.domain.StarterPlan
import com.gero.personal.domain.StreakStats
import com.gero.personal.domain.dayStatus
import com.gero.personal.domain.streakStats
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

internal data class InitialRoutine(val key: String, val title: String, val guide: String)

internal data class TodayPlan(
    val date: LocalDate,
    val items: List<RoutineInstance>,
    val week: List<DayStatus>,
    val streak: StreakStats,
)

internal data class CompletionUndo(
    val date: String,
    val key: String,
    val revision: Long,
    val previousStatus: String,
)

internal class DailyPlanStore(
    private val database: GeroDatabase,
    private val initialRoutines: List<InitialRoutine>,
    private val clock: Clock = Clock.systemUTC(),
    private val defaultZone: ZoneId = ZoneId.of("Asia/Jakarta"),
) {
    private val dao = database.dao()

    suspend fun start(plan: StarterPlan): TodayPlan = database.withTransaction {
        dao.insertSettings(
            PlanSettings(
                wakeMinutes = plan.wakeMinutes,
                bedtimeMinutes = plan.bedtimeMinutes,
                dailyFoodBudget = plan.dailyFoodBudget,
                remindersEnabled = plan.remindersEnabled,
                startDate = LocalDate.now(clock.withZone(defaultZone)).toString(),
                zoneId = defaultZone.id,
            ),
        )
        checkNotNull(loadToday())
    }

    suspend fun loadToday(): TodayPlan? = database.withTransaction {
        val settings = dao.settings() ?: return@withTransaction null
        val date = LocalDate.now(clock.withZone(ZoneId.of(settings.zoneId)))
        val key = date.toString()
        if (dao.insertDay(DailyPlan(key)) != -1L) {
            dao.insertRoutines(initialRoutines.mapIndexed { index, routine ->
                RoutineInstance(key, routine.key, index, routine.title, routine.guide, required = true)
            })
        }
        val start = LocalDate.parse(settings.startDate)
        val totals = dao.requiredProgress(key).associateBy { LocalDate.parse(it.date) }
        fun status(day: LocalDate): DayStatus {
            if (day < start) return DayStatus.NOT_STARTED
            if (day > date) return DayStatus.OPEN
            val count = totals[day]
            return dayStatus(count?.required ?: 0, count?.completed ?: 0, isClosed = day < date)
        }
        val firstWeekDay = date.minusDays((date.dayOfWeek.value - 1).toLong())
        TodayPlan(
            date = date,
            items = dao.routines(key),
            week = (0L..6L).map { status(firstWeekDay.plusDays(it)) },
            streak = streakStats(
                generateSequence(start) { it.plusDays(1) }.takeWhile { it <= date }.map(::status).toList(),
            ),
        )
    }

    suspend fun complete(date: String, key: String): CompletionUndo? = database.withTransaction {
        val settings = dao.settings() ?: return@withTransaction null
        val today = LocalDate.now(clock.withZone(ZoneId.of(settings.zoneId))).toString()
        if (date != today) return@withTransaction null
        val task = dao.routine(date, key) ?: return@withTransaction null
        if (task.status == "DONE") return@withTransaction null
        if (!transition(task, "DONE")) return@withTransaction null
        CompletionUndo(date, key, task.revision + 1, task.status)
    }

    suspend fun undo(event: CompletionUndo): Boolean = database.withTransaction {
        val task = dao.routine(event.date, event.key) ?: return@withTransaction false
        if (task.revision != event.revision || task.status != "DONE") return@withTransaction false
        transition(task, event.previousStatus)
    }

    private suspend fun transition(task: RoutineInstance, to: String): Boolean {
        if (dao.transition(task.date, task.routineKey, task.revision, to) == 0) return false
        dao.appendChange(
            RoutineChange(
                date = task.date,
                routineKey = task.routineKey,
                fromStatus = task.status,
                toStatus = to,
                changedAtMillis = clock.millis(),
            ),
        )
        return true
    }
}
