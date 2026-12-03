package com.gero.personal.domain

import java.time.LocalDateTime
import java.time.LocalTime

internal data class QuietHours(val start: Int = 23 * 60, val end: Int = 7 * 60, val enabled: Boolean = true) {
    fun contains(minutes: Int): Boolean {
        if (!enabled || start == end) return false
        return if (start < end) minutes in start until end else minutes >= start || minutes < end
    }

    fun defer(time: LocalDateTime): LocalDateTime {
        val minutes = time.hour * 60 + time.minute
        if (!contains(minutes)) return time
        val date = if (start > end && minutes >= start) time.toLocalDate().plusDays(1) else time.toLocalDate()
        return date.atTime(LocalTime.of(end / 60, end % 60))
    }

    fun schedule(time: LocalDateTime, now: LocalDateTime, override: Boolean, sameDate: Boolean): LocalDateTime? {
        val due = if (override) time else defer(time)
        if (due <= now || sameDate && due.toLocalDate() != time.toLocalDate()) return null
        return due
    }
}
