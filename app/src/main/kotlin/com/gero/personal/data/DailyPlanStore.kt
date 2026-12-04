package com.gero.personal.data

import androidx.room.withTransaction
import com.gero.personal.domain.CheckIn
import com.gero.personal.domain.CareProductRole
import com.gero.personal.domain.CareProductStatus
import com.gero.personal.domain.CareRoutine
import com.gero.personal.domain.Comfort
import com.gero.personal.domain.DayMode
import com.gero.personal.domain.DayStatus
import com.gero.personal.domain.StarterPlan
import com.gero.personal.domain.StreakStats
import com.gero.personal.domain.dayStatus
import com.gero.personal.domain.streakStats
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

internal data class InitialRoutine(val key: String, val title: String, val guide: String, val required: Boolean = true)

internal data class TodayPlan(
    val date: LocalDate,
    val mode: DayMode,
    val shouldCheckIn: Boolean,
    val checkIn: CheckIn?,
    val protection: String?,
    val requirements: Set<String>,
    val items: List<RoutineInstance>,
    val week: List<DayStatus>,
    val streak: StreakStats,
)

internal data class CompletionUndo(
    val date: String,
    val key: String,
    val revision: Long,
    val previousStatus: String,
    val newStatus: String = "DONE",
)

internal class DailyPlanStore(
    private val database: GeroDatabase,
    private val initialRoutines: List<InitialRoutine>,
    private val clock: Clock = Clock.systemUTC(),
    private val defaultZone: ZoneId = ZoneId.of("Asia/Jakarta"),
) {
    private val dao = database.dao()
    private val preferences = database.routinePreferences()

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
        installPreset(plan, duringSetup = true)
        checkNotNull(loadToday())
    }

    suspend fun installPreset(plan: StarterPlan, duringSetup: Boolean = false) = database.withTransaction {
        val settings = checkNotNull(dao.settings())
        val today = today(settings)
        val starts = if (duringSetup) today else today.plusDays(1)
        val care = database.careDao()
        for (product in plan.products) {
            if (care.hasPresetProduct(product.id)) continue
            val role = CareProductRole.valueOf(product.role)
            val mask = when (role) {
                CareProductRole.CLEANSER, CareProductRole.MOISTURIZER ->
                    CareRoutine.entries.filter { "skin_am" in it.keys || "skin_pm" in it.keys }.fold(0) { sum, item -> sum or item.mask }
                CareProductRole.SUNSCREEN ->
                    CareRoutine.entries.filter { "skin_am" in it.keys }.fold(0) { sum, item -> sum or item.mask }
                CareProductRole.TOOTHPASTE ->
                    CareRoutine.entries.filter { "oral_am" in it.keys || "oral_pm" in it.keys }.fold(0) { sum, item -> sum or item.mask }
                CareProductRole.OTHER -> 0
            }
            care.saveProduct(CareProduct(
                name = product.name, role = role, status = CareProductStatus.IN_USE,
                routineMask = mask, notes = product.notes, presetId = product.id,
            ))
        }
        for (routine in plan.routines) {
            if (preferences.hasVersion(routine.id)) continue
            preferences.save(RoutineTemplate(
                routine.id, starts.toString(), routine.title, routine.guide, routine.required,
            ))
        }
    }

    suspend fun loadToday(): TodayPlan? = database.withTransaction {
        val settings = dao.settings() ?: return@withTransaction null
        val date = today(settings)
        val key = date.toString()
        ensureDay(date)
        val day = dao.day(key)
        val mode = DayMode.valueOf(day.mode)
        val checkIn = dao.checkIn(key)
        val tasks = dao.routines(key)
        val protection = preferences.overrides(key).firstOrNull { it.date == key }?.protection
        val start = LocalDate.parse(settings.startDate)
        val status = dayStatuses(start, date)
        val firstWeekDay = date.minusDays((date.dayOfWeek.value - 1).toLong())
        TodayPlan(
            date = date,
            mode = mode,
            shouldCheckIn = !day.checkedIn,
            protection = protection,
            requirements = tasks.filter { it.required }.map { it.routineKey }.toSet(),
            checkIn = checkIn?.let {
                CheckIn(
                    sleepStart = it.sleepStart,
                    sleepEnd = it.sleepEnd,
                    sleepMinutes = it.sleepMinutes,
                    comfort = it.comfort?.let(Comfort::valueOf),
                    availability = DayMode.valueOf(it.availability),
                    mode = mode,
                    discomfort = it.discomfort,
                    note = it.note,
                )
            },
            items = tasks.map {
                if (mode == DayMode.RECOVERY || protection == "PROTECTED") it.copy(required = false) else it
            },
            week = (0L..6L).map { status(firstWeekDay.plusDays(it)) },
            streak = stats(start, date, status),
        )
    }

    private suspend fun ensureDay(date: LocalDate) {
        val key = date.toString()
        if (dao.insertDay(DailyPlan(key)) != -1L) dao.insertRoutines(snapshots(date))
    }

    private suspend fun snapshots(date: LocalDate): List<RoutineInstance> {
        val key = date.toString()
        val weekday = 1 shl (date.dayOfWeek.value - 1)
        return templates(date).mapIndexedNotNull { index, template ->
            if (!template.enabled || template.weekdays and weekday == 0) null else RoutineInstance(
                date = key, routineKey = template.key, position = index, title = template.title,
                guide = template.guide, required = template.required, scheduledMinute = template.scheduledMinute,
            )
        }
    }

    suspend fun templates(effectiveDate: LocalDate): List<RoutineTemplate> {
        val versions = preferences.effective(effectiveDate.toString()).associateBy { it.key }
        return initialRoutines.map { routine ->
            versions[routine.key] ?: RoutineTemplate(
                routine.key, effectiveDate.toString(), routine.title, routine.guide, routine.required,
            )
        } + versions.values.filter { template -> initialRoutines.none { it.key == template.key } }.sortedBy { it.effective }
    }

    suspend fun saveTemplate(template: RoutineTemplate) = database.withTransaction {
        val settings = checkNotNull(dao.settings())
        require(template.title.isNotBlank() && template.title.length <= 100 && template.guide.length <= 4000)
        require(template.weekdays in 1..127 && (template.scheduledMinute == null || template.scheduledMinute in 0..1439))
        preferences.save(template.copy(effective = today(settings).plusDays(1).toString()))
    }

    suspend fun editDay(date: LocalDate, required: Set<String>, planProtection: String?) = database.withTransaction {
        val settings = checkNotNull(dao.settings())
        if (today(settings) != date) return@withTransaction
        require(planProtection == null || planProtection in setOf("PROTECTED", "NEUTRAL"))
        ensureDay(date)
        val key = date.toString()
        if (planProtection != "PROTECTED") {
            for (task in dao.routines(key)) dao.setRequired(key, task.routineKey, task.routineKey in required)
        }
        if (planProtection == null) preferences.clearOverride(key)
        else preferences.setOverride(DayOverride(key, planProtection))
    }

    suspend fun history(date: LocalDate): List<RoutineInstance> = database.withTransaction {
        val settings = dao.settings() ?: return@withTransaction emptyList()
        if (date < LocalDate.parse(settings.startDate) || date > today(settings)) return@withTransaction emptyList()
        val rows = dao.routines(date.toString())
        if (rows.isNotEmpty()) rows else snapshots(date)
    }

    suspend fun correct(date: LocalDate, key: String, done: Boolean): CompletionUndo? = database.withTransaction {
        val settings = dao.settings() ?: return@withTransaction null
        if (date < LocalDate.parse(settings.startDate) || date > today(settings)) return@withTransaction null
        ensureDay(date)
        val task = dao.routine(date.toString(), key) ?: return@withTransaction null
        val desired = if (done) "DONE" else "PENDING"
        if (task.status == desired || !transition(task, desired, edited = true)) return@withTransaction null
        CompletionUndo(task.date, key, task.revision + 1, task.status, desired)
    }

    suspend fun reschedule(task: RoutineInstance, minute: Int?) = database.withTransaction {
        require(minute == null || minute in 0..1439)
        val settings = dao.settings() ?: return@withTransaction
        if (today(settings).toString() == task.date) dao.reschedule(task.date, task.routineKey, minute)
    }

    suspend fun journey(year: Int): JourneyYear = database.withTransaction {
        val settings = checkNotNull(dao.settings())
        val today = today(settings)
        val start = LocalDate.parse(settings.startDate)
        val earliest = dao.earliestJourneyDate(settings.weightVisible)?.let(LocalDate::parse)?.let { minOf(it, start) } ?: start
        val startOfYear = LocalDate.of(year, 1, 1)
        val first = startOfYear.toString()
        val last = minOf(startOfYear.withDayOfYear(startOfYear.lengthOfYear()), today)
        val through = last.toString()
        val routines = dao.completedRoutines(first, through).groupBy { it.date }
        val sleep = dao.sleepRecords(first, through).associateBy { it.date }
        val habits = database.habits().activity(first, through).groupBy { it.date }
        val meals = database.nutritionDao().journeyMeals(first, through).groupBy { it.date }
        val logs = database.journeyLogs().records(first, through)
            .filter { settings.weightVisible || it.kind != "WEIGHT" }
            .groupBy { it.localDate }
        val status = dayStatuses(start, today)
        val days = (1..startOfYear.lengthOfYear()).map(startOfYear::withDayOfYear).associateWith { day ->
            val key = day.toString()
            JourneyDay(
                streak = status(day),
                activity = RecordedActivity(
                    routineTitles = routines[key]?.map { it.title }.orEmpty(),
                    sleepMinutes = sleep[key]?.sleepMinutes,
                    habits = habits[key].orEmpty(),
                    meals = meals[key].orEmpty(),
                    logs = logs[key].orEmpty(),
                ),
            )
        }
        JourneyYear(year, start, earliest, today, days, stats(maxOf(start, startOfYear), last, status))
    }

    private suspend fun dayStatuses(start: LocalDate, today: LocalDate): (LocalDate) -> DayStatus {
        val totals = dao.requiredProgress(today.toString()).associateBy { LocalDate.parse(it.date) }
        val protected = dao.recoveryDates(today.toString()).map(LocalDate::parse).toSet()
        val overrides = preferences.overrides(today.toString()).associate { LocalDate.parse(it.date) to it.protection }
        return { day ->
            when {
                day < start -> DayStatus.NOT_STARTED
                day > today -> DayStatus.OPEN
                else -> {
                    val count = totals[day]
                    dayStatus(
                        count?.required ?: 0,
                        count?.completed ?: 0,
                        isClosed = day < today,
                        isProtected = day in protected || overrides[day] == "PROTECTED",
                        neutral = overrides[day] == "NEUTRAL",
                    )
                }
            }
        }
    }

    private fun stats(start: LocalDate, today: LocalDate, status: (LocalDate) -> DayStatus): StreakStats =
        streakStats(generateSequence(start) { it.plusDays(1) }.takeWhile { it <= today }.map(status).toList())

    suspend fun checkIn(date: LocalDate, value: CheckIn?): TodayPlan = database.withTransaction {
        val current = checkNotNull(loadToday())
        if (current.date != date) return@withTransaction current

        val key = date.toString()
        if (value == null) {
            dao.skipCheckIn(key)
        } else {
            dao.saveCheckIn(
                DailyCheckIn(
                    date = key,
                    sleepStart = value.sleepStart,
                    sleepEnd = value.sleepEnd,
                    sleepMinutes = value.sleepMinutes,
                    comfort = value.comfort?.name,
                    availability = value.availability.name,
                    discomfort = value.discomfort,
                    note = value.note,
                ),
            )
            dao.applyDayMode(key, value.mode.name)
        }
        checkNotNull(loadToday())
    }

    suspend fun complete(date: String, key: String): CompletionUndo? = changeCurrent(date, key, "DONE")

    suspend fun skip(date: String, key: String): CompletionUndo? = changeCurrent(date, key, "SKIPPED")

    private suspend fun changeCurrent(date: String, key: String, desired: String): CompletionUndo? = database.withTransaction {
        val settings = dao.settings() ?: return@withTransaction null
        val today = today(settings).toString()
        if (date != today) return@withTransaction null
        val task = dao.routine(date, key) ?: return@withTransaction null
        if (task.status == desired || task.status == "DONE") return@withTransaction null
        if (!transition(task, desired)) return@withTransaction null
        CompletionUndo(date, key, task.revision + 1, task.status, desired)
    }

    suspend fun undo(event: CompletionUndo): Boolean = database.withTransaction {
        val task = dao.routine(event.date, event.key) ?: return@withTransaction false
        if (task.revision != event.revision || task.status != event.newStatus) return@withTransaction false
        transition(task, event.previousStatus)
    }

    private fun today(settings: PlanSettings): LocalDate =
        LocalDate.now(clock.withZone(ZoneId.of(settings.zoneId)))

    private suspend fun transition(task: RoutineInstance, to: String, edited: Boolean = false): Boolean {
        val now = clock.millis()
        if (dao.transition(task.date, task.routineKey, task.revision, to, now.takeIf { edited }) == 0) return false
        dao.appendChange(
            RoutineChange(
                date = task.date,
                routineKey = task.routineKey,
                fromStatus = task.status,
                toStatus = to,
                changedAtMillis = now,
            ),
        )
        return true
    }
}
