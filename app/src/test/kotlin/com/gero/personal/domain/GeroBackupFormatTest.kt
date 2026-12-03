package com.gero.personal.domain

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class GeroBackupFormatTest {
    @get:Rule val temporary = TemporaryFolder()
    private val created = Instant.parse("2026-07-01T00:00:00Z")
    private val records = buildJsonObject { put("sample", kotlinx.serialization.json.JsonArray(emptyList())) }

    @Test fun archiveRoundTripsStructuredRecordsAndBytes() {
        val source = temporary.newFile("photo.jpg")
        source.writeBytes(byteArrayOf(-1, -40, -1, -39))
        val name = "photos/01234567-89ab-4def-8123-0123456789ab.jpg"
        val archive = temporary.newFile("backup.zip")
        writeGeroArchive(archive, 7, "1.0", created, records, mapOf(name to source))

        val restored = readGeroArchive(archive, temporary.newFolder(), 7)
        assertEquals(created, restored.createdAt)
        assertEquals(records, restored.records)
        assertEquals(source.readBytes().toList(), restored.photos.getValue(name).readBytes().toList())
    }

    @Test fun rejectsNewerDatabaseVersion() {
        val archive = temporary.newFile("newer.zip")
        writeGeroArchive(archive, 8, "1.0", created, records, emptyMap())
        assertThrows(GeroBackupVersionException::class.java) {
            readGeroArchive(archive, temporary.newFolder(), 7)
        }
    }

    @Test fun rejectsTraversalBeforeWritingAnyEntryOutsideStaging() {
        val archive = temporary.newFile("traversal.zip")
        ZipOutputStream(archive.outputStream()).use { output ->
            output.putNextEntry(ZipEntry("../records.json"))
            output.write("{}".toByteArray())
            output.closeEntry()
        }
        assertThrows(IllegalArgumentException::class.java) {
            readGeroArchive(archive, temporary.newFolder(), 7)
        }
    }

    @Test fun rejectsMismatchBetweenRecordChecksumAndContents() {
        val original = temporary.newFile("backup.zip")
        writeGeroArchive(original, 7, "1.0", created, records, emptyMap())
        val modified = temporary.newFile("modified.zip")
        java.util.zip.ZipFile(original).use { source ->
            ZipOutputStream(modified.outputStream()).use { output ->
                source.entries().toList().forEach { item ->
                    output.putNextEntry(ZipEntry(item.name))
                    val bytes = if (item.name == "records.json") "{}".toByteArray()
                    else source.getInputStream(item).use { it.readBytes() }
                    output.write(bytes)
                    output.closeEntry()
                }
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            readGeroArchive(modified, temporary.newFolder(), 7)
        }
    }
}
