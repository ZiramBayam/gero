package com.gero.personal

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.gero.personal.data.MealRecord
import com.gero.personal.data.NutritionDay
import com.gero.personal.data.NutritionStore
import com.gero.personal.domain.EnergyRange
import com.gero.personal.domain.MealComponent
import com.gero.personal.domain.MealTimestamp
import com.gero.personal.domain.MealUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

internal enum class NutritionLaunch { Dashboard, AddMeal, RepeatRecent, AddExpense }

private enum class NutritionPage { DAY, CHOOSE, EDIT, HISTORY, DETAIL, SAVED, ADVISOR, EXPENSES }

internal data class MealChoice(val title: String, val components: List<MealComponent>, val referencePrice: Long? = null, val manual: EnergyRange? = null) {
    fun draft(time: MealTimestamp, saved: Boolean = false) =
        MealRecord(UUID.randomUUID().toString(), title, time, null, components, manual, "", saved)
}

private fun MealRecord.choice() = MealChoice(title, components, cost, manualEnergy)

private val mealPresets = listOf(
    MealChoice("Padang ayam balado", listOf(MealComponent("Nasi", unit = MealUnit.SCOOP), MealComponent("Ayam balado", unit = MealUnit.PIECE), MealComponent("Daun singkong"), MealComponent("Kuah dan sambal")), 13_000),
    MealChoice("Ayam geprek", listOf(MealComponent("Nasi", unit = MealUnit.SCOOP), MealComponent("Ayam goreng tepung", unit = MealUnit.PIECE), MealComponent("Sambal"), MealComponent("Lalapan")), 12_000),
    MealChoice("Warteg telur-tempe", listOf(MealComponent("Nasi", unit = MealUnit.SCOOP), MealComponent("Telur", unit = MealUnit.PIECE), MealComponent("Tempe", unit = MealUnit.PIECE), MealComponent("Sayur")), 9_000),
    MealChoice("Soto ayam", listOf(MealComponent("Nasi atau mi"), MealComponent("Ayam"), MealComponent("Kuah"), MealComponent("Pelengkap")), 10_000),
)

@Composable
internal fun NutritionScreen(
    today: LocalDate,
    store: NutritionStore,
    launch: NutritionLaunch = NutritionLaunch.Dashboard,
    onExit: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var page by remember { mutableStateOf(NutritionPage.DAY) }
    var detailOrigin by remember { mutableStateOf(NutritionPage.DAY) }
    var editorOrigin by remember { mutableStateOf(NutritionPage.DAY) }
    var day by remember { mutableStateOf<NutritionDay?>(null) }
    var meal by remember { mutableStateOf<MealRecord?>(null) }
    var editor by remember { mutableStateOf<MealRecord?>(null) }
    var referencePrice by remember { mutableStateOf<Long?>(null) }
    var delete by remember { mutableStateOf(false) }
    var addingExpense by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var started by remember(launch) { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }

    fun runAction(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        saveError = false
        scope.launch {
            try {
                block()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                saveError = true
            } finally {
                busy = false
            }
        }
    }
    fun newMeal(choice: MealChoice?, returnTo: NutritionPage, saved: Boolean = false, initialPrice: Long? = null) {
        runAction {
            editor = (choice ?: MealChoice("", emptyList())).draft(store.mealTime(), saved).copy(cost = initialPrice)
            referencePrice = choice?.referencePrice
            editorOrigin = returnTo
            page = NutritionPage.EDIT
        }
    }
    fun openDetail(record: MealRecord, returnTo: NutritionPage) {
        meal = record
        detailOrigin = returnTo
        page = NutritionPage.DETAIL
    }
    fun goBack() {
        saveError = false
        page = when (page) {
            NutritionPage.EDIT -> editorOrigin
            NutritionPage.DETAIL -> detailOrigin
            NutritionPage.DAY -> {
                onExit()
                NutritionPage.DAY
            }
            else -> NutritionPage.DAY
        }
    }

    LaunchedEffect(store, today, revision) {
        loadError = false
        try {
            day = store.day(today)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            loadError = true
        }
    }
    LaunchedEffect(launch, day != null) {
        val loadedDay = day ?: return@LaunchedEffect
        if (started) return@LaunchedEffect
        started = true
        when (launch) {
            NutritionLaunch.Dashboard -> Unit
            NutritionLaunch.AddMeal -> page = NutritionPage.CHOOSE
            NutritionLaunch.RepeatRecent -> {
                val recent = loadedDay.recent.firstOrNull()
                if (recent == null) page = NutritionPage.CHOOSE else newMeal(recent.choice(), NutritionPage.DAY)
            }
            NutritionLaunch.AddExpense -> {
                addingExpense = true
                page = NutritionPage.EXPENSES
            }
        }
    }
    BackHandler(page != NutritionPage.DAY && !busy, ::goBack)

    val data = day
    if (data == null || loadError) {
        NutritionHeading(R.string.nutrition_title)
        if (loadError) {
            Text(stringResource(R.string.nutrition_load_error))
            Button(onClick = { revision++ }) { Text(stringResource(R.string.nutrition_retry)) }
        } else {
            CircularProgressIndicator()
        }
        return
    }
    if (saveError) Text(stringResource(R.string.nutrition_save_error), color = MaterialTheme.colorScheme.error)
    when (page) {
        NutritionPage.DAY -> NutritionDashboard(
            today, data,
            onAdd = { page = NutritionPage.CHOOSE },
            onHistory = { page = NutritionPage.HISTORY },
            onSaved = { page = NutritionPage.SAVED },
            onAdvisor = { page = NutritionPage.ADVISOR },
            onExpenses = { page = NutritionPage.EXPENSES },
            onMeal = { openDetail(it, NutritionPage.DAY) },
        )
        NutritionPage.CHOOSE -> MealChooser(data, ::goBack, { newMeal(it, NutritionPage.CHOOSE) })
        NutritionPage.EDIT -> editor?.let { draft ->
            MealEditor(draft, referencePrice, today, busy, ::goBack) { record ->
                runAction {
                    store.saveMeal(record, editing = meal?.id == record.id)
                    revision++
                    page = when {
                        record.saved -> NutritionPage.SAVED
                        meal?.id == record.id -> NutritionPage.DETAIL
                        else -> NutritionPage.DAY
                    }
                    if (meal?.id == record.id) meal = record
                }
            }
        }
        NutritionPage.HISTORY -> MealHistory(store, revision, ::goBack) { openDetail(it, NutritionPage.HISTORY) }
        NutritionPage.DETAIL -> meal?.let { record ->
            MealDetails(
                record,
                ::goBack,
                edit = {
                    editor = record
                    referencePrice = null
                    editorOrigin = NutritionPage.DETAIL
                    page = NutritionPage.EDIT
                },
                repeat = { newMeal(record.choice(), NutritionPage.DETAIL) },
                saveFavorite = {
                    runAction {
                        store.saveMeal(record.duplicate(store.mealTime(), saved = true))
                        revision++
                        page = NutritionPage.SAVED
                    }
                },
                delete = { delete = true },
            )
            if (delete) {
                AlertDialog(
                    onDismissRequest = { if (!busy) delete = false },
                    title = { Text(stringResource(R.string.nutrition_delete_meal_title)) },
                    text = {
                        val message = if (record.saved) R.string.nutrition_delete_saved_body else R.string.nutrition_delete_meal_body
                        Text(stringResource(message, record.title))
                    },
                    dismissButton = { TextButton(onClick = { delete = false }, enabled = !busy) { Text(stringResource(R.string.nutrition_keep_meal)) } },
                    confirmButton = {
                        TextButton(
                            enabled = !busy,
                            onClick = {
                                runAction {
                                    store.deleteMeal(record.id)
                                    delete = false
                                    revision++
                                    goBack()
                                }
                            },
                        ) { Text(stringResource(R.string.nutrition_delete_meal)) }
                    },
                )
            }
        }
        NutritionPage.SAVED -> SavedMeals(data.saved, ::goBack, { newMeal(null, NutritionPage.SAVED, saved = true) }) {
            openDetail(it, NutritionPage.SAVED)
        }
        NutritionPage.ADVISOR -> MealAdvisor(
            choices = (data.saved + data.recent).map(MealRecord::choice) + mealPresets,
            balance = data.budget,
            back = ::goBack,
            log = { choice, price -> newMeal(choice, NutritionPage.ADVISOR, initialPrice = price) },
        )
        NutritionPage.EXPENSES -> NutritionExpensesScreen(
            today, store, addingExpense, { addingExpense = false }, ::goBack,
            onMeal = { id -> runAction { store.meal(id)?.let { openDetail(it, NutritionPage.EXPENSES) } } },
            onChanged = { revision++ },
        )
    }
}

@Composable
private fun NutritionDashboard(
    date: LocalDate,
    day: NutritionDay,
    onAdd: () -> Unit,
    onHistory: () -> Unit,
    onSaved: () -> Unit,
    onAdvisor: () -> Unit,
    onExpenses: () -> Unit,
    onMeal: (MealRecord) -> Unit,
) {
    NutritionHeading(R.string.nutrition_title, action = { Button(onClick = onAdd) { Text(stringResource(R.string.nutrition_add_meal)) } })
    Text(nutritionDate(date), color = MaterialTheme.colorScheme.onSurfaceVariant)
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFFEEF1DB), contentColor = Color(0xFF202E20)),
        shape = RoundedCornerShape(24.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(stringResource(R.string.nutrition_budget), style = MaterialTheme.typography.titleMedium)
            val limit = day.budget.limit
            val remaining = day.budget.remaining
            if (remaining != null && limit != null) {
                Text(stringResource(R.string.nutrition_remaining, nutritionIdr(remaining)), style = MaterialTheme.typography.headlineMedium)
                Text(stringResource(R.string.nutrition_spent_of, nutritionIdr(day.budget.spent), nutritionIdr(limit)))
            } else {
                Text(stringResource(R.string.nutrition_recorded, nutritionIdr(day.budget.spent)))
            }
        }
    }
    NutritionHeading(R.string.nutrition_meals_today, action = { TextButton(onClick = onHistory) { Text(stringResource(R.string.nutrition_history)) } })
    if (day.meals.isEmpty()) {
        NutritionCard {
            Text(stringResource(R.string.nutrition_empty_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.nutrition_empty_body))
        }
    } else {
        MealList(day.meals, onMeal)
        val summary = day.summary
        NutritionCard {
            val label = when {
                summary.knownEnergy == null -> R.string.nutrition_energy_unknown
                summary.incompleteEnergyMeals > 0 -> R.string.nutrition_energy_partial
                else -> R.string.nutrition_energy_known
            }
            Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
            summary.knownEnergy?.let { Text(nutritionEnergy(it)) }
            if (summary.incompleteEnergyMeals > 0) Text(stringResource(R.string.nutrition_incomplete_energy, summary.incompleteEnergyMeals))
            if (summary.missingPrices > 0) Text(stringResource(R.string.nutrition_missing_prices, summary.missingPrices))
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onSaved, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.nutrition_saved)) }
        OutlinedButton(onClick = onAdvisor, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.nutrition_advisor)) }
    }
    OutlinedButton(onClick = onExpenses, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.nutrition_view_expenses)) }
}

@Composable
private fun MealChooser(day: NutritionDay, back: () -> Unit, choose: (MealChoice?) -> Unit) {
    var query by remember { mutableStateOf("") }
    val saved = day.saved.filter { it.title.contains(query.trim(), ignoreCase = true) }
    val recent = day.recent.filter { meal -> meal.title.contains(query.trim(), ignoreCase = true) && saved.none { it.title.equals(meal.title, ignoreCase = true) } }
    val presets = mealPresets.filter { it.title.contains(query.trim(), ignoreCase = true) }
    NutritionHeading(R.string.nutrition_add_meal, back)
    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.nutrition_find_meal)) })
    if (saved.isNotEmpty() || recent.isNotEmpty()) {
        Text(stringResource(R.string.nutrition_saved_recent), style = MaterialTheme.typography.titleMedium)
        saved.forEach { meal -> NutritionRow(meal.title, stringResource(R.string.nutrition_saved_label)) { choose(meal.choice()) } }
        recent.forEach { meal -> NutritionRow(meal.title, stringResource(R.string.nutrition_recent_label)) { choose(meal.choice()) } }
    }
    if (presets.isNotEmpty()) {
        Text(stringResource(R.string.nutrition_preset_label), style = MaterialTheme.typography.titleMedium)
        presets.forEach { preset -> NutritionRow(preset.title, nutritionIdr(checkNotNull(preset.referencePrice))) { choose(preset) } }
    }
    if (saved.isEmpty() && recent.isEmpty() && presets.isEmpty()) Text(stringResource(R.string.nutrition_no_results))
    OutlinedButton(onClick = { choose(null) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.nutrition_add_custom)) }
}

@Composable
private fun SavedMeals(records: List<MealRecord>, back: () -> Unit, add: () -> Unit, select: (MealRecord) -> Unit) {
    var query by remember { mutableStateOf("") }
    NutritionHeading(R.string.nutrition_saved, back)
    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.nutrition_find_meal)) })
    val visible = records.filter { it.title.contains(query.trim(), ignoreCase = true) }
    if (visible.isEmpty()) Text(stringResource(if (records.isEmpty()) R.string.nutrition_empty_saved else R.string.nutrition_no_results))
    visible.forEach { meal -> NutritionRow(meal.title, meal.components.joinToString { it.title }) { select(meal) } }
    Button(onClick = add, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.nutrition_add_saved)) }
}

@Composable
private fun MealHistory(store: NutritionStore, revision: Int, back: () -> Unit, select: (MealRecord) -> Unit) {
    var meals by remember { mutableStateOf<List<MealRecord>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(store, revision, retry) {
        failed = false
        try {
            meals = store.history()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            failed = true
        }
    }
    NutritionHeading(R.string.nutrition_meal_history, back)
    when {
        failed -> Button(onClick = { retry++ }) { Text(stringResource(R.string.nutrition_retry)) }
        meals == null -> CircularProgressIndicator()
        meals.isNullOrEmpty() -> Text(stringResource(R.string.nutrition_empty_title))
        else -> meals.orEmpty().groupBy { it.whenLogged.date }.forEach { (date, group) ->
            Text(nutritionDate(date), style = MaterialTheme.typography.titleMedium)
            MealList(group, select)
        }
    }
}

@Composable
private fun MealList(records: List<MealRecord>, show: (MealRecord) -> Unit) {
    Card(shape = RoundedCornerShape(18.dp)) {
        records.forEachIndexed { index, record ->
            if (index > 0) HorizontalDivider()
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button) { show(record) }.padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(record.title, style = MaterialTheme.typography.titleMedium)
                    Text(nutritionTime(record.whenLogged), style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    record.cost?.let(::nutritionIdr) ?: stringResource(R.string.nutrition_price_unknown),
                    modifier = Modifier.weight(.65f),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun MealDetails(
    record: MealRecord,
    back: () -> Unit,
    edit: () -> Unit,
    repeat: () -> Unit,
    saveFavorite: () -> Unit,
    delete: () -> Unit,
) {
    NutritionHeading(if (record.saved) R.string.nutrition_saved else R.string.nutrition_meal_detail, back)
    Text(record.title, style = MaterialTheme.typography.headlineLarge)
    NutritionCard {
        if (!record.saved) Text(stringResource(R.string.nutrition_date_format, nutritionDate(record.whenLogged.date), nutritionTime(record.whenLogged)))
        Text(record.cost?.let(::nutritionIdr) ?: stringResource(R.string.nutrition_price_unknown))
        val energy = record.energy
        Text(energy.range?.let { nutritionEnergy(it) } ?: stringResource(R.string.nutrition_energy_unknown))
        if (energy.range != null && energy.partial) Text(stringResource(R.string.nutrition_energy_partial))
        if (record.manualEnergy != null) Text(stringResource(R.string.nutrition_manual_override))
        if (record.note.isNotBlank()) Text(record.note)
    }
    if (record.components.isNotEmpty()) {
        Text(stringResource(R.string.nutrition_components), style = MaterialTheme.typography.titleMedium)
        record.components.forEach { item ->
            val perUnit = item.energy?.let { stringResource(R.string.nutrition_energy_per_unit, nutritionEnergy(it), item.unit.label) }
                ?: stringResource(R.string.nutrition_energy_unknown)
            val amount = item.portion.stripTrailingZeros().toPlainString().replace('.', ',') + " " + item.unit.label
            val details = listOf(amount, item.preparation, perUnit, item.source).filter(String::isNotBlank).joinToString(" · ")
            NutritionRow(item.title, details)
        }
    }
    Button(onClick = if (record.saved) repeat else edit, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(if (record.saved) R.string.nutrition_log_meal else R.string.nutrition_edit_meal))
    }
    OutlinedButton(onClick = if (record.saved) edit else saveFavorite, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(if (record.saved) R.string.nutrition_edit_saved else R.string.nutrition_save_as_template))
    }
    TextButton(onClick = delete, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.nutrition_delete_meal)) }
}

@Composable
internal fun NutritionHeading(title: Int, back: (() -> Unit)? = null, action: @Composable (() -> Unit)? = null) {
    if (back != null) TextButton(onClick = back) { Text(stringResource(R.string.nutrition_back)) }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(title), modifier = Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
        action?.invoke()
    }
}

@Composable
internal fun NutritionCard(content: @Composable () -> Unit) {
    Card(shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

@Composable
internal fun NutritionRow(title: String, supporting: String, pick: (() -> Unit)? = null) {
    Card(shape = RoundedCornerShape(15.dp)) {
        Column(
            (if (pick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = pick)).fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (supporting.isNotBlank()) Text(supporting, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private val nutritionLocale = Locale.forLanguageTag("id-ID")

internal fun nutritionIdr(amount: Long): String {
    val value = NumberFormat.getIntegerInstance(nutritionLocale).format(amount)
    return if (amount < 0) "−Rp${value.removePrefix("-")}" else "Rp$value"
}

internal fun nutritionDate(date: LocalDate): String =
    date.format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", nutritionLocale))

internal fun nutritionTime(time: MealTimestamp): String = time.time.format(DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT))

@Composable
internal fun nutritionEnergy(value: EnergyRange): String = if (value.low == value.high) {
    stringResource(R.string.nutrition_energy_value, value.low)
} else {
    stringResource(R.string.nutrition_energy_range, value.low, value.high)
}
