package com.gero.personal.domain

import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

internal enum class JourneyLogKind { ACTIVITY, SLEEP, WEIGHT }
internal enum class JourneyMovement { WALK, STRENGTH, CYCLING, OTHER }
internal enum class JourneyLogSource { MANUAL, HEALTH_CONNECT }
internal enum class JourneyPhotoCategory { GENERAL, SKIN, BODY }

internal data class JourneySleepRange(val start: ZonedDateTime, val end: ZonedDateTime) {
    val minutes: Int get() = Duration.between(start, end).toMinutes().toInt()
}

internal fun journeySleepRange(day: LocalDate, start: LocalTime, wake: LocalTime, zone: ZoneId): JourneySleepRange? {
    if (start == wake) return null
    val startDay = if (start > wake) day.minusDays(1) else day
    return JourneySleepRange(startDay.atTime(start).atZone(zone), day.atTime(wake).atZone(zone))
        .takeIf { it.minutes in 1..1440 }
}

internal data class JourneyWeek(
    val monday: LocalDate,
    val count: Int,
    val total: Double?,
    val mean: Double?,
    val median: Double?,
)

internal fun journeyWeeklyStats(
    first: LocalDate,
    through: LocalDate,
    samples: Map<LocalDate, List<Double>>,
): List<JourneyWeek> {
    require(first <= through)
    val week = TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)
    val byWeek = samples.entries.filter { it.key in first..through }.groupBy { it.key.with(week) }
    return generateSequence(first.with(week)) { it.plusWeeks(1) }.takeWhile { it <= through }.map { monday ->
        val values = byWeek[monday].orEmpty().flatMap { it.value }.sorted()
        if (values.isEmpty()) {
            JourneyWeek(monday, 0, null, null, null)
        } else {
            val middle = values.size / 2
            val median = if (values.size % 2 == 0) (values[middle - 1] + values[middle]) / 2 else values[middle]
            JourneyWeek(monday, values.size, values.sum(), values.average(), median)
        }
    }.toList()
}

internal fun journeyInputTime(input: String): LocalTime? = clockMinutes(input)?.let { LocalTime.of(it / 60, it % 60) }
