package com.gero.personal.domain

import java.time.LocalDate
import java.time.YearMonth

internal fun calendarWeeks(month: YearMonth, months: Int = 1): List<List<LocalDate?>> {
    val start = month.atDay(1)
    val end = month.plusMonths(months.toLong()).atDay(1)
    val padding = start.dayOfWeek.value - 1
    val dates = generateSequence(start) { it.plusDays(1) }.takeWhile { it < end }.toList()
    val days = List<LocalDate?>(padding) { null } + dates
    return days.chunked(7).map { week -> week + List(7 - week.size) { null } }
}
