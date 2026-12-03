package com.gero.personal.domain

import java.time.LocalDate
import java.time.YearMonth

internal fun calendarWeeks(month: YearMonth): List<List<LocalDate?>> {
    val padding = month.atDay(1).dayOfWeek.value - 1
    val days = List<LocalDate?>(padding) { null } + (1..month.lengthOfMonth()).map(month::atDay)
    return days.chunked(7).map { week -> week + List(7 - week.size) { null } }
}
