package com.gero.personal.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.time.Instant
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

internal const val GERO_BACKUP_MAX_BYTES = 120L * 1024 * 1024
private const val FORMAT_VERSION = 1
private const val MAX_RECORD_BYTES = 12L * 1024 * 1024
private const val MAX_PHOTO_BYTES = 12L * 1024 * 1024
private const val MAX_MANIFEST_BYTES = 512L * 1024
private const val MAX_ENTRIES = 2_000
private const val MANIFEST = "manifest.json"
private const val RECORDS = "records.json"
internal val geroBackupPhotoName = Regex("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}\\.jpg")

internal class GeroBackupVersionException : IllegalArgumentException("Unsupported backup version")

internal data class GeroBackupArchive(
    val records: JsonObject,
    val photos: Map<String, File>,
    val createdAt: Instant,
)

internal fun writeGeroArchive(
    output: File,
    schemaVersion: Int,
    appVersion: String,
    createdAt: Instant,
    records: JsonObject,
    photos: Map<String, File>,
) {
    val recordBytes = records.toString().encodeToByteArray()
    require(recordBytes.size <= MAX_RECORD_BYTES && photos.size + 2 <= MAX_ENTRIES)
    require(photos.keys.all(::validPhotoPath))
    require(photos.values.all { it.length() in 4..MAX_PHOTO_BYTES })
    require(photos.values.sumOf(File::length) + recordBytes.size <= GERO_BACKUP_MAX_BYTES)
    ZipOutputStream(output.outputStream().buffered()).use { zip ->
        val checksums = mutableMapOf<String, JsonPrimitive>()
        zip.putNextEntry(ZipEntry(RECORDS))
        zip.write(recordBytes)
        zip.closeEntry()
        checksums[RECORDS] = JsonPrimitive(sha256().hash(recordBytes))
        photos.forEach { (name, photo) ->
            requireJpeg(photo)
            zip.putNextEntry(ZipEntry(name))
            val hash = sha256()
            photo.inputStream().use { copyGeroBounded(it, zip, MAX_PHOTO_BYTES, hash = hash) }
            zip.closeEntry()
            checksums[name] = JsonPrimitive(hash.finish())
        }
        val manifest = JsonObject(
            mapOf(
                "formatVersion" to JsonPrimitive(FORMAT_VERSION),
                "schemaVersion" to JsonPrimitive(schemaVersion),
                "appVersion" to JsonPrimitive(appVersion),
                "createdAt" to JsonPrimitive(createdAt.toString()),
                "counts" to JsonObject(records.mapValues { JsonPrimitive((it.value as JsonArray).size) }),
                "checksums" to JsonObject(checksums),
            ),
        ).toString().encodeToByteArray()
        require(manifest.size <= MAX_MANIFEST_BYTES)
        zip.putNextEntry(ZipEntry(MANIFEST))
        zip.write(manifest)
        zip.closeEntry()
    }
    require(output.length() <= GERO_BACKUP_MAX_BYTES)
}

internal fun readGeroArchive(file: File, destination: File, schemaVersion: Int): GeroBackupArchive {
    require(file.length() in 1..GERO_BACKUP_MAX_BYTES)
    return ZipFile(file).use { zip ->
        require(zip.size() in 2..MAX_ENTRIES)
        val entries = zip.entries().toList()
        val byPath = entries.associateBy(ZipEntry::getName)
        require(byPath.size == entries.size)
        require(entries.all { !it.isDirectory && it.size in 1..entryLimit(it.name) })
        require(entries.sumOf(ZipEntry::getSize) <= GERO_BACKUP_MAX_BYTES)
        val manifest = parseBackupObject(readVerified(zip, requireNotNull(byPath[MANIFEST])))
        val format = manifest.requiredInteger("formatVersion")
        val schema = manifest.requiredInteger("schemaVersion")
        if (format != FORMAT_VERSION || schema != schemaVersion) throw GeroBackupVersionException()
        require(manifest.keys == setOf("formatVersion", "schemaVersion", "appVersion", "createdAt", "counts", "checksums"))
        require(manifest.requiredString("appVersion").length in 1..100)
        val createdAt = Instant.parse(manifest.requiredString("createdAt"))
        val checksums = manifest["checksums"] as? JsonObject ?: error("Missing checksums")
        require(checksums.keys == byPath.keys - MANIFEST)
        val recordBytes = readVerified(zip, requireNotNull(byPath[RECORDS]))
        require(sha256().hash(recordBytes) == checksums.requiredString(RECORDS))
        val records = parseBackupObject(recordBytes)
        val counts = manifest["counts"] as? JsonObject ?: error("Missing counts")
        require(counts.keys == records.keys)
        records.forEach { (table, rows) ->
            require(rows is JsonArray && rows.size == counts.requiredInteger(table))
        }
        val photos = mutableMapOf<String, File>()
        entries.filter { validPhotoPath(it.name) }.forEach { item ->
            val target = File(destination, item.name.substringAfter("photos/"))
            val hash = sha256()
            val crc = CRC32()
            val count = zip.getInputStream(item).use { input ->
                target.outputStream().buffered().use { output ->
                    copyGeroBounded(input, output, item.size, hash, crc)
                }
            }
            require(count == item.size && item.crc == crc.value)
            require(hash.finish() == checksums.requiredString(item.name))
            requireJpeg(target)
            photos[item.name] = target
        }
        GeroBackupArchive(records, photos, createdAt)
    }
}

private fun readVerified(zip: ZipFile, item: ZipEntry): ByteArray {
    val bytes = zip.getInputStream(item).use { input ->
        val output = java.io.ByteArrayOutputStream()
        val crc = CRC32()
        val count = copyGeroBounded(input, output, item.size, crc = crc)
        require(count == item.size && item.crc == crc.value)
        output.toByteArray()
    }
    return bytes
}

private fun entryLimit(path: String): Long = when {
    path == MANIFEST -> MAX_MANIFEST_BYTES
    path == RECORDS -> MAX_RECORD_BYTES
    validPhotoPath(path) -> MAX_PHOTO_BYTES
    else -> 0
}

private fun validPhotoPath(path: String): Boolean =
    path.startsWith("photos/") && geroBackupPhotoName.matches(path.removePrefix("photos/"))

private fun requireJpeg(file: File) {
    java.io.RandomAccessFile(file, "r").use { stream ->
        require(stream.length() >= 4 && stream.readUnsignedShort() == 0xFFD8)
        stream.seek(stream.length() - 2)
        require(stream.readUnsignedShort() == 0xFFD9)
    }
}

internal fun copyGeroBounded(
    input: InputStream,
    output: OutputStream,
    limit: Long,
    hash: MessageDigest? = null,
    crc: CRC32? = null,
): Long {
    var size = 0L
    val bytes = ByteArray(32 * 1024)
    while (true) {
        val count = input.read(bytes)
        if (count < 0) break
        size += count
        require(size <= limit)
        hash?.update(bytes, 0, count)
        crc?.update(bytes, 0, count)
        output.write(bytes, 0, count)
    }
    return size
}

private fun parseBackupObject(bytes: ByteArray): JsonObject {
    val json = bytes.decodeToString(throwOnInvalidSequence = true)
    var depth = 0
    var quoted = false
    var escaped = false
    json.forEach { char ->
        if (quoted) {
            if (escaped) escaped = false
            else if (char == '\\') escaped = true
            else if (char == '"') quoted = false
        } else {
            if (char == '"') quoted = true
            if (char == '[' || char == '{') depth++
            if (char == ']' || char == '}') depth--
            require(depth in 0..8)
        }
    }
    require(!quoted && depth == 0)
    return Json.parseToJsonElement(json) as? JsonObject ?: error("Expected backup JSON object")
}

private fun JsonObject.requiredString(key: String): String {
    val value = this[key] as? JsonPrimitive
    require(value != null && value.isString)
    return value.content
}

private fun JsonObject.requiredInteger(key: String): Int {
    val value = this[key] as? JsonPrimitive
    require(value != null && !value.isString)
    return requireNotNull(value.intOrNull)
}

private fun sha256() = MessageDigest.getInstance("SHA-256")

private fun MessageDigest.hash(bytes: ByteArray): String {
    update(bytes)
    return finish()
}

private fun MessageDigest.finish(): String = digest().joinToString("") { "%02x".format(it) }
