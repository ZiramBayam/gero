package com.gero.personal.data

import android.database.Cursor
import com.gero.personal.domain.DayMode
import com.gero.personal.domain.Comfort
import com.gero.personal.domain.JourneyLogKind
import com.gero.personal.domain.JourneyMovement
import com.gero.personal.domain.JourneyLogSource
import com.gero.personal.domain.JourneyPhotoCategory
import com.gero.personal.domain.HabitCadence
import com.gero.personal.domain.HabitMeasure
import com.gero.personal.domain.CareProductStatus
import com.gero.personal.domain.CareProductRole
import com.gero.personal.domain.MaintenanceRepeat
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.time.LocalDate
import java.time.ZoneId

private val backupTables = setOf(
    "plan_settings", "daily_plan", "daily_check_in", "routine_instance", "routine_change",
    "routine_template", "day_override", "habit_template", "habit_session", "habit_skip",
    "one_time_reminder", "reminder_preferences", "meal_entry", "meal_component", "nutrition_expense",
    "nutrition_budget", "care_maintenance", "care_maintenance_event", "care_product", "care_shopping",
    "care_health_todo", "care_purchase", "coaching_settings", "coaching_review", "coaching_suggestion",
    "coaching_goal_revision", "journey_log", "journey_photo", "health_steps",
)
private val derivedTables = setOf("scheduled_alert", "outdoor_session")
private val ignoredTables = setOf("android_metadata", "room_master_table", "room_table_modification_log")
private val identifier = Regex("[A-Za-z_][A-Za-z0-9_]*")
private const val MAX_ROWS = 100_000
private const val MAX_TEXT = 64 * 1024

internal data class GeroBackupColumn(val name: String, val type: String, val required: Boolean, val keyPosition: Int)
internal data class GeroBackupForeignKey(val parent: String, val pairs: List<Pair<String, String>>)
internal data class GeroBackupTable(
    val name: String,
    val columns: List<GeroBackupColumn>,
    val parents: List<GeroBackupForeignKey>,
)

internal data class GeroBackupSchema(val tables: List<GeroBackupTable>) {
    val portable = tables.filterNot { it.name in derivedTables }
}

internal fun SupportSQLiteDatabase.backupSchema(): GeroBackupSchema {
    val names = query("SELECT name FROM sqlite_master WHERE type = 'table' ORDER BY name").use { rows ->
        buildList { while (rows.moveToNext()) add(rows.getString(0)) }
    }.filterNot { it.startsWith("sqlite_") || it in ignoredTables }
    require(names.all { it in backupTables || it in derivedTables })

    val tables = names.map { name ->
        val table = quoteBackupId(name)
        val columns = query("PRAGMA table_info($table)").use { rows ->
            buildList {
                while (rows.moveToNext()) add(
                    GeroBackupColumn(
                        name = rows.getString(rows.getColumnIndexOrThrow("name")).also(::quoteBackupId),
                        type = rows.getString(rows.getColumnIndexOrThrow("type")).uppercase(),
                        required = rows.getInt(rows.getColumnIndexOrThrow("notnull")) != 0,
                        keyPosition = rows.getInt(rows.getColumnIndexOrThrow("pk")),
                    ),
                )
            }
        }
        val keys = query("PRAGMA foreign_key_list($table)").use { rows ->
            buildList {
                while (rows.moveToNext()) add(
                    Triple(rows.getInt(0), rows.getString(2), rows.getString(3) to rows.getString(4)),
                )
            }
        }.groupBy { it.first }.values.map { parts ->
            GeroBackupForeignKey(parts.first().second, parts.map { it.third })
        }
        require(columns.isNotEmpty() && columns.any { it.keyPosition > 0 })
        require(columns.all { it.type in setOf("TEXT", "INTEGER", "REAL") })
        require(keys.all { it.parent in names })
        GeroBackupTable(name, columns, keys)
    }

    val ordered = mutableListOf<GeroBackupTable>()
    val pending = tables.toMutableList()
    val available = mutableSetOf<String>()
    while (pending.isNotEmpty()) {
        val ready = pending.filter { table -> table.parents.all { it.parent in available } }
        require(ready.isNotEmpty())
        ordered += ready
        pending.removeAll(ready)
        available += ready.map(GeroBackupTable::name)
    }
    return GeroBackupSchema(ordered)
}

internal fun SupportSQLiteDatabase.snapshotTables(schema: GeroBackupSchema, includePhotos: Boolean): JsonObject {
    var total = 0
    return JsonObject(schema.portable.associate { table ->
        val data = if (table.name == "journey_photo" && !includePhotos) emptyList() else {
            query("SELECT * FROM ${quoteBackupId(table.name)}").use { rows ->
                buildList {
                    val fields = table.columns.associateWith { rows.getColumnIndexOrThrow(it.name) }
                    while (rows.moveToNext()) {
                        require(++total <= MAX_ROWS)
                        add(JsonObject(fields.entries.associate { (column, index) -> column.name to if (table.name == "one_time_reminder" && column.name == "scheduledForMillis") JsonNull else rows.backupValue(index) }))
                    }
                }
            }
        }
        table.name to JsonArray(data)
    })
}

internal fun validateBackupRecords(schema: GeroBackupSchema, records: JsonObject) {
    require(records.keys == schema.portable.map(GeroBackupTable::name).toSet())
    var total = 0
    schema.portable.forEach { table ->
        val rows = records.getValue(table.name) as JsonArray
        val names = table.columns.map(GeroBackupColumn::name).toSet()
        val key = table.columns.filter { it.keyPosition > 0 }.sortedBy { it.keyPosition }.map(GeroBackupColumn::name)
        val ids = HashSet<List<JsonElement>>()
        rows.forEach { raw ->
            val row = raw as? JsonObject ?: error("Invalid backup row")
            require(++total <= MAX_ROWS && row.keys == names)
            table.columns.forEach { column -> bindBackupValue(table.name, column, row.getValue(column.name)) }
            require(ids.add(key.map(row::getValue)))
        }
        table.parents.forEach { reference ->
            val parentRows = records.getValue(reference.parent) as JsonArray
            val parentKeys = parentRows.mapTo(HashSet()) { raw ->
                val parent = raw as JsonObject
                reference.pairs.map { (_, to) -> parent.getValue(to) }
            }
            rows.forEach { raw ->
                val row = raw as JsonObject
                val externalKey = reference.pairs.map { (from, _) -> row.getValue(from) }
                require(externalKey.any { it == JsonNull } || externalKey in parentKeys)
            }
        }
    }
}

internal fun SupportSQLiteDatabase.clearBackupTables(schema: GeroBackupSchema) {
    schema.tables.asReversed().forEach { execSQL("DELETE FROM ${quoteBackupId(it.name)}") }
}

internal fun SupportSQLiteDatabase.insertBackupRecords(schema: GeroBackupSchema, records: JsonObject) {
    schema.portable.forEach { table ->
        val columns = table.columns.joinToString { quoteBackupId(it.name) }
        val bindings = table.columns.joinToString { "?" }
        val sql = "INSERT INTO ${quoteBackupId(table.name)} ($columns) VALUES ($bindings)"
        compileStatement(sql).use { statement ->
            (records.getValue(table.name) as JsonArray).forEach { raw ->
                val row = raw as JsonObject
                table.columns.forEachIndexed { index, column ->
                    val position = index + 1
                    when (val value = bindBackupValue(table.name, column, row.getValue(column.name))) {
                        null -> statement.bindNull(position)
                        is String -> statement.bindString(position, value)
                        is Long -> statement.bindLong(position, value)
                        is Double -> statement.bindDouble(position, value)
                        else -> error("Invalid SQLite value")
                    }
                }
                statement.executeInsert()
            }
        }
    }
    query("PRAGMA foreign_key_check").use { require(!it.moveToFirst()) }
}

private fun Cursor.backupValue(index: Int): JsonElement = when (getType(index)) {
    Cursor.FIELD_TYPE_NULL -> JsonNull
    Cursor.FIELD_TYPE_INTEGER -> JsonPrimitive(getLong(index))
    Cursor.FIELD_TYPE_FLOAT -> JsonPrimitive(getDouble(index).also { require(it.isFinite()) })
    Cursor.FIELD_TYPE_STRING -> JsonPrimitive(getString(index).also { require(it.length <= MAX_TEXT) })
    else -> error("Unsupported SQLite type")
}

internal fun quoteBackupId(value: String): String {
    require(identifier.matches(value))
    return "\"$value\""
}

private fun bindBackupValue(table: String, column: GeroBackupColumn, value: JsonElement): Any? {
    if (value == JsonNull) {
        require(!column.required && column.keyPosition == 0)
        return null
    }
    val literal = value as? JsonPrimitive ?: error("Invalid SQLite value")
    val name = column.name
    return when (column.type) {
        "TEXT" -> literal.content.also { text ->
            require(literal.isString && text.length <= MAX_TEXT)
            if (name.endsWith("Date") || name in dateFields) LocalDate.parse(text)
            if (name == "zoneId") ZoneId.of(text)
            if (column.keyPosition > 0) require(text.isNotBlank())
            enumFields["$table.$name"]?.let { require(text in it) }
        }
        "INTEGER" -> requireNotNull(literal.longOrNull).also { number ->
            require(!literal.isString)
            if (name in booleanFields) require(number in 0..1)
            if (column.keyPosition > 0) require(number >= 0 && (number != 0L || name == "position"))
            if (name in minuteFields || (table == "daily_check_in" && name in sleepClockFields)) require(number in 0..1439)
            if (name in moneyFields || (name == "amount" && table == "nutrition_expense")) require(number in 0..1_000_000_000L)
        }
        "REAL" -> requireNotNull(literal.doubleOrNull).also { require(!literal.isString && it.isFinite()) }
        else -> error("Unexpected SQLite column type")
    }
}

private val dateFields = setOf("date", "effective", "start", "calibrationLast", "targetEffective", "nextDue", "lastCompleted", "due", "opened", "expiry")
private val minuteFields = setOf("wakeMinutes", "bedtimeMinutes", "windowStart", "windowEnd", "reminderMinutes", "minuteOfDay", "minute", "quietStart", "quietEnd")
private val sleepClockFields = setOf("sleepStart", "sleepEnd")
private val booleanFields = setOf(
    "remindersEnabled", "checkedIn", "discomfort", "required", "trackStreak", "showOnBusy", "showOnRecovery", "archived",
    "removed", "saved", "adjustment", "purchased", "calibration", "calibrationSkipped", "guarded", "insufficient",
    "allowQuietHours", "enabled", "quietEnabled", "notify", "preciseOptIn", "showPreview",
)
private val moneyFields = setOf("cost", "price", "limitIdr", "dailyFoodBudget")
private val enumFields = mapOf(
    "daily_plan.mode" to DayMode.entries.map { it.name }.toSet(),
    "daily_check_in.availability" to DayMode.entries.map { it.name }.toSet(),
    "daily_check_in.comfort" to Comfort.entries.map { it.name }.toSet(),
    "habit_template.measure" to HabitMeasure.entries.map { it.name }.toSet(),
    "habit_template.cadence" to HabitCadence.entries.map { it.name }.toSet(),
    "journey_log.kind" to JourneyLogKind.entries.map { it.name }.toSet(),
    "journey_log.movement" to JourneyMovement.entries.map { it.name }.toSet(),
    "journey_log.source" to JourneyLogSource.entries.map { it.name }.toSet(),
    "journey_log.comfort" to Comfort.entries.map { it.name }.toSet(),
    "journey_photo.category" to JourneyPhotoCategory.entries.map { it.name }.toSet(),
    "care_product.role" to CareProductRole.entries.map { it.name }.toSet(),
    "care_product.status" to CareProductStatus.entries.map { it.name }.toSet(),
    "care_product.previousStatus" to CareProductStatus.entries.map { it.name }.toSet(),
    "care_maintenance.repeat" to MaintenanceRepeat.entries.map { it.name }.toSet(),
    "care_health_todo.status" to CareHealthStatus.entries.map { it.name }.toSet(),
    "routine_instance.status" to setOf("PENDING", "DONE", "SKIPPED"),
    "nutrition_expense.category" to setOf("FOOD", "PERSONAL_CARE"),
    "nutrition_budget.category" to setOf("FOOD", "PERSONAL_CARE"),
    "nutrition_budget.period" to setOf("DAY", "WEEK", "MONTH"),
    "meal_component.unit" to setOf("PORTION", "PIECE", "SCOOP", "GLASS", "GRAM"),
)
