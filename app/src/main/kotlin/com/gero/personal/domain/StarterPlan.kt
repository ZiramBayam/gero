package com.gero.personal.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

internal data class StarterPlan(
    val wakeMinutes: Int = 8 * 60,
    val bedtimeMinutes: Int = 23 * 60,
    val dailyFoodBudget: Long = 30_000,
    val remindersEnabled: Boolean = false,
    val products: List<StarterProduct> = emptyList(),
    val routines: List<StarterRoutine> = emptyList(),
) {
    companion object {
        const val MAX_BUDGET = 1_000_000_000L
    }
}

internal data class StarterProduct(val id: String, val name: String, val role: String, val notes: String?)

internal data class StarterRoutine(val id: String, val title: String, val guide: String, val required: Boolean)

private val clockPattern = Regex("[0-9]{2}:[0-9]{2}")
private val timeInputPattern = Regex("([0-9]{1,2})(?::([0-9]{2}))?")

internal fun clockMinutes(input: String): Int? {
    val match = timeInputPattern.matchEntire(input.trim()) ?: return null
    val hour = match.groupValues[1].toInt()
    val minute = match.groups[2]?.value?.toInt() ?: 0
    return (hour * 60 + minute).takeIf { hour in 0..23 && minute in 0..59 }
}

private fun presetClockMinutes(input: String): Int? =
    input.takeIf { clockPattern.matches(it.trim()) }?.let(::clockMinutes)

internal fun readStarterPlan(json: String): StarterPlan {
    val root = Json.parseToJsonElement(json) as? JsonObject
        ?: throw IllegalArgumentException("Expected a starter plan object")
    require(root.keys.all { it in setOf("version", "wake", "bedtime", "dailyFoodBudget", "reminders", "products", "routines") })
    require(root.value("version", isString = false)?.intOrNull == 1)

    val defaults = StarterPlan()
    return StarterPlan(
        wakeMinutes = root.value("wake", isString = true)
            ?.let { requireNotNull(presetClockMinutes(it.content)) } ?: defaults.wakeMinutes,
        bedtimeMinutes = root.value("bedtime", isString = true)
            ?.let { requireNotNull(presetClockMinutes(it.content)) } ?: defaults.bedtimeMinutes,
        dailyFoodBudget = root.value("dailyFoodBudget", isString = false)
            ?.let { requireNotNull(it.longOrNull?.takeIf { budget -> budget in 0..StarterPlan.MAX_BUDGET }) }
            ?: defaults.dailyFoodBudget,
        remindersEnabled = root.value("reminders", isString = false)
            ?.let { requireNotNull(it.booleanOrNull) } ?: defaults.remindersEnabled,
        products = root.entries("products", setOf("id", "name", "role", "notes")).map { product ->
            val role = product.text("role", 24)
            require(role in setOf("CLEANSER", "MOISTURIZER", "SUNSCREEN", "TOOTHPASTE", "OTHER"))
            StarterProduct(product.seedId(), product.text("name", 100), role,
                product.value("notes", isString = true)?.content?.also { require(it.length <= 1000) })
        }.also { entries -> require(entries.map { it.id }.distinct().size == entries.size) },
        routines = root.entries("routines", setOf("id", "title", "guide", "required")).map { routine ->
            StarterRoutine(
                routine.seedId(), routine.text("title", 100), routine.text("guide", 4000),
                routine.value("required", isString = false)?.let { requireNotNull(it.booleanOrNull) } ?: false,
            )
        }.also { entries -> require(entries.map { it.id }.distinct().size == entries.size) },
    )
}

private fun JsonObject.entries(key: String, allowed: Set<String>): List<JsonObject> {
    val raw = this[key] ?: return emptyList()
    require(raw is JsonArray && raw.size <= 50)
    return raw.map { value ->
        require(value is JsonObject && value.keys.all { it in allowed })
        value
    }
}

private fun JsonObject.text(key: String, limit: Int): String =
    requireNotNull(value(key, isString = true)).content.trim().also { require(it.isNotBlank() && it.length <= limit) }

private fun JsonObject.seedId(): String =
    text("id", 60).also { require(it.matches(Regex("[a-z0-9][a-z0-9_-]{0,59}"))) }

private fun JsonObject.value(key: String, isString: Boolean): JsonPrimitive? {
    val value = this[key] ?: return null
    return requireNotNull((value as? JsonPrimitive)?.takeIf { it.isString == isString })
}
