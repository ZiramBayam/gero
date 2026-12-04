package com.gero.personal.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class CalendarMonthTest {
    @Test
    fun fourQuarterGridsContainEveryLeapYearDateOnce() {
        val quarters = listOf(1, 4, 7, 10).map { calendarWeeks(YearMonth.of(2028, it), 3) }
        val days = quarters.flatten().flatten().filterNotNull()
        assertEquals((1..366).map { LocalDate.ofYearDay(2028, it) }, days)
        assertEquals(true, quarters.all { quarter -> quarter.size in 13..14 && quarter.all { it.size == 7 } })
        assertEquals(LocalDate.of(2028, 1, 3), quarters.first()[1][0])
    }

    @Test
    fun startsOnMondayAndKeepsLeapDay() {
        val weeks = calendarWeeks(YearMonth.of(2028, 2))
        assertEquals(5, weeks.size)
        assertNull(weeks.first()[0])
        assertEquals(LocalDate.of(2028, 2, 1), weeks.first()[1])
        assertEquals(LocalDate.of(2028, 2, 29), weeks.last()[1])
        assertEquals(29, weeks.flatten().count { it != null })
    }
}
