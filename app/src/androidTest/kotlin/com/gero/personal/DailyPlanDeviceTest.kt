package com.gero.personal

import android.database.sqlite.SQLiteDatabase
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
import com.gero.personal.domain.StarterProduct
import com.gero.personal.domain.StarterRoutine
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONObject
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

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
    fun yearlyActivityKeepsRecoverySeparateFromAnEarnedStreak() = runBlocking {
        withStore { store ->
            val date = store.start(StarterPlan()).date
            store.complete(date.toString(), "oral_am")
            store.checkIn(date, CheckIn(mode = DayMode.RECOVERY, sleepMinutes = 180))
            val year = store.journey(date.year)
            assertEquals(date.lengthOfYear(), year.days.size)
            assertEquals(listOf(date), year.days.filterValues { it.activity.hasRecords }.keys.toList())
            assertEquals(DayStatus.PROTECTED, year.days.getValue(date).streak)
            assertEquals(0, year.streak.earned)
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

    @Test
    fun repeatPresetKeepsSingleProductAndOriginalCompletion() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        Room.inMemoryDatabaseBuilder(ctx, GeroDatabase::class.java).build().withDatabase { database ->
            val clock = Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"), ZoneOffset.UTC)
            val store = DailyPlanStore(database, listOf(InitialRoutine("oral_am", "Morning care", "Guide")), clock)
            val preset = StarterPlan(
                products = listOf(StarterProduct("cleanser", "Gentle cleanser", "CLEANSER", null)),
                routines = listOf(StarterRoutine("body_daily", "Body care", "Guide", false)),
            )
            val first = store.start(preset)
            store.complete(first.date.toString(), "oral_am")
            store.installPreset(preset)
            val repeated = checkNotNull(store.loadToday())
            assertEquals("DONE", repeated.items.single { it.routineKey == "oral_am" }.status)
            assertEquals(1, repeated.items.count { it.routineKey == "body_daily" })
            assertEquals(1, database.careDao().products().first().count { it.presetId == "cleanser" })
        }
    }

    @Test
    fun replacingV1DatabaseWithCurrentSchemaRetainsHistory() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val ctx = instrumentation.targetContext
        val name = "gero-migration-${UUID.randomUUID()}.db"
        val file = ctx.getDatabasePath(name)
        check(file.parentFile?.mkdirs() == true || file.parentFile?.isDirectory == true)
        val schema = instrumentation.context.assets.open("com.gero.personal.data.GeroDatabase/1.json")
            .bufferedReader().use { JSONObject(it.readText()).getJSONObject("database") }
        try {
            SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
                val tables = schema.getJSONArray("entities")
                for (i in 0 until tables.length()) {
                    val table = tables.getJSONObject(i)
                    old.execSQL(table.getString("createSql").replace("\${TABLE_NAME}", table.getString("tableName")))
                }
                old.execSQL("INSERT INTO plan_settings VALUES(1,480,1380,30000,0,'2026-12-02','Asia/Jakarta')")
                old.execSQL("INSERT INTO daily_plan VALUES('2026-12-02','NORMAL',1)")
                old.execSQL(
                    "INSERT INTO routine_instance VALUES('2026-12-02','oral_am',0,'Morning care','Guide',1,'DONE',1)",
                )
                old.version = schema.getInt("version")
            }
            Room.databaseBuilder(ctx, GeroDatabase::class.java, name).build().withDatabase { modern ->
                val routine = modern.dao().routines("2026-12-02").single()
                assertEquals("DONE", routine.status)
                assertTrue(checkNotNull(modern.dao().settings()).weightVisible)
                assertTrue(modern.habits().templates().isEmpty())
            }
        } finally {
            ctx.deleteDatabase(name)
        }
        Unit
    }

    private suspend fun withStore(test: suspend (DailyPlanStore) -> Unit) {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        Room.inMemoryDatabaseBuilder(ctx, GeroDatabase::class.java).build().withDatabase { database ->
            val clock = Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"), ZoneOffset.UTC)
            test(DailyPlanStore(database, listOf(InitialRoutine("oral_am", "Morning care", "Care guide")), clock))
        }
    }

    private inline fun <T> GeroDatabase.withDatabase(test: (GeroDatabase) -> T): T = try {
        test(this)
    } finally {
        close()
    }
}
