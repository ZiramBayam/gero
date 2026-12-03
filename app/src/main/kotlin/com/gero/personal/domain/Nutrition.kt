package com.gero.personal.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

internal data class MealTimestamp(val date: LocalDate, val millis: Long, val zone: ZoneId) {
    val time: LocalTime get() = Instant.ofEpochMilli(millis).atZone(zone).toLocalTime()

    companion object {
        fun at(date: LocalDate, time: LocalTime, zone: ZoneId): MealTimestamp {
            val local = date.atTime(time)
            val zoned = local.atZone(zone)
            require(zoned.toLocalDateTime() == local)
            return MealTimestamp(date, zoned.toInstant().toEpochMilli(), zone)
        }
    }
}

internal enum class MealUnit(val label: String) {
    PORTION("porsi"), PIECE("potong"), SCOOP("centong"), GLASS("gelas"), GRAM("g"),
}

internal data class EnergyRange(val low: Long, val high: Long) {
    init {
        require(low in 0L..high)
    }
}

internal data class MealComponent(
    val title: String,
    val preparation: String = "",
    val portion: BigDecimal = BigDecimal.ONE,
    val unit: MealUnit = MealUnit.PORTION,
    val energy: EnergyRange? = null,
    val source: String = "",
) {
    init {
        require(title.isNotBlank() && portion.signum() > 0)
    }
}

internal data class MealEnergy(val range: EnergyRange?, val partial: Boolean)

private fun Iterable<Pair<BigDecimal, EnergyRange>>.totalRange(): EnergyRange? {
    val rows = toList()
    if (rows.isEmpty()) return null

    fun total(value: (EnergyRange) -> Long): Long =
        rows.fold(BigDecimal.ZERO) { sum, (amount, energy) ->
            sum + amount * value(energy).toBigDecimal()
        }.setScale(0, RoundingMode.HALF_UP).longValueExact()

    return EnergyRange(total(EnergyRange::low), total(EnergyRange::high))
}

internal fun estimateMeal(components: List<MealComponent>, override: EnergyRange? = null): MealEnergy {
    if (override != null) return MealEnergy(override, partial = false)
    return MealEnergy(
        range = components.mapNotNull { component -> component.energy?.let { component.portion to it } }.totalRange(),
        partial = components.isEmpty() || components.any { it.energy == null },
    )
}

internal data class NutritionSummary(
    val knownEnergy: EnergyRange?,
    val incompleteEnergyMeals: Int,
    val missingPrices: Int,
)

internal fun summarizeNutrition(meals: List<MealEnergy>, prices: List<Long?>): NutritionSummary =
    NutritionSummary(
        knownEnergy = meals.mapNotNull { it.range?.let { range -> BigDecimal.ONE to range } }.totalRange(),
        incompleteEnergyMeals = meals.count { it.partial },
        missingPrices = prices.count { it == null },
    )

internal enum class ExpenseCategory { FOOD, PERSONAL_CARE }

internal enum class NutritionPeriod { DAY, WEEK, MONTH }

internal data class NutritionBalance(val spent: Long, val limit: Long?) {
    val remaining: Long? get() = limit?.minus(spent)
}

internal enum class MealAdvice { CHEAPER_IF_AVAILABLE, KEEP_PROTEIN, CHOOSE_VEGETABLES, CHOOSE_WATER, FOLLOW_HUNGER }

internal fun adviseMeal(
    price: Long?,
    remaining: Long?,
    protein: Boolean? = null,
    vegetables: Boolean? = null,
): List<MealAdvice> = buildList {
    if (remaining != null && (remaining < 0 || price != null && price > remaining)) {
        add(MealAdvice.CHEAPER_IF_AVAILABLE)
    }
    if (protein != true) add(MealAdvice.KEEP_PROTEIN)
    if (vegetables == true && size < 2) add(MealAdvice.CHOOSE_VEGETABLES)
    if (isEmpty()) add(MealAdvice.CHOOSE_WATER)
    add(MealAdvice.FOLLOW_HUNGER)
}
