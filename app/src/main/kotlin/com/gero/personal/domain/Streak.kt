package com.gero.personal.domain

internal enum class DayStatus { EARNED, PROTECTED, NEUTRAL, MISSED, OPEN, NOT_STARTED }

internal data class StreakStats(val current: Int, val longest: Int, val earned: Int)

internal fun dayStatus(
    required: Int,
    completed: Int,
    isClosed: Boolean,
    isProtected: Boolean = false,
    neutral: Boolean = false,
): DayStatus = when {
    isProtected -> DayStatus.PROTECTED
    required == 0 && neutral -> DayStatus.NEUTRAL
    required > 0 && completed == required -> DayStatus.EARNED
    isClosed -> DayStatus.MISSED
    else -> DayStatus.OPEN
}

internal fun streakStats(days: List<DayStatus>): StreakStats {
    var current = 0
    var longest = 0
    var earned = 0
    for (day in days) {
        when (day) {
            DayStatus.EARNED -> {
                current++
                earned++
                longest = maxOf(longest, current)
            }
            DayStatus.MISSED -> current = 0
            else -> Unit
        }
    }
    return StreakStats(current, longest, earned)
}
