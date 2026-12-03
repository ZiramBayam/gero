package com.gero.personal

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gero.personal.data.DailyPlanStore
import com.gero.personal.data.GeroDatabase
import com.gero.personal.data.InitialRoutine
import com.gero.personal.domain.CheckIn
import com.gero.personal.domain.DayMode
import com.gero.personal.domain.DayStatus
import com.gero.personal.domain.StarterPlan
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

@RunWith(AndroidJUnit4::class)
class DailyPlanDeviceTest {
    @Test
    fun simultaneousDoneCreatesOneChangeAndUndoRemovesCredit() = runBlocking {
        withStore { store ->
            val date = store.start(StarterPlan()).date.toString()
            val results = listOf(
                async { store.complete(date, "oral_am") },
                async { store.complete(date, "oral_am") },
            ).awaitAll()
            val change = results.filterNotNull().single()
            assertEquals(1, store.loadToday()?.streak?.current)
            assertTrue(store.undo(change))
            assertFalse(store.undo(change))
            assertEquals(0, store.loadToday()?.streak?.current)
            assertNull(store.complete("2026-12-01", "oral_am"))
        }
    }

    @Test
    fun recoveryPersistsCompletedCareAndProtectsDate() = runBlocking {
        withStore { store ->
            val today = store.start(StarterPlan())
            assertTrue(today.shouldCheckIn)
            store.complete(today.date.toString(), "oral_am")
            val recovery = store.checkIn(today.date, CheckIn(mode = DayMode.RECOVERY, sleepMinutes = 180))
            assertFalse(recovery.shouldCheckIn)
            assertEquals("DONE", recovery.items.single().status)
            assertFalse(recovery.items.single().required)
            assertEquals(DayStatus.PROTECTED, recovery.week[today.date.dayOfWeek.value - 1])
            assertEquals(0, recovery.streak.current)
        }
    }

    @Test
    fun repeatedStartKeepsSettingsAndRealHistory() = runBlocking {
        withStore { store ->
            val first = store.start(StarterPlan(dailyFoodBudget = 21_000))
            store.complete(first.date.toString(), "oral_am")
            val again = store.start(StarterPlan(dailyFoodBudget = 25_000))
            assertEquals(first.date, again.date)
            assertEquals("DONE", again.items.single().status)
            assertEquals(1, again.streak.current)
        }
    }

    private suspend fun withStore(test: suspend (DailyPlanStore) -> Unit) {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        Room.inMemoryDatabaseBuilder(ctx, GeroDatabase::class.java).build().use { database ->
            val clock = Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"), ZoneOffset.UTC)
            test(DailyPlanStore(database, listOf(InitialRoutine("oral_am", "Morning care", "Care guide")), clock))
        }
    }
}
