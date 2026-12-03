package com.gero.personal.data

import com.gero.personal.domain.DayStatus
import com.gero.personal.domain.StreakStats
import java.time.LocalDate
import java.time.YearMonth

internal data class RecordedActivity(
    val routineTitles: List<String> = emptyList(),
    val sleepMinutes: Int? = null,
    val habits: List<HabitActivity> = emptyList(),
    val meals: List<JourneyMealRecord> = emptyList(),
    val logs: List<JourneyLogEntity> = emptyList(),
) {
    val hasRecords: Boolean
        get() = routineTitles.isNotEmpty() || sleepMinutes != null || habits.isNotEmpty() ||
            meals.isNotEmpty() || logs.isNotEmpty()
}

internal data class JourneyDay(
    val streak: DayStatus,
    val activity: RecordedActivity = RecordedActivity(),
)

internal data class JourneyMonth(
    val month: YearMonth,
    val start: LocalDate,
    val today: LocalDate,
    val days: Map<LocalDate, JourneyDay>,
    val streak: StreakStats,
)
