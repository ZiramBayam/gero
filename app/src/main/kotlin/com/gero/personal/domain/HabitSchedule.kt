package com.gero.personal.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit

internal enum class HabitMeasure { DONE, MINUTES, QUANTITY }

internal enum class HabitCadence { DAILY, WEEKDAYS, INTERVAL, WEEKLY_FLEX, AS_NEEDED }

internal data class HabitConfig(
    val title: String,
    val measure: HabitMeasure,
    val target: Int,
    val unit: String,
    val cadence: HabitCadence,
    val start: LocalDate,
    val weekdays: Set<Int> = emptySet(),
    val interval: Int = 1,
    val trackStreak: Boolean = false,
    val description: String = "",
    val guide: String = "",
    val category: String = "",
    val icon: String = "",
    val windowStart: Int? = null,
    val windowEnd: Int? = null,
    val reminderMinutes: Int? = null,
    val showOnBusy: Boolean = true,
    val showOnRecovery: Boolean = false,
    val progressionIncrement: Int? = null,
    val progressionCap: Int? = null,
    val archived: Boolean = false,
) {
    fun validate() {
        require(title.isNotBlank() && title.length <= 100)
        require(target in 1..1_000_000 && (measure != HabitMeasure.DONE || cadence == HabitCadence.WEEKLY_FLEX || target == 1))
        require(measure != HabitMeasure.QUANTITY || unit.isNotBlank())
        require(cadence != HabitCadence.WEEKDAYS || weekdays.isNotEmpty())
        require(weekdays.all { it in 1..7 } && interval in 1..365)
        require(description.length <= 500 && guide.length <= 4000 && unit.length <= 30)
        require(listOfNotNull(windowStart, windowEnd, reminderMinutes).all { it in 0..1439 })
        require(progressionIncrement == null || (measure != HabitMeasure.DONE && progressionIncrement in 1..1_000_000))
        require(progressionCap == null || (progressionIncrement != null && progressionCap in target..1_000_000))
    }

    fun scheduled(day: LocalDate): Boolean {
        if (archived || day < start) return false
        return when (cadence) {
            HabitCadence.DAILY -> true
            HabitCadence.WEEKDAYS -> day.dayOfWeek.value in weekdays
            HabitCadence.INTERVAL -> ChronoUnit.DAYS.between(start, day) % interval == 0L
            HabitCadence.WEEKLY_FLEX, HabitCadence.AS_NEEDED -> false
        }
    }

    fun loggable(day: LocalDate): Boolean =
        !archived && day >= start && (scheduled(day) || cadence in setOf(HabitCadence.AS_NEEDED, HabitCadence.WEEKLY_FLEX))
}

internal data class HabitVersion(val effective: LocalDate, val config: HabitConfig)

internal fun habitStats(
    versions: List<HabitVersion>,
    today: LocalDate,
    totals: Map<LocalDate, Long>,
    recovery: Set<LocalDate>,
    skipped: Set<LocalDate> = emptySet(),
): StreakStats {
    val timeline = versions.sortedBy { it.effective }
    val first = timeline.firstOrNull()?.effective ?: return StreakStats(0, 0, 0)
    var index = 0
    val statuses = generateSequence(first) { it.plusDays(1) }.takeWhile { it <= today }.mapNotNull { day ->
        while (index + 1 < timeline.size && timeline[index + 1].effective <= day) index++
        val config = timeline[index].config
        if (!config.trackStreak || !config.scheduled(day)) return@mapNotNull null
        when {
            day in recovery -> DayStatus.PROTECTED
            (totals[day] ?: 0) >= config.target -> DayStatus.EARNED
            day < today || day in skipped -> DayStatus.MISSED
            else -> DayStatus.OPEN
        }
    }
    return streakStats(statuses.toList())
}
