package com.gero.personal.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeroWidgetTest {
    private val today = "2026-12-03"
    private val morning = GeroWidgetRoutine("skin_am", required = true, status = "PENDING", revision = 0)
    private val evening = GeroWidgetRoutine("skin_pm", required = true, status = "PENDING", revision = 1)

    @Test
    fun multipleRequiredRoutinesShowNextWithoutAQuickAction() {
        val state = projectGeroWidget(today, listOf(morning, evening), checkInNeeded = false)
        assertEquals(GeroWidgetRoutineLabel.MORNING, state.next)
        assertEquals(2, state.required)
        assertEquals(0, state.completed)
        assertNull(state.target)
    }

    @Test
    fun onlyOnePendingRequiredRoutineCanBeCompletedWithItsRevision() {
        val state = projectGeroWidget(today, listOf(morning.copy(status = "DONE"), evening, morning.copy(required = false)), checkInNeeded = false)
        assertEquals(GeroWidgetRoutineLabel.EVENING, state.next)
        assertEquals(GeroWidgetTarget(today, "skin_pm", 1), state.target)
        assertEquals(1, state.completed)
    }

    @Test
    fun yesterdayAndAlreadyCompletedCannotAwardToday() {
        val original = GeroWidgetTarget(today, "skin_pm", 1)
        assertFalse(projectGeroWidget("2026-12-04", listOf(evening), checkInNeeded = false).allows(original))
        assertFalse(projectGeroWidget(today, listOf(evening.copy(status = "DONE")), checkInNeeded = false).allows(original))
    }

    @Test
    fun revisionChangeInvalidatesPreviousActionEvenIfTaskIsPendingAgain() {
        val current = projectGeroWidget(today, listOf(evening.copy(revision = 3)), checkInNeeded = false)
        assertFalse(current.allows(GeroWidgetTarget(today, "skin_pm", 1)))
        assertTrue(current.allows(GeroWidgetTarget(today, "skin_pm", 3)))
    }

    @Test
    fun checkInAndRecoverySuppressQuickCompletion() {
        assertNull(projectGeroWidget(today, listOf(evening), checkInNeeded = true).target)
        val recovery = projectGeroWidget(today, listOf(evening.copy(required = false)), checkInNeeded = false)
        assertNull(recovery.target)
        assertEquals(0, recovery.required)
    }

    @Test
    fun unknownRoutineHasOnlyAGenericLabelAndNoQuickAction() {
        val state = projectGeroWidget(today, listOf(morning.copy(key = "custom-private")), checkInNeeded = false)
        assertEquals(GeroWidgetRoutineLabel.CARE, state.next)
        assertNull(state.target)
    }
}
