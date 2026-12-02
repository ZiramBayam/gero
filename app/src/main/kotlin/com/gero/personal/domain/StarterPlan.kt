package com.gero.personal.domain

import kotlinx.serialization.json.Json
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
) {
    companion object {
        const val MAX_BUDGET = 1_000_000_000L
    }
}

private val clockPattern = Regex("[0-9]{2}:[0-9]{2}")

internal fun clockMinutes(input: String): Int? {
    val time = input.trim()
    if (!clockPattern.matches(time)) return null
    val hour = time.substring(0, 2).toInt()
    val minute = time.substring(3).toInt()
    return (hour * 60 + minute).takeIf { hour in 0..23 && minute in 0..59 }
}

internal fun readStarterPlan(json: String): StarterPlan {
    val root = Json.parseToJsonElement(json) as? JsonObject
        ?: throw IllegalArgumentException("Expected a starter plan object")
    require(root.keys.all { it in setOf("version", "wake", "bedtime", "dailyFoodBudget", "reminders") })
    require(root.value("version", isString = false)?.intOrNull == 1)

    val defaults = StarterPlan()
    return StarterPlan(
        wakeMinutes = root.value("wake", isString = true)
            ?.let { requireNotNull(clockMinutes(it.content)) } ?: defaults.wakeMinutes,
        bedtimeMinutes = root.value("bedtime", isString = true)
            ?.let { requireNotNull(clockMinutes(it.content)) } ?: defaults.bedtimeMinutes,
        dailyFoodBudget = root.value("dailyFoodBudget", isString = false)
            ?.let { requireNotNull(it.longOrNull?.takeIf { budget -> budget in 0..StarterPlan.MAX_BUDGET }) }
            ?: defaults.dailyFoodBudget,
        remindersEnabled = root.value("reminders", isString = false)
            ?.let { requireNotNull(it.booleanOrNull) } ?: defaults.remindersEnabled,
    )
}

private fun JsonObject.value(key: String, isString: Boolean): JsonPrimitive? {
    val value = this[key] ?: return null
    return requireNotNull((value as? JsonPrimitive)?.takeIf { it.isString == isString })
}
