package com.gero.personal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gero.personal.data.MealRecord
import com.gero.personal.domain.EnergyRange
import com.gero.personal.domain.MealComponent
import com.gero.personal.domain.MealTimestamp
import com.gero.personal.domain.MealUnit
import com.gero.personal.domain.StarterPlan
import com.gero.personal.domain.clockMinutes
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

private data class MealComponentFields(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val preparation: String = "",
    val amount: String = "1",
    val unit: MealUnit = MealUnit.PORTION,
    val low: String = "",
    val high: String = "",
    val source: String = "",
) {
    constructor(value: MealComponent) : this(
        title = value.title,
        preparation = value.preparation,
        amount = value.portion.stripTrailingZeros().toPlainString(),
        unit = value.unit,
        low = value.energy?.low?.toString().orEmpty(),
        high = value.energy?.takeIf { it.low != it.high }?.high?.toString().orEmpty(),
        source = value.source,
    )

    fun component() = MealComponent(
        title = title.trim(),
        preparation = preparation.trim(),
        portion = requireNotNull(amount.trim().replace(',', '.').toBigDecimalOrNull()).also {
            require(it.scale() in 0..6 && it.precision() <= 10)
        },
        unit = unit,
        energy = readEnergy(low, high),
        source = source.trim(),
    )
}

@Composable
internal fun MealEditor(
    original: MealRecord,
    referencePrice: Long?,
    today: LocalDate,
    busy: Boolean,
    back: () -> Unit,
    save: (MealRecord) -> Unit,
) {
    var title by remember(original.id) { mutableStateOf(original.title) }
    var cost by remember(original.id) { mutableStateOf(original.cost?.toString().orEmpty()) }
    var note by remember(original.id) { mutableStateOf(original.note) }
    var low by remember(original.id) { mutableStateOf(original.manualEnergy?.low?.toString().orEmpty()) }
    var high by remember(original.id) { mutableStateOf(original.manualEnergy?.takeIf { it.low != it.high }?.high?.toString().orEmpty()) }
    var date by remember(original.id) { mutableStateOf(original.whenLogged.date.toString()) }
    var time by remember(original.id) { mutableStateOf(nutritionTime(original.whenLogged)) }
    var components by remember(original.id) { mutableStateOf(original.components.map(::MealComponentFields)) }
    var expandComponents by remember(original.id) { mutableStateOf(false) }
    var expandTime by remember(original.id) { mutableStateOf(false) }
    var expandEnergy by remember(original.id) { mutableStateOf(original.manualEnergy != null) }
    var invalid by remember(original.id) { mutableStateOf(false) }

    NutritionHeading(if (original.saved) R.string.nutrition_edit_saved else R.string.nutrition_log_meal, back)
    NutritionField(title, { title = it }, R.string.nutrition_meal_name)
    OutlinedButton(
        onClick = { expandComponents = !expandComponents },
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.nutrition_edit_components)) }
    val componentSummary = components.map { it.title.trim() }.filter(String::isNotBlank).joinToString()
    Text(
        componentSummary.ifBlank { stringResource(R.string.nutrition_no_components) },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (expandComponents) {
        components.forEach { draft ->
            key(draft.id) {
                MealComponentEditor(
                    draft,
                    update = { next -> components = components.map { if (it.id == next.id) next else it } },
                    remove = { components = components.filterNot { it.id == draft.id } },
                )
            }
        }
        OutlinedButton(onClick = { components = components + MealComponentFields() }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.nutrition_add_component))
        }
    }
    NutritionField(cost, { cost = it }, R.string.nutrition_price, KeyboardType.Number, R.string.nutrition_price_optional)
    if (referencePrice != null && cost.isBlank()) {
        TextButton(onClick = { cost = referencePrice.toString() }) {
            Text(stringResource(R.string.nutrition_previous_price, nutritionIdr(referencePrice)))
        }
    }
    OutlinedButton(onClick = { expandEnergy = !expandEnergy }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.nutrition_manual_energy))
    }
    if (expandEnergy) {
        Text(stringResource(R.string.nutrition_manual_energy_note))
        NutritionField(low, { low = it }, R.string.nutrition_energy_low, KeyboardType.Number)
        NutritionField(high, { high = it }, R.string.nutrition_energy_high, KeyboardType.Number)
    }
    if (!original.saved) {
        OutlinedButton(onClick = { expandTime = !expandTime }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.nutrition_date_time))
        }
        Text(stringResource(R.string.nutrition_date_format, date, time))
        if (expandTime) {
            NutritionField(date, { date = it }, R.string.nutrition_date)
            NutritionField(time, { time = it }, R.string.nutrition_time)
        }
    }
    NutritionField(note, { note = it }, R.string.nutrition_note, singleLine = false)
    if (invalid) Text(stringResource(R.string.nutrition_invalid_meal), color = MaterialTheme.colorScheme.error)
    Button(
        modifier = Modifier.fillMaxWidth(),
        enabled = !busy,
        onClick = {
            val record = runCatching {
                require(title.isNotBlank())
                val timestamp = readMealTimestamp(original.whenLogged, date, time, today)
                val price = nutritionReadPrice(cost)
                original.copy(
                    title = title.trim(), cost = price, note = note.trim(), whenLogged = timestamp,
                    components = components.map(MealComponentFields::component), manualEnergy = readEnergy(low, high),
                ).also { it.energy }
            }.getOrNull()
            invalid = record == null
            if (record != null) save(record)
        },
    ) { Text(stringResource(R.string.nutrition_save_meal)) }
}

@Composable
private fun MealComponentEditor(draft: MealComponentFields, update: (MealComponentFields) -> Unit, remove: () -> Unit) {
    NutritionCard {
        NutritionField(draft.title, { update(draft.copy(title = it)) }, R.string.nutrition_component_name)
        NutritionField(draft.preparation, { update(draft.copy(preparation = it)) }, R.string.nutrition_preparation)
        NutritionField(draft.amount, { update(draft.copy(amount = it)) }, R.string.nutrition_portion, KeyboardType.Decimal)
        Text(stringResource(R.string.nutrition_unit), style = MaterialTheme.typography.labelLarge)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MealUnit.entries.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { unit ->
                        FilterChip(selected = draft.unit == unit, onClick = { update(draft.copy(unit = unit)) }, label = { Text(unit.label) })
                    }
                }
            }
        }
        if (draft.unit == MealUnit.GRAM) Text(stringResource(R.string.nutrition_measured_grams))
        Text(stringResource(R.string.nutrition_component_energy_note))
        NutritionField(draft.low, { update(draft.copy(low = it)) }, R.string.nutrition_energy_low, KeyboardType.Number)
        NutritionField(draft.high, { update(draft.copy(high = it)) }, R.string.nutrition_energy_high, KeyboardType.Number)
        NutritionField(draft.source, { update(draft.copy(source = it)) }, R.string.nutrition_component_source)
        TextButton(onClick = remove) { Text(stringResource(R.string.nutrition_component_remove)) }
    }
}

private fun readEnergy(low: String, high: String): EnergyRange? {
    if (low.isBlank() && high.isBlank()) return null
    val estimate = requireNotNull(low.trim().toIntOrNull())
    val upper = if (high.isBlank()) estimate else requireNotNull(high.trim().toIntOrNull())
    return EnergyRange(estimate.toLong(), upper.toLong())
}

internal fun nutritionReadPrice(input: String): Long? {
    val value = input.trim()
    if (value.isEmpty()) return null
    require(value.matches(Regex("[0-9]+|[0-9]{1,3}(\\.[0-9]{3})+")))
    return requireNotNull(value.replace(".", "").toLongOrNull())
        .also { require(it in 0..StarterPlan.MAX_BUDGET) }
}

internal fun readMealTimestamp(original: MealTimestamp, date: String, time: String, today: LocalDate): MealTimestamp {
    require(date.trim().matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")))
    val selectedDate = LocalDate.parse(date.trim())
    require(selectedDate <= today)
    if (selectedDate == original.date && time.trim() == nutritionTime(original)) return original
    val minutes = requireNotNull(clockMinutes(time))
    return MealTimestamp.at(selectedDate, LocalTime.of(minutes / 60, minutes % 60), original.zone)
}

@Composable
internal fun NutritionField(
    value: String,
    onChange: (String) -> Unit,
    label: Int,
    keyboardType: KeyboardType = KeyboardType.Text,
    supporting: Int? = null,
    singleLine: Boolean = true,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) },
        supportingText = if (supporting != null) ({ Text(stringResource(supporting)) }) else null,
        singleLine = singleLine,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
    )
}
