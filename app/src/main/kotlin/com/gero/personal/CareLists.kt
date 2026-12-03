package com.gero.personal

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.gero.personal.data.CareHealthStatus
import com.gero.personal.data.CareHealthTodo
import com.gero.personal.data.CareShoppingItem
import com.gero.personal.data.CareSnapshot
import com.gero.personal.data.CareStore
import com.gero.personal.domain.StarterPlan
import java.time.LocalDate

@Composable
internal fun CareShoppingScreen(data: CareSnapshot, today: LocalDate, store: CareStore, write: CareWrite) {
    var adding by rememberSaveable { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableStateOf<Long?>(null) }
    var stockId by rememberSaveable { mutableStateOf<Long?>(null) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val item = data.shopping.find { it.id == selectedId }
    val stock = data.products.find { it.id == stockId }
    val pendingIds = data.shopping.filterNot { it.purchased }.mapNotNull { it.productId }.toSet()
    val suggestions = data.products.filter { it.status.needsRestock && it.id !in pendingIds }
    if (data.shopping.isEmpty()) Text(stringResource(R.string.care_shopping_empty))
    for ((label, items) in listOf(R.string.care_shopping_to_buy to data.shopping.filterNot { it.purchased }, R.string.care_shopping_bought to data.shopping.filter { it.purchased })) {
        if (items.isNotEmpty()) CareHeading(label)
        for (entry in items) {
            CareRow(entry.name, stringResource(if (entry.productId != null) R.string.care_shopping_source_inventory else R.string.care_shopping_source_manual)) {
                selectedId = entry.id
            }
        }
    }
    if (suggestions.isNotEmpty()) CareHeading(R.string.care_add_from_stock)
    for (product in suggestions) {
        CareRow(product.name, stringResource(product.status.label)) { stockId = product.id }
    }
    CareAddButton(R.string.care_add_shopping) { adding = true }
    if (stock != null) InventoryCartPrompt(stock, { stockId = null }) {
        write({ store.addFromInventory(stock) }) { stockId = null }
    }
    if (adding) {
        var name by rememberSaveable { mutableStateOf("") }
        CareForm(R.string.care_add_shopping, { adding = false }, name.isNotBlank(), save = {
            write({ store.addShopping(name.trim()) }) { adding = false }
        }) { CareField(R.string.care_name, name, { name = it }) }
    }
    if (item != null) {
        if (deleting) {
            CareDeletePrompt(item.name, { deleting = false }) {
                write({ store.deleteShopping(item) }) { selectedId = null; deleting = false }
            }
        } else {
            CarePurchaseForm(item, store.canLogPurchaseExpense, { selectedId = null }, { deleting = true }) { price, expense ->
                write({ store.markPurchased(item, today, price, expense) }) { selectedId = null }
            }
        }
    }
}

@Composable
private fun CarePurchaseForm(
    item: CareShoppingItem,
    canLogExpense: Boolean,
    close: () -> Unit,
    delete: () -> Unit,
    bought: (Long?, Boolean) -> Unit,
) {
    var input by rememberSaveable(item.id) { mutableStateOf("") }
    var expense by rememberSaveable(item.id) { mutableStateOf(false) }
    val amount = input.toLongOrNull()?.takeIf { it in 0..StarterPlan.MAX_BUDGET }
    CareForm(
        if (item.purchased) R.string.care_shopping_bought else R.string.care_shopping_to_buy,
        close,
        valid = item.purchased || (input.isBlank() || amount != null) && (!expense || (amount ?: 0L) > 0),
        confirmLabel = if (item.purchased) android.R.string.ok else R.string.care_shopping_buy_action,
        save = { if (item.purchased) close() else bought(amount, expense) },
    ) {
        Text(item.name)
        if (!item.purchased && item.productId != null) {
            CareField(R.string.care_price, input, { input = it }, KeyboardType.Number)
            if (canLogExpense) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(expense, { expense = it })
                    Text(stringResource(R.string.care_purchase_expense))
                }
            }
        }
        TextButton(onClick = delete) { Text(stringResource(R.string.care_delete)) }
    }
}

@Composable
internal fun CareHealthScreen(tasks: List<CareHealthTodo>, today: LocalDate, store: CareStore, write: CareWrite) {
    var adding by rememberSaveable { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableStateOf<Long?>(null) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var guide by rememberSaveable { mutableStateOf(false) }
    val selected = tasks.find { it.id == selectedId }
    BackHandler(guide) { guide = false }
    if (guide) {
        TextButton(onClick = { guide = false }) { Text(stringResource(R.string.back)) }
        CareArticleById("health")
        return
    }
    if (tasks.isEmpty()) Text(stringResource(R.string.care_health_empty))
    for ((heading, group) in listOf(
        R.string.care_health_next to tasks.filter { it.status in setOf(CareHealthStatus.PENDING, CareHealthStatus.BOOKED, CareHealthStatus.DEFERRED) },
        R.string.care_health_completed to tasks.filter { it.status == CareHealthStatus.COMPLETED },
        R.string.care_health_declined to tasks.filter { it.status == CareHealthStatus.DECLINED },
    )) {
        if (group.isNotEmpty()) CareHeading(heading)
        for (task in group) {
            val status = stringResource(task.status.label)
            val date = (task.completedDate ?: task.due)?.careDate() ?: stringResource(R.string.care_no_date)
            CareRow(task.title, stringResource(R.string.care_history_entry, status, date)) { selectedId = task.id }
        }
    }
    CareAddButton(R.string.care_health_add) { adding = true }
    TextButton(onClick = { guide = true }) { Text(stringResource(R.string.care_consultation_guide)) }
    val close = { adding = false; selectedId = null; deleting = false }
    if (deleting && selected != null) {
        CareDeletePrompt(selected.title, { deleting = false }) { write({ store.deleteHealthTodo(selected) }, close) }
    } else if (adding || selected != null) {
        CareHealthForm(selected, close, { deleting = true }) { task ->
            write({ store.saveHealthTodo(selected, task, today) }, close)
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun CareHealthForm(task: CareHealthTodo?, close: () -> Unit, delete: () -> Unit, save: (CareHealthTodo) -> Unit) {
    var title by rememberSaveable { mutableStateOf(task?.title.orEmpty()) }
    var note by rememberSaveable { mutableStateOf(task?.notes.orEmpty()) }
    var date by rememberSaveable { mutableStateOf(task?.due) }
    var status by rememberSaveable { mutableStateOf(task?.status ?: CareHealthStatus.PENDING) }
    CareForm(
        R.string.care_health_todo, close, title.isNotBlank(),
        save = { save(CareHealthTodo(task?.id ?: 0L, title.trim(), date, note.careOptional(), status)) },
    ) {
        CareField(R.string.care_title_field, title, { title = it })
        CareDateField(R.string.care_date, date, { date = it })
        CareField(R.string.care_note, note, { note = it })
        CareHeading(R.string.care_status)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (option in CareHealthStatus.entries) {
                FilterChip(status == option, { status = option }, { Text(stringResource(option.label)) })
            }
        }
        if (task != null) TextButton(onClick = delete) { Text(stringResource(R.string.care_delete)) }
    }
}

private val CareHealthStatus.label: Int
    get() = when (this) {
        CareHealthStatus.PENDING -> R.string.care_health_pending
        CareHealthStatus.BOOKED -> R.string.care_health_booked
        CareHealthStatus.COMPLETED -> R.string.care_health_completed
        CareHealthStatus.DEFERRED -> R.string.care_health_deferred
        CareHealthStatus.DECLINED -> R.string.care_health_declined
    }
