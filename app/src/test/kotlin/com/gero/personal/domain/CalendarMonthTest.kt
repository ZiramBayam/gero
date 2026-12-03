package com.gero.personal.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class CalendarMonthTest {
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
