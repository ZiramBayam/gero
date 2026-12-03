package com.gero.personal

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.gero.personal.data.NutritionExpenseEntity
import com.gero.personal.data.NutritionExpenses
import com.gero.personal.data.NutritionStore
import com.gero.personal.domain.ExpenseCategory
import com.gero.personal.domain.MealTimestamp
import com.gero.personal.domain.NutritionBalance
import com.gero.personal.domain.NutritionPeriod
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

@Composable
internal fun NutritionExpensesScreen(
    today: LocalDate,
    store: NutritionStore,
    initialAdd: Boolean,
    consumeAdd: () -> Unit,
    back: () -> Unit,
    onMeal: (String) -> Unit,
    onChanged: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var period by rememberSaveable { mutableStateOf(NutritionPeriod.DAY) }
    var loaded by remember { mutableStateOf<NutritionExpenses?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var loadFailed by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var editor by remember { mutableStateOf<NutritionExpenseEntity?>(null) }
    var budgetEditor by remember { mutableStateOf<ExpenseCategory?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    fun update(task: suspend () -> Unit) {
        if (working) return
        working = true
        saveFailed = false
        scope.launch {
            try {
                task()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                saveFailed = true
            } finally {
                working = false
            }
        }
    }
    fun startExpense() {
        update {
            val at = store.mealTime()
            editor = NutritionExpenseEntity(
                UUID.randomUUID().toString(), at.date.toString(), at.millis, at.zone.id,
                ExpenseCategory.FOOD.name, 0, false, "",
            )
        }
    }
    fun committed() {
        editor = null
        budgetEditor = null
        revision++
        onChanged()
    }
    fun leaveEditor() {
        editor = null
        saveFailed = false
    }

    LaunchedEffect(today, period, revision) {
        loadFailed = false
        try {
            loaded = store.expenses(today, period)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            loadFailed = true
        }
    }
    LaunchedEffect(initialAdd) {
        if (initialAdd) {
            consumeAdd()
            startExpense()
        }
    }
    BackHandler(enabled = editor != null && !working, onBack = ::leaveEditor)

    if (saveFailed) Text(stringResource(R.string.nutrition_save_error), color = MaterialTheme.colorScheme.error)
    val edit = editor
    if (edit != null) {
        StandaloneExpenseEditor(
            edit, today, working, ::leaveEditor,
            save = { entry ->
                update {
                    store.saveExpense(entry, editing = edit.amount > 0)
                    committed()
                }
            },
            delete = if (edit.amount > 0) ({ confirmDelete = true }) else null,
        )
        if (confirmDelete) {
            AlertDialog(
                onDismissRequest = { if (!working) confirmDelete = false },
                title = { Text(stringResource(R.string.nutrition_delete_expense_title)) },
                text = { Text(stringResource(R.string.nutrition_delete_expense_body, edit.title)) },
                dismissButton = {
                    TextButton(enabled = !working, onClick = { confirmDelete = false }) { Text(stringResource(R.string.nutrition_cancel)) }
                },
                confirmButton = {
                    TextButton(
                        enabled = !working,
                        onClick = {
                            update {
                                store.deleteExpense(edit.id)
                                confirmDelete = false
                                committed()
                            }
                        },
                    ) { Text(stringResource(R.string.nutrition_delete)) }
                },
            )
        }
        return
    }

    NutritionHeading(R.string.nutrition_expenses, back)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        NutritionPeriod.entries.forEach { candidate ->
            FilterChip(
                selected = candidate == period,
                onClick = {
                    if (candidate != period) {
                        loaded = null
                        period = candidate
                    }
                },
                modifier = Modifier.weight(1f),
                label = { Text(stringResource(periodLabel(candidate))) },
            )
        }
    }
    val data = loaded
    when {
        loadFailed -> Button(onClick = { revision++ }) { Text(stringResource(R.string.nutrition_retry)) }
        data == null -> CircularProgressIndicator()
        else -> {
            ExpenseGroup(
                ExpenseCategory.FOOD,
                data.food,
                data.entries.filter { it.category == ExpenseCategory.FOOD.name },
                data.missingFoodPrices,
                editBudget = { budgetEditor = ExpenseCategory.FOOD },
                onMeal = onMeal,
                onExpense = { editor = it },
            )
            ExpenseGroup(
                ExpenseCategory.PERSONAL_CARE,
                data.care,
                data.entries.filter { it.category == ExpenseCategory.PERSONAL_CARE.name },
                missingPrices = 0,
                editBudget = if (period == NutritionPeriod.MONTH) ({ budgetEditor = ExpenseCategory.PERSONAL_CARE }) else null,
                onMeal = onMeal,
                onExpense = { editor = it },
            )
            val category = budgetEditor
            if (category != null) {
                val limit = if (category == ExpenseCategory.FOOD) data.food.limit else data.care.limit
                NutritionBudgetEditor(category, limit, working, saveFailed, { budgetEditor = null }) { amount ->
                    update {
                        store.setBudget(category, period, amount)
                        committed()
                    }
                }
            }
        }
    }
    Button(onClick = ::startExpense, enabled = !working, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.nutrition_add_expense))
    }
}

@Composable
private fun ExpenseGroup(
    category: ExpenseCategory,
    balance: NutritionBalance,
    entries: List<NutritionExpenseEntity>,
    missingPrices: Int,
    editBudget: (() -> Unit)?,
    onMeal: (String) -> Unit,
    onExpense: (NutritionExpenseEntity) -> Unit,
) {
    NutritionHeading(
        categoryLabel(category),
        action = if (editBudget == null) null else ({
            TextButton(onClick = editBudget) { Text(stringResource(R.string.nutrition_edit_budget)) }
        }),
    )
    NutritionCard {
        val limit = balance.limit
        Text(
            if (limit == null) stringResource(R.string.nutrition_no_budget)
            else stringResource(R.string.nutrition_remaining, nutritionIdr(checkNotNull(balance.remaining))),
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            if (limit == null) stringResource(R.string.nutrition_recorded, nutritionIdr(balance.spent))
            else stringResource(R.string.nutrition_spent_of, nutritionIdr(balance.spent), nutritionIdr(limit)),
        )
        if (missingPrices > 0) Text(stringResource(R.string.nutrition_missing_prices, missingPrices))
    }
    entries.forEach { expense ->
        val kind = when {
            expense.mealId != null -> R.string.nutrition_linked_meal
            expense.sourceId != null -> R.string.nutrition_linked_care
            expense.adjustment -> R.string.nutrition_refund
            else -> R.string.nutrition_standalone
        }
        val amount = if (expense.adjustment) -expense.amount else expense.amount
        val pick: (() -> Unit)? = when {
            expense.mealId != null -> ({ onMeal(expense.mealId) })
            expense.sourceId != null -> null
            else -> ({ onExpense(expense) })
        }
        NutritionRow(expense.title, "${nutritionIdr(amount)} · ${stringResource(kind)}", pick)
    }
}

@Composable
private fun StandaloneExpenseEditor(
    entry: NutritionExpenseEntity,
    today: LocalDate,
    busy: Boolean,
    back: () -> Unit,
    save: (NutritionExpenseEntity) -> Unit,
    delete: (() -> Unit)?,
) {
    val timestamp = remember(entry.id) {
        MealTimestamp(LocalDate.parse(entry.date), entry.timestampMillis, ZoneId.of(entry.zoneId))
    }
    var title by remember(entry.id) { mutableStateOf(entry.title) }
    var amount by remember(entry.id) { mutableStateOf(if (entry.amount > 0) entry.amount.toString() else "") }
    var selected by remember(entry.id) { mutableStateOf(ExpenseCategory.valueOf(entry.category)) }
    var refund by remember(entry.id) { mutableStateOf(entry.adjustment) }
    var date by remember(entry.id) { mutableStateOf(entry.date) }
    var time by remember(entry.id) { mutableStateOf(nutritionTime(timestamp)) }
    var editTime by remember(entry.id) { mutableStateOf(false) }
    var invalid by remember(entry.id) { mutableStateOf(false) }

    NutritionHeading(if (entry.amount > 0) R.string.nutrition_edit_expense else R.string.nutrition_add_expense, back)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ExpenseCategory.entries.forEach { category ->
            FilterChip(
                selected = selected == category,
                onClick = { selected = category },
                modifier = Modifier.weight(1f),
                label = { Text(stringResource(categoryLabel(category))) },
            )
        }
    }
    NutritionField(title, { title = it }, R.string.nutrition_expense_title)
    NutritionField(amount, { amount = it }, R.string.nutrition_expense_amount, KeyboardType.Number)
    NutritionToggle(R.string.nutrition_refund, refund) { refund = it }
    OutlinedButton(onClick = { editTime = !editTime }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.nutrition_date_time)) }
    Text(stringResource(R.string.nutrition_date_format, date, time))
    if (editTime) {
        NutritionField(date, { date = it }, R.string.nutrition_date)
        NutritionField(time, { time = it }, R.string.nutrition_time)
    }
    if (invalid) Text(stringResource(R.string.nutrition_invalid_expense), color = MaterialTheme.colorScheme.error)
    Button(
        modifier = Modifier.fillMaxWidth(),
        enabled = !busy,
        onClick = {
            val draft = runCatching {
                require(title.isNotBlank())
                val paid = requireNotNull(nutritionReadPrice(amount))
                require(paid > 0)
                val whenPaid = readMealTimestamp(timestamp, date, time, today)
                entry.copy(
                    title = title.trim(), amount = paid, category = selected.name, adjustment = refund,
                    date = whenPaid.date.toString(), timestampMillis = whenPaid.millis, zoneId = whenPaid.zone.id,
                )
            }.getOrNull()
            invalid = draft == null
            if (draft != null) save(draft)
        },
    ) { Text(stringResource(R.string.nutrition_save_expense)) }
    if (delete != null) TextButton(enabled = !busy, onClick = delete) { Text(stringResource(R.string.nutrition_delete)) }
}

@Composable
private fun NutritionBudgetEditor(
    category: ExpenseCategory,
    limit: Long?,
    working: Boolean,
    saveFailed: Boolean,
    cancel: () -> Unit,
    save: (Long?) -> Unit,
) {
    var amount by remember(category, limit) { mutableStateOf(limit?.toString().orEmpty()) }
    var invalid by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!working) cancel() },
        title = { Text(stringResource(R.string.nutrition_edit_budget)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(categoryLabel(category)))
                NutritionField(amount, { amount = it }, R.string.nutrition_budget_limit, KeyboardType.Number, R.string.nutrition_budget_blank)
                if (invalid) Text(stringResource(R.string.nutrition_invalid_budget), color = MaterialTheme.colorScheme.error)
                if (saveFailed) Text(stringResource(R.string.nutrition_save_error), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = cancel, enabled = !working) { Text(stringResource(R.string.nutrition_cancel)) }
        },
        confirmButton = {
            TextButton(
                enabled = !working,
                onClick = {
                    val parsed = runCatching { nutritionReadPrice(amount) }
                    invalid = parsed.isFailure
                    if (!invalid) save(parsed.getOrNull())
                },
            ) { Text(stringResource(R.string.nutrition_save)) }
        },
    )
}

@Composable
internal fun NutritionToggle(label: Int, selected: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = selected, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = selected, onCheckedChange = null, modifier = Modifier.weight(.16f))
        Text(stringResource(label), modifier = Modifier.weight(.84f))
    }
}

private fun categoryLabel(value: ExpenseCategory): Int = when (value) {
    ExpenseCategory.FOOD -> R.string.nutrition_food
    ExpenseCategory.PERSONAL_CARE -> R.string.nutrition_care
}

private fun periodLabel(value: NutritionPeriod): Int = when (value) {
    NutritionPeriod.DAY -> R.string.nutrition_period_day
    NutritionPeriod.WEEK -> R.string.nutrition_period_week
    NutritionPeriod.MONTH -> R.string.nutrition_period_month
}
