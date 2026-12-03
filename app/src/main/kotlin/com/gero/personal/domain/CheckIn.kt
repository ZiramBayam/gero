package com.gero.personal.domain

internal enum class DayMode { NORMAL, BUSY, RECOVERY }

internal enum class Comfort { GOOD, OKAY, LOW }

internal data class CheckIn(
    val sleepStart: Int? = null,
    val sleepEnd: Int? = null,
    val sleepMinutes: Int? = null,
    val comfort: Comfort? = null,
    val availability: DayMode = DayMode.NORMAL,
    val mode: DayMode = DayMode.NORMAL,
    val discomfort: Boolean = false,
    val note: String = "",
)

internal fun overnightMinutes(start: Int, end: Int): Int? =
    ((end - start + 1440) % 1440).takeIf { it > 0 }

internal fun suggestMode(
    sleepMinutes: Int?,
    comfort: Comfort?,
    availability: DayMode,
    discomfort: Boolean,
): DayMode? = when {
    discomfort || comfort == Comfort.LOW || availability == DayMode.RECOVERY ||
        (sleepMinutes != null && sleepMinutes < 300) -> DayMode.RECOVERY
    availability == DayMode.BUSY || (sleepMinutes != null && sleepMinutes < 420) -> DayMode.BUSY
    sleepMinutes != null -> DayMode.NORMAL
    else -> null
}
