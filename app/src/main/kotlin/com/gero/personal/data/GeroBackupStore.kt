package com.gero.personal.data

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.system.Os
import android.system.OsConstants
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.gero.personal.domain.GERO_BACKUP_MAX_BYTES
import com.gero.personal.domain.GeroBackupArchive
import com.gero.personal.domain.copyGeroBounded
import com.gero.personal.domain.geroBackupPhotoName
import com.gero.personal.domain.readGeroArchive
import com.gero.personal.domain.writeGeroArchive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

internal data class GeroBackupPreview(
    val capturedAt: Instant,
    val recordCount: Int,
    val meals: Int,
    val habits: Int,
    val reminders: Int,
    val photoCount: Int,
    val earliest: LocalDate?,
    val latest: LocalDate?,
    internal val staging: File,
    internal val schemaVersion: Int,
    internal val archive: GeroBackupArchive,
)

internal class GeroBackupStore(private val database: GeroDatabase, context: Context) {
    private val app = context.applicationContext
    private val stagingRoot = File(app.cacheDir, "gero-backup")
    private val photos = File(app.filesDir, "journey-photos")
    private val lock = Mutex()

    suspend fun recover() = withContext(Dispatchers.IO) {
        lock.withLock {
            stagingRoot.deleteRecursively()
            cleanOrphanPhotos()
        }
    }

    suspend fun exportTo(uri: Uri, includePhotos: Boolean) = withContext(Dispatchers.IO) {
        lock.withLock {
            require(uri.scheme == "content")
            val staging = newStaging()
            try {
                val file = File(staging, "backup.zip")
                val schemaVersion = database.withTransaction {
                    val connection = database.openHelper.writableDatabase
                    val schema = connection.backupSchema()
                    val records = connection.snapshotTables(schema, includePhotos)
                    validateBackupRecords(schema, records)
                    val assets = activePhotoNames(records).associate { name ->
                        "photos/$name" to File(photos, name)
                    }
                    writeGeroArchive(file, connection.version, appVersion(), Instant.now(), records, assets)
                    connection.version
                }
                val verification = File(staging, "verified").also { check(it.mkdir()) }
                readGeroArchive(file, verification, schemaVersion)
                requireNotNull(app.contentResolver.openOutputStream(uri, "wt")).use { output ->
                    file.inputStream().use { input -> copyGeroBounded(input, output, GERO_BACKUP_MAX_BYTES) }
                }
            } finally {
                staging.deleteRecursively()
            }
        }
    }

    suspend fun preview(uri: Uri): GeroBackupPreview = withContext(Dispatchers.IO) {
        lock.withLock {
            require(uri.scheme == "content")
            val staging = newStaging()
            try {
                val file = File(staging, "backup.zip")
                requireNotNull(app.contentResolver.openInputStream(uri)).use { input ->
                    file.outputStream().buffered().use { copyGeroBounded(input, it, GERO_BACKUP_MAX_BYTES) }
                }
                val (version, schema) = database.withTransaction {
                    val connection = database.openHelper.writableDatabase
                    connection.version to connection.backupSchema()
                }
                val archive = readGeroArchive(file, staging, version)
                file.delete()
                validateBackupRecords(schema, archive.records)
                require(activePhotoNames(archive.records).map { "photos/$it" }.toSet() == archive.photos.keys)
                archive.photos.values.forEach(::checkPhotoMetadata)
                summarize(archive, staging, version)
            } catch (error: Exception) {
                staging.deleteRecursively()
                throw error
            }
        }
    }

    suspend fun discard(preview: GeroBackupPreview) = withContext(Dispatchers.IO) {
        lock.withLock { preview.staging.deleteRecursively() }
    }

    suspend fun restore(preview: GeroBackupPreview) = withContext(Dispatchers.IO) {
        lock.withLock {
            withContext(NonCancellable) {
                try {
                    database.withTransaction {
                        val connection = database.openHelper.writableDatabase
                        require(connection.version == preview.schemaVersion)
                        val schema = connection.backupSchema()
                        val restored = stagePhotos(preview.archive)
                        connection.clearBackupTables(schema)
                        connection.insertBackupRecords(schema, restored)
                    }
                } finally {
                    // The DB still identifies the live files even if the app stopped before cleanup.
                    runCatching { cleanOrphanPhotos() }
                }
                preview.staging.deleteRecursively()
            }
        }
    }

    suspend fun reset() = withContext(Dispatchers.IO) {
        lock.withLock {
            withContext(NonCancellable) {
                database.withTransaction {
                    val connection = database.openHelper.writableDatabase
                    connection.clearBackupTables(connection.backupSchema())
                }
                runCatching { cleanOrphanPhotos() }
                stagingRoot.deleteRecursively()
            }
        }
    }

    private fun newStaging(): File {
        check(stagingRoot.isDirectory || stagingRoot.mkdirs())
        return Files.createTempDirectory(stagingRoot.toPath(), "archive-").toFile()
    }

    private fun stagePhotos(archive: GeroBackupArchive): JsonObject {
        val rows = archive.records["journey_photo"] as? JsonArray ?: return archive.records
        if (archive.photos.isNotEmpty()) check(photos.isDirectory || photos.mkdirs())
        val restored = rows.map { raw ->
            val row = raw as JsonObject
            if (row["removedAt"] != JsonNull) return@map row
            val source = archive.photos.getValue("photos/${photoName(row)}")
            val name = "${UUID.randomUUID()}.jpg"
            val destination = File(photos, name)
            check(destination.createNewFile())
            source.inputStream().use { input ->
                FileOutputStream(destination).use { output ->
                    val count = copyGeroBounded(input, output, source.length())
                    require(count == source.length())
                    output.fd.sync()
                }
            }
            JsonObject(row + ("fileName" to JsonPrimitive(name)))
        }
        if (archive.photos.isNotEmpty()) {
            val directory = Os.open(photos.absolutePath, OsConstants.O_RDONLY or OsConstants.O_DIRECTORY, 0)
            try {
                Os.fsync(directory)
            } finally {
                Os.close(directory)
            }
        }
        return JsonObject(archive.records + ("journey_photo" to JsonArray(restored)))
    }

    private suspend fun cleanOrphanPhotos() = database.withTransaction {
        val connection = database.openHelper.writableDatabase
        if (!photos.isDirectory || !connection.hasPhotos()) return@withTransaction
        val live = connection.query("SELECT fileName FROM journey_photo WHERE removedAt IS NULL").use { rows ->
            buildSet { while (rows.moveToNext()) add(rows.getString(0)) }
        }
        photos.listFiles().orEmpty().forEach { file ->
            if (geroBackupPhotoName.matches(file.name) && file.name !in live) file.delete()
        }
    }

    @Suppress("DEPRECATION")
    private fun appVersion(): String = app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "1.0"
}

private fun SupportSQLiteDatabase.hasPhotos(): Boolean =
    query("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'journey_photo'").use { it.moveToFirst() }

private fun checkPhotoMetadata(photo: File) {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(photo.absolutePath, options)
    require(options.outMimeType == "image/jpeg" && options.outWidth in 1..4096 && options.outHeight in 1..4096)
    val bitmap = BitmapFactory.decodeFile(photo.absolutePath, BitmapFactory.Options().apply { inSampleSize = 8 })
    requireNotNull(bitmap).recycle()
}

private fun photoName(row: JsonObject): String {
    val name = row.getValue("fileName") as JsonPrimitive
    require(name.isString && geroBackupPhotoName.matches(name.content))
    return name.content
}

private fun activePhotoNames(records: JsonObject): List<String> {
    val rows = records["journey_photo"] as? JsonArray ?: return emptyList()
    val photos = rows.map { it as JsonObject }
    val names = photos.map(::photoName)
    require(names.distinct().size == names.size)
    return photos.filter { it["removedAt"] == JsonNull }.map(::photoName)
}

private fun summarize(archive: GeroBackupArchive, staging: File, version: Int): GeroBackupPreview {
    val rows = archive.records.values.map { it as JsonArray }
    val dates = rows.asSequence().flatMap { it.asSequence() }.map { it as JsonObject }.flatMap { row ->
        sequenceOf(row["date"], row["localDate"], row["startDate"]).mapNotNull {
            (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content?.let(LocalDate::parse)
        }
    }.toList()
    fun count(table: String): Int = (archive.records[table] as? JsonArray)?.size ?: 0

    return GeroBackupPreview(
        archive.createdAt, rows.sumOf(JsonArray::size), count("meal_entry"), count("habit_template"), count("one_time_reminder"),
        archive.photos.size, dates.minOrNull(), dates.maxOrNull(), staging, version, archive,
    )
}
