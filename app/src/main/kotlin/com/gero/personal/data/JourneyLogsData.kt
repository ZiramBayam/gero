package com.gero.personal.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.withTransaction
import com.gero.personal.domain.Comfort
import com.gero.personal.domain.JourneyLogKind
import com.gero.personal.domain.JourneyLogSource
import com.gero.personal.domain.JourneyMovement
import com.gero.personal.domain.JourneyPhotoCategory
import com.gero.personal.domain.journeySleepRange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

@Entity(tableName = "journey_log", indices = [Index(value = ["localDate", "kind"])])
internal data class JourneyLogEntity(
    @PrimaryKey val id: String,
    val kind: String,
    val localDate: String,
    val zoneId: String,
    val timestamp: Long,
    val source: String,
    val durationMinutes: Int?,
    val sleepStart: Long?,
    val sleepEnd: Long?,
    val movement: String?,
    val distanceMeters: Int?,
    val steps: Int?,
    val comfort: String?,
    val weightGrams: Int?,
    val note: String,
    val createdAt: Long,
    val changedAt: Long,
    val removedAt: Long? = null,
) {
    fun draft() = JourneyLogDraft(
        id, JourneyLogKind.valueOf(kind), LocalDate.parse(localDate), ZoneId.of(zoneId),
        Instant.ofEpochMilli(timestamp).atZone(ZoneId.of(zoneId)).toLocalTime(),
        durationMinutes, sleepStart?.let(::localTime), sleepEnd?.let(::localTime),
        movement?.let(JourneyMovement::valueOf), distanceMeters, steps, comfort?.let(Comfort::valueOf),
        weightGrams, note,
    )

    private fun localTime(instant: Long) = Instant.ofEpochMilli(instant).atZone(ZoneId.of(zoneId)).toLocalTime()
}

@Entity(tableName = "journey_photo", indices = [Index(value = ["localDate"]), Index(value = ["fileName"], unique = true)])
internal data class JourneyPhotoEntity(
    @PrimaryKey val id: String,
    val localDate: String,
    val category: String,
    val note: String,
    val fileName: String,
    val createdAt: Long,
    val changedAt: Long,
    val removedAt: Long? = null,
)

@Dao
internal interface JourneyLogsDao {
    @Query("SELECT * FROM journey_log WHERE removedAt IS NULL AND localDate BETWEEN :first AND :through ORDER BY timestamp DESC, id")
    suspend fun records(first: String, through: String): List<JourneyLogEntity>

    @Query("SELECT * FROM journey_log WHERE id = :id")
    suspend fun record(id: String): JourneyLogEntity?

    @Insert
    suspend fun insert(record: JourneyLogEntity)

    @Update
    suspend fun edit(record: JourneyLogEntity)

    @Query("UPDATE journey_log SET removedAt = :now, changedAt = :now WHERE id = :id AND removedAt IS NULL")
    suspend fun remove(id: String, now: Long)

    @Query("SELECT * FROM journey_photo WHERE removedAt IS NULL ORDER BY localDate DESC, changedAt DESC, id")
    suspend fun photos(): List<JourneyPhotoEntity>

    @Query("SELECT * FROM journey_photo WHERE removedAt IS NOT NULL")
    suspend fun deletedPhotos(): List<JourneyPhotoEntity>

    @Query("SELECT * FROM journey_photo WHERE id = :id")
    suspend fun photo(id: String): JourneyPhotoEntity?

    @Insert
    suspend fun insert(photo: JourneyPhotoEntity)

    @Update
    suspend fun edit(photo: JourneyPhotoEntity)

    @Query("UPDATE journey_photo SET removedAt = :now, changedAt = :now WHERE id = :id AND removedAt IS NULL")
    suspend fun removePhoto(id: String, now: Long)

    @Query("DELETE FROM journey_photo WHERE id = :id AND removedAt IS NOT NULL")
    suspend fun clearDeletedPhoto(id: String)
}

internal data class JourneyLogDraft(
    val id: String,
    val kind: JourneyLogKind,
    val date: LocalDate,
    val zone: ZoneId,
    val time: LocalTime,
    val durationMinutes: Int? = null,
    val sleepStart: LocalTime? = null,
    val sleepEnd: LocalTime? = null,
    val movement: JourneyMovement? = null,
    val distanceMeters: Int? = null,
    val steps: Int? = null,
    val comfort: Comfort? = null,
    val weightGrams: Int? = null,
    val note: String = "",
)

internal data class JourneyLogsDay(
    val sleepMinutes: Int?,
    val walksMinutes: List<Int>,
    val movementMinutes: Int?,
    val movementComfortable: Boolean?,
    val records: List<JourneyLogEntity>,
)

internal fun journeyPhotosDirectory(context: Context): File = File(context.filesDir, "journey-photos")

internal class JourneyLogsStore(
    private val db: RoomDatabase,
    private val dao: JourneyLogsDao,
    context: Context,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val app = context.applicationContext
    private val photoDirectory = journeyPhotosDirectory(app)

    suspend fun records(first: LocalDate, through: LocalDate): List<JourneyLogEntity> =
        dao.records(first.toString(), through.toString())

    suspend fun daily(first: LocalDate, through: LocalDate): Map<LocalDate, JourneyLogsDay> =
        records(first, through).groupBy { LocalDate.parse(it.localDate) }.mapValues { (_, items) ->
            val movement = items.filter { it.kind == JourneyLogKind.ACTIVITY.name }
            val reported = movement.mapNotNull { it.comfort }
            JourneyLogsDay(
                items.filter { it.kind == JourneyLogKind.SLEEP.name }.mapNotNull { it.durationMinutes }.maxOrNull(),
                movement.filter { it.movement == JourneyMovement.WALK.name }.mapNotNull { it.durationMinutes },
                movement.mapNotNull { it.durationMinutes }.takeIf(List<Int>::isNotEmpty)?.sum(),
                reported.takeIf(List<String>::isNotEmpty)?.none { it == Comfort.LOW.name },
                items,
            )
        }

    suspend fun save(draft: JourneyLogDraft): JourneyLogEntity = db.withTransaction {
        val previous = dao.record(draft.id)
        require(previous == null || (previous.removedAt == null && previous.kind == draft.kind.name))
        require(draft.id.isNotBlank() && draft.id.length <= 100 && draft.note.length <= 500)
        require(draft.date <= LocalDate.now(clock.withZone(draft.zone)))
        val activity = draft.kind == JourneyLogKind.ACTIVITY
        val sleeping = draft.kind == JourneyLogKind.SLEEP
        val weight = draft.kind == JourneyLogKind.WEIGHT
        val sleep = if (sleeping && (draft.sleepStart != null || draft.sleepEnd != null)) {
            requireNotNull(journeySleepRange(draft.date, requireNotNull(draft.sleepStart), requireNotNull(draft.sleepEnd), draft.zone))
        } else null
        val duration = if (activity || sleeping) {
            requireNotNull(sleep?.minutes ?: draft.durationMinutes).also { require(it in 1..1440) }
        } else null
        if (activity) {
            requireNotNull(draft.movement)
            require(draft.distanceMeters == null || draft.distanceMeters in 1..1_000_000)
            require(draft.steps == null || draft.steps in 1..1_000_000)
        }
        if (weight) {
            require(draft.weightGrams == null || draft.weightGrams in 1..1_000_000)
            require(draft.weightGrams != null || draft.note.isNotBlank())
        }
        val now = clock.millis()
        val measured = sleep?.end ?: draft.date.atTime(draft.time).atZone(draft.zone)
        val item = JourneyLogEntity(
            draft.id, draft.kind.name, draft.date.toString(), draft.zone.id, measured.toInstant().toEpochMilli(),
            previous?.source ?: JourneyLogSource.MANUAL.name, duration, sleep?.start?.toInstant()?.toEpochMilli(),
            sleep?.end?.toInstant()?.toEpochMilli(), draft.movement?.name?.takeIf { activity },
            draft.distanceMeters?.takeIf { activity }, draft.steps?.takeIf { activity }, draft.comfort?.name?.takeIf { activity },
            draft.weightGrams?.takeIf { weight }, draft.note.trim(), previous?.createdAt ?: now, now,
        )
        if (previous == null) dao.insert(item) else dao.edit(item)
        item
    }

    suspend fun delete(id: String) = dao.remove(id, clock.millis())

    suspend fun photos(): List<JourneyPhotoEntity> {
        cleanPhotoFiles()
        return dao.photos()
    }

    fun photoFile(photo: JourneyPhotoEntity): File {
        require(photo.fileName.endsWith(".jpg"))
        return fileFor(photo.fileName.removeSuffix(".jpg"))
    }

    suspend fun savePhoto(
        id: String,
        date: LocalDate,
        category: JourneyPhotoCategory,
        note: String,
        source: Uri?,
    ): JourneyPhotoEntity = withContext(Dispatchers.IO) {
        require(note.length <= 500)
        val file = fileFor(id)
        if (source == null) return@withContext db.withTransaction {
            val photo = requireNotNull(dao.photo(id)).also { require(it.removedAt == null) }
            photo.copy(localDate = date.toString(), category = category.name, note = note.trim(), changedAt = clock.millis())
                .also { dao.edit(it) }
        }

        require(source.scheme == "content")
        check(photoDirectory.isDirectory || photoDirectory.mkdirs())
        val input = File.createTempFile("source-", ".tmp", app.cacheDir)
        val output = File.createTempFile("private-", ".tmp", app.cacheDir)
        try {
            copySource(source, input)
            encodePhoto(input, output)
            db.withTransaction {
                val current = dao.photo(id)
                require(current == null || current.removedAt == null)
                if (current != null) return@withTransaction current
                check(!file.exists() && output.renameTo(file))
                val now = clock.millis()
                JourneyPhotoEntity(id, date.toString(), category.name, note.trim(), file.name, now, now)
                    .also { dao.insert(it) }
            }
        } catch (e: Exception) {
            // Keep a successful commit if coroutine cancellation arrives as the transaction returns.
            withContext(kotlinx.coroutines.NonCancellable) {
                db.withTransaction {
                    if (dao.photo(id) == null) file.delete()
                }
            }
            throw e
        } finally {
            input.delete()
            output.delete()
        }
    }

    suspend fun deletePhoto(id: String) {
        dao.removePhoto(id, clock.millis())
        cleanPhotoFiles()
    }

    private suspend fun cleanPhotoFiles() = withContext(Dispatchers.IO) {
        db.withTransaction {
            for (photo in dao.deletedPhotos()) {
                val file = photoFile(photo)
                if (!file.exists() || file.delete()) dao.clearDeletedPhoto(photo.id)
            }
            val active = dao.photos().mapTo(mutableSetOf()) { it.fileName }
            val retained = dao.deletedPhotos().mapTo(active) { it.fileName }
            photoDirectory.listFiles()?.forEach { file ->
                if (file.isFile && file.name !in retained && file.extension == "jpg") file.delete()
            }
        }
    }

    private fun fileFor(id: String): File {
        require(UUID.fromString(id).toString() == id)
        return File(photoDirectory, "$id.jpg")
    }

    private fun copySource(source: Uri, file: File) {
        requireNotNull(app.contentResolver.openInputStream(source)).use { from ->
            file.outputStream().buffered().use { to ->
                val buffer = ByteArray(32 * 1024)
                var bytes = 0
                while (true) {
                    val length = from.read(buffer)
                    if (length == -1) break
                    bytes += length
                    require(bytes <= 30 * 1024 * 1024)
                    to.write(buffer, 0, length)
                }
            }
        }
    }

    private fun encodePhoto(input: File, output: File) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(input.path, bounds)
        require(bounds.outWidth in 1..30_000 && bounds.outHeight in 1..30_000)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1600) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val image = requireNotNull(BitmapFactory.decodeFile(input.path, options))
        val orientation = runCatching {
            ExifInterface(input.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val transform = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> transform.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> transform.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> transform.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                transform.setRotate(90f)
                transform.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> transform.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                transform.setRotate(-90f)
                transform.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> transform.setRotate(-90f)
        }
        val oriented = if (transform.isIdentity) image else {
            Bitmap.createBitmap(image, 0, 0, image.width, image.height, transform, true).also { image.recycle() }
        }
        try {
            FileOutputStream(output).use {
                check(oriented.compress(Bitmap.CompressFormat.JPEG, 88, it))
                it.fd.sync()
            }
        } finally {
            oriented.recycle()
        }
    }
}
