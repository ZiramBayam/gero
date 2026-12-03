package com.gero.personal

import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.gero.personal.data.GeroBackupStore
import com.gero.personal.data.GeroDatabase
import com.gero.personal.data.HabitSession
import com.gero.personal.data.HabitTemplate
import com.gero.personal.data.JourneyPhotoEntity
import com.gero.personal.data.OneTimeReminder
import com.gero.personal.data.ReminderPreferences
import com.gero.personal.domain.HabitCadence
import com.gero.personal.domain.HabitConfig
import com.gero.personal.domain.HabitMeasure
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.util.UUID

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class BackupDeviceTest {
    @Test
    fun contentBackupRestoresHabitReminderAndPrivatePhoto() = runBlocking {
        withBackupFixture { context, database, uri ->
            val date = LocalDate.parse("2026-12-02")
            val config = HabitConfig("Stretch", HabitMeasure.MINUTES, 30, "min", HabitCadence.DAILY, date)
            val template = HabitTemplate.of("stretch", date, config)
            val session = HabitSession("session", "stretch", date.toString(), 20, "", 1, 1)
            val reminder = OneTimeReminder("reminder", "Call mechanic", "", date.toString(), 600, true, false)
            val preferences = ReminderPreferences(quietStart = 1320, snoozeMinutes = 30)
            val photo = JourneyPhotoEntity("photo", date.toString(), "GENERAL", "", "${UUID.randomUUID()}.jpg", 1, 1)
            val photoDir = File(context.filesDir, "journey-photos").also { check(it.mkdir()) }
            val file = File(photoDir, photo.fileName)
            val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            try {
                file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
            } finally {
                bitmap.recycle()
            }
            val photoBytes = file.readBytes()
            database.habits().saveTemplate(template)
            database.habits().insertSession(session)
            database.reminders().insert(reminder.copy(scheduledForMillis = 600))
            database.reminders().savePreferences(preferences)
            database.journeyLogs().insert(photo)

            val backup = GeroBackupStore(database, context)
            backup.exportTo(uri, includePhotos = true)
            backup.reset()
            assertNull(database.habits().session(session.id))
            assertTrue(photoDir.listFiles().orEmpty().isEmpty())
            val preview = backup.preview(uri)
            assertEquals(1, preview.photoCount)
            backup.restore(preview)

            assertEquals(template, database.habits().templates().single())
            assertEquals(session, database.habits().session(session.id))
            assertEquals(reminder, database.reminders().reminder(reminder.id))
            assertEquals(preferences, database.reminders().preferences())
            val restoredPhoto = checkNotNull(database.journeyLogs().photo(photo.id))
            assertEquals(photo, restoredPhoto.copy(fileName = photo.fileName))
            assertArrayEquals(photoBytes, File(photoDir, restoredPhoto.fileName).readBytes())

            checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(byteArrayOf(0, 1, 2)) }
            assertTrue(runCatching { backup.preview(uri) }.isFailure)
            assertEquals(session, database.habits().session(session.id))
        }
    }

    @Test
    fun restoresFixedBackupFromSchemaTwo() = runBlocking {
        withBackupFixture { context, database, uri ->
            val assets = InstrumentationRegistry.getInstrumentation().context.assets
            assets.open("synthetic-backup-v2.zip").use { input ->
                checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { input.copyTo(it) }
            }
            val backup = GeroBackupStore(database, context)
            backup.restore(backup.preview(uri))

            assertEquals(42_000L, checkNotNull(database.dao().settings()).dailyFoodBudget)
            val routine = database.dao().routines("2000-01-01").single()
            assertEquals("oral_am", routine.routineKey)
            assertEquals("DONE", routine.status)
        }
    }

    private suspend fun withBackupFixture(test: suspend (Context, GeroDatabase, Uri) -> Unit) {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val root = Files.createTempDirectory(target.cacheDir.toPath(), "backup-test-").toFile()
        val context = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getCacheDir(): File = root
            override fun getFilesDir(): File = root
        }
        val resolver = target.contentResolver
        val uri = checkNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "gero-test-${UUID.randomUUID()}.zip")
            put(MediaStore.MediaColumns.MIME_TYPE, "application/zip")
        }))
        val database = Room.inMemoryDatabaseBuilder(target, GeroDatabase::class.java).build()
        try {
            test(context, database, uri)
        } finally {
            database.close()
            resolver.delete(uri, null, null)
            root.deleteRecursively()
        }
    }
}
