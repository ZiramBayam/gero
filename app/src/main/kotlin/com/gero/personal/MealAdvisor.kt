package com.gero.personal

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.gero.personal.domain.MealAdvice
import com.gero.personal.domain.NutritionBalance
import com.gero.personal.domain.adviseMeal

@Composable
internal fun MealAdvisor(
    choices: List<MealChoice>,
    balance: NutritionBalance,
    back: () -> Unit,
    log: (MealChoice, Long?) -> Unit,
) {
    var selected by remember { mutableStateOf<MealChoice?>(null) }
    var choosing by remember { mutableStateOf(false) }
    var price by remember { mutableStateOf("") }
    var protein by remember { mutableStateOf(false) }
    var vegetables by remember { mutableStateOf(false) }
    var portionPreference by remember { mutableStateOf("") }
    val amount = runCatching { nutritionReadPrice(price) }.getOrNull()
    val validPrice = price.isBlank() || amount != null
    val meal = selected
    NutritionHeading(R.string.nutrition_advisor, back)
    NutritionCard {
        Text(stringResource(R.string.nutrition_meal_idea), style = MaterialTheme.typography.titleMedium)
        OutlinedButton(onClick = { choosing = !choosing }, modifier = Modifier.fillMaxWidth()) {
            Text(meal?.title ?: stringResource(R.string.nutrition_choose_idea))
        }
        if (choosing) {
            choices.distinctBy { it.title.trim().lowercase() }.forEach { choice ->
                NutritionRow(choice.title, choice.components.joinToString { it.title }) {
                    selected = choice
                    choosing = false
                    price = ""
                }
            }
        }
        NutritionField(price, { price = it }, R.string.nutrition_price, KeyboardType.Number, R.string.nutrition_price_optional)
    }
    NutritionCard {
        Text(stringResource(R.string.nutrition_budget), style = MaterialTheme.typography.titleMedium)
        balance.remaining?.let { Text(stringResource(R.string.nutrition_remaining, nutritionIdr(it))) }
            ?: Text(stringResource(R.string.nutrition_no_budget))
    }
    NutritionToggle(R.string.nutrition_protein, protein) { protein = it }
    NutritionToggle(R.string.nutrition_vegetables, vegetables) { vegetables = it }
    NutritionField(portionPreference, { portionPreference = it }, R.string.nutrition_portion_preference)
    NutritionCard {
        adviseMeal(amount, balance.remaining, protein, vegetables).forEach { idea ->
            val copy = when (idea) {
                MealAdvice.CHEAPER_IF_AVAILABLE -> stringResource(R.string.nutrition_advice_cheaper)
                MealAdvice.KEEP_PROTEIN -> stringResource(R.string.nutrition_advice_protein)
                MealAdvice.CHOOSE_VEGETABLES -> stringResource(R.string.nutrition_advice_veg)
                MealAdvice.CHOOSE_WATER -> stringResource(R.string.nutrition_advice_water)
                MealAdvice.FOLLOW_HUNGER -> if (portionPreference.isBlank()) {
                    stringResource(R.string.nutrition_advice_hunger)
                } else {
                    stringResource(R.string.nutrition_advice_portion, portionPreference.trim())
                }
            }
            Text(copy)
        }
        if (amount == null) Text(stringResource(R.string.nutrition_advice_unknown), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Button(
        onClick = { if (meal != null) log(meal, amount) },
        enabled = meal != null && validPrice,
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.nutrition_log_idea)) }
}
