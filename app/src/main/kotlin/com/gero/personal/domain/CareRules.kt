package com.gero.personal.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

internal enum class MaintenanceRepeat { WEEKDAYS, MONTHLY, DAYS, MONTHS, AS_NEEDED }

internal data class MaintenanceCadence(
    val repeat: MaintenanceRepeat,
    val every: Int = 1,
    val weekdays: Set<DayOfWeek> = emptySet(),
) {
    init {
        require(
            when (repeat) {
                MaintenanceRepeat.WEEKDAYS -> weekdays.isNotEmpty()
                MaintenanceRepeat.MONTHLY -> every in 1..31
                MaintenanceRepeat.DAYS -> every in 1..3650
                MaintenanceRepeat.MONTHS -> every in 1..120
                MaintenanceRepeat.AS_NEEDED -> true
            },
        )
    }

    fun firstDue(from: LocalDate): LocalDate? = when (repeat) {
        MaintenanceRepeat.WEEKDAYS -> (0L..6).map(from::plusDays).first { it.dayOfWeek in weekdays }
        MaintenanceRepeat.MONTHLY -> {
            val month = YearMonth.from(from)
            val thisMonth = month.onDay(every)
            if (thisMonth >= from) thisMonth else month.plusMonths(1).onDay(every)
        }
        MaintenanceRepeat.DAYS -> from.plusDays(every.toLong())
        MaintenanceRepeat.MONTHS -> from.plusMonths(every.toLong())
        MaintenanceRepeat.AS_NEEDED -> null
    }

    fun after(due: LocalDate?, today: LocalDate, completed: Boolean): LocalDate? {
        val occurrence = maxOf(due ?: today, today)
        return when (repeat) {
            MaintenanceRepeat.DAYS, MaintenanceRepeat.MONTHS -> firstDue(if (completed) today else occurrence)
            MaintenanceRepeat.WEEKDAYS, MaintenanceRepeat.MONTHLY -> firstDue(occurrence.plusDays(1))
            MaintenanceRepeat.AS_NEEDED -> null
        }
    }
}

private fun YearMonth.onDay(day: Int): LocalDate = atDay(minOf(day, lengthOfMonth()))

internal enum class CareProductStatus {
    IN_USE, UNOPENED, LOW, EMPTY, PAUSED, DISCONTINUED;

    val active get() = this == IN_USE || this == LOW
    val needsRestock get() = this == LOW || this == EMPTY
}

internal enum class CareProductRole { CLEANSER, MOISTURIZER, SUNSCREEN, TOOTHPASTE, OTHER }

internal enum class CareRoutine(val mask: Int, val keys: Set<String>, val articleId: String) {
    MORNING(1, setOf("skin_am"), "face"),
    EVENING(2, setOf("skin_pm"), "face"),
    ORAL(4, setOf("oral_am", "oral_pm"), "oral"),
}

internal fun showCareStep(statuses: List<CareProductStatus>): Boolean =
    statuses.isEmpty() || statuses.any { it.active }

private fun careStepRole(routine: CareRoutine, guide: String): CareProductRole? = when (routine) {
    CareRoutine.MORNING, CareRoutine.EVENING -> when {
        "bersihkan wajah" in guide.lowercase() -> CareProductRole.CLEANSER
        "pelembap" in guide.lowercase() -> CareProductRole.MOISTURIZER
        "sunscreen" in guide.lowercase() || "tabir surya" in guide.lowercase() -> CareProductRole.SUNSCREEN
        else -> null
    }
    CareRoutine.ORAL -> null
}

internal fun activeCareSteps(
    routine: CareRoutine,
    steps: List<String>,
    statusByRole: Map<CareProductRole, List<CareProductStatus>>,
): List<String> = steps.filter { step ->
    val statuses = careStepRole(routine, step)?.let(statusByRole::get).orEmpty()
    showCareStep(statuses)
}
