package com.gero.personal

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.gero.personal.data.CareProduct
import com.gero.personal.data.CareStore
import com.gero.personal.domain.CareProductRole
import com.gero.personal.domain.CareProductStatus
import com.gero.personal.domain.CareRoutine
import java.time.LocalDate

private enum class InventoryFilter(val label: Int) {
    ALL(R.string.care_filter_all), ACTIVE(R.string.care_filter_active), PAUSED(R.string.care_paused),
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun InventoryScreen(products: List<CareProduct>, today: LocalDate, store: CareStore, write: CareWrite) {
    var filter by rememberSaveable { mutableStateOf(InventoryFilter.ALL) }
    var selectedId by rememberSaveable { mutableStateOf<Long?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var cartPrompt by rememberSaveable { mutableStateOf(false) }
    var guide by rememberSaveable { mutableStateOf<String?>(null) }
    val product = products.find { it.id == selectedId }
    BackHandler(guide != null || selectedId != null) {
        if (guide != null) guide = null else selectedId = null
    }
    if (guide != null) {
        TextButton(onClick = { guide = null }) { Text(stringResource(R.string.back)) }
        CareArticleById(guide.orEmpty())
        return
    }
    if (product == null) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (entry in InventoryFilter.entries) {
                FilterChip(filter == entry, { filter = entry }, { Text(stringResource(entry.label)) })
            }
        }
        CareHeading(R.string.care_products)
        val filtered = when (filter) {
            InventoryFilter.ALL -> products
            InventoryFilter.ACTIVE -> products.filter { it.status.active }
            InventoryFilter.PAUSED -> products.filter { it.status == CareProductStatus.PAUSED }
        }
        if (filtered.isEmpty()) Text(stringResource(R.string.care_products_empty))
        for (item in filtered) {
            CareRow(item.name, stringResource(item.status.label)) { selectedId = item.id }
        }
        CareAddButton(R.string.care_add_product) { adding = true }
    } else {
        TextButton(onClick = { selectedId = null }) { Text(stringResource(R.string.care_products)) }
        Text(product.name, style = MaterialTheme.typography.headlineMedium)
        if (product.status == CareProductStatus.PAUSED) {
            CareHeading(R.string.care_paused_title)
            Text(stringResource(R.string.care_paused_description))
        }
        InventoryDetails(product)
        if (product.status == CareProductStatus.PAUSED) {
            CareAddButton(R.string.care_resume_product) { write({ store.resumeProduct(product) }, {}) }
        } else if (product.status != CareProductStatus.DISCONTINUED) {
            TextButton(onClick = { write({ store.pauseProduct(product) }, {}) }) { Text(stringResource(R.string.care_pause_product)) }
        }
        val linked = CareRoutine.entries.firstOrNull { product.routineMask and it.mask != 0 }
        if (linked != null) TextButton(onClick = { guide = linked.articleId }) { Text(stringResource(R.string.care_read_guide)) }
        if (product.status.needsRestock) TextButton(onClick = { cartPrompt = true }) { Text(stringResource(R.string.care_add_from_stock)) }
        TextButton(onClick = { editing = true }) { Text(stringResource(R.string.care_edit_product)) }
        if (cartPrompt) InventoryCartPrompt(product, { cartPrompt = false }) {
            write({ store.addFromInventory(product) }) { cartPrompt = false }
        }
    }
    if (adding || editing && product != null) {
        val original = if (editing) product else null
        InventoryForm(original, today, { adding = false; editing = false }) { draft ->
            write({ store.saveProduct(original, draft) }) { adding = false; editing = false }
        }
    }
}

@Composable
internal fun InventoryDetails(product: CareProduct) {
    val quantity = product.quantity
    val usage = product.weeklyUsage
    CareHeading(R.string.care_details)
    Text(stringResource(product.role.label))
    product.variant?.let { Text(it) }
    Text(stringResource(product.status.label))
    if (quantity != null) Text(listOfNotNull(quantity.toString(), product.unit).joinToString(" "))
    if (quantity != null && usage != null && quantity > 0 && product.status.active) {
        val weeks = (quantity / usage).toInt()
        Text(if (weeks == 0) stringResource(R.string.care_estimated_less) else stringResource(R.string.care_estimated_weeks, weeks))
    }
    for (routine in CareRoutine.entries) {
        if (product.routineMask and routine.mask != 0) Text(stringResource(routine.label))
    }
    product.opened?.let { Text(stringResource(R.string.care_opened_value, it.careDate())) }
    product.expiry?.let { Text(stringResource(R.string.care_expiry_value, it.careDate())) }
    product.paoMonths?.let { Text(stringResource(R.string.care_pao_value, it)) }
    product.price?.let { Text(stringResource(R.string.care_price_value, it)) }
    product.retailer?.let { Text(it) }
    product.notes?.let { Text(it) }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun InventoryForm(product: CareProduct?, today: LocalDate, close: () -> Unit, save: (CareProduct) -> Unit) {
    var name by rememberSaveable { mutableStateOf(product?.name.orEmpty()) }
    var role by rememberSaveable { mutableStateOf(product?.role ?: CareProductRole.OTHER) }
    var status by rememberSaveable { mutableStateOf(product?.status ?: CareProductStatus.IN_USE) }
    var mask by rememberSaveable { mutableStateOf(product?.routineMask ?: 0) }
    var note by rememberSaveable { mutableStateOf(product?.notes.orEmpty()) }
    var variant by rememberSaveable { mutableStateOf(product?.variant.orEmpty()) }
    var quantity by rememberSaveable { mutableStateOf(product?.quantity?.toString().orEmpty()) }
    var unit by rememberSaveable { mutableStateOf(product?.unit.orEmpty()) }
    var weeklyUse by rememberSaveable { mutableStateOf(product?.weeklyUsage?.toString().orEmpty()) }
    var opened by rememberSaveable { mutableStateOf(product?.opened) }
    var expiry by rememberSaveable { mutableStateOf(product?.expiry) }
    var pao by rememberSaveable { mutableStateOf(product?.paoMonths?.toString().orEmpty()) }
    var price by rememberSaveable { mutableStateOf(product?.price?.toString().orEmpty()) }
    var retailer by rememberSaveable { mutableStateOf(product?.retailer.orEmpty()) }
    var stockDetails by rememberSaveable { mutableStateOf(false) }
    val amount = quantity.careDecimal()?.takeIf { it >= 0 }
    val use = weeklyUse.careDecimal()?.takeIf { it > 0 }
    val months = pao.toIntOrNull()?.takeIf { it in 1..120 }
    val cost = price.toLongOrNull()?.takeIf { it >= 0 }
    val valid = name.isNotBlank() && (quantity.isBlank() || amount != null) && (weeklyUse.isBlank() || use != null) &&
        (pao.isBlank() || months != null) && (price.isBlank() || cost != null) &&
        (opened == null || opened.orEmpty() <= today.toString())
    CareForm(
        if (product == null) R.string.care_add_product else R.string.care_edit_product,
        close,
        valid,
        save = {
            save(CareProduct(
                id = product?.id ?: 0, name = name.trim(), role = role, status = status, routineMask = mask,
                variant = variant.careOptional(), quantity = amount, unit = unit.careOptional(), weeklyUsage = use,
                opened = opened, expiry = expiry, paoMonths = months, price = cost, retailer = retailer.careOptional(), notes = note.careOptional(),
            ))
        },
    ) {
        CareField(R.string.care_name, name, { name = it })
        CareHeading(R.string.care_category)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (option in CareProductRole.entries) {
                FilterChip(role == option, { role = option }, { Text(stringResource(option.label)) })
            }
        }
        CareHeading(R.string.care_status)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (option in CareProductStatus.entries) {
                FilterChip(status == option, { status = option }, { Text(stringResource(option.label)) })
            }
        }
        CareHeading(R.string.care_linked_routine)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (option in CareRoutine.entries) {
                FilterChip(mask and option.mask != 0, { mask = mask xor option.mask }, { Text(stringResource(option.label)) })
            }
        }
        CareField(R.string.care_note, note, { note = it })
        TextButton(onClick = { stockDetails = !stockDetails }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.care_stock)) }
        if (stockDetails) {
            CareField(R.string.care_variant, variant, { variant = it })
            CareField(R.string.care_quantity, quantity, { quantity = it }, KeyboardType.Decimal)
            CareField(R.string.care_unit, unit, { unit = it })
            CareField(R.string.care_weekly_use, weeklyUse, { weeklyUse = it }, KeyboardType.Decimal)
            CareDateField(R.string.care_opened_date, opened, { opened = it })
            CareDateField(R.string.care_expiry_date, expiry, { expiry = it })
            CareField(R.string.care_pao, pao, { pao = it }, KeyboardType.Number)
            CareField(R.string.care_price, price, { price = it }, KeyboardType.Number)
            CareField(R.string.care_retailer, retailer, { retailer = it })
        }
    }
}

@Composable
internal fun InventoryCartPrompt(product: CareProduct, close: () -> Unit, add: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.care_add_stock_item, product.name)) },
        confirmButton = { TextButton(onClick = add) { Text(stringResource(R.string.care_add_shopping)) } },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.care_cancel)) } },
    )
}

private fun String.careDecimal() = trim().replace(',', '.').toDoubleOrNull()?.takeIf(Double::isFinite)
internal fun String.careOptional() = trim().takeIf(String::isNotEmpty)

internal val CareProductStatus.label: Int
    get() = when (this) {
        CareProductStatus.IN_USE -> R.string.care_in_use
        CareProductStatus.UNOPENED -> R.string.care_unopened
        CareProductStatus.LOW -> R.string.care_low
        CareProductStatus.EMPTY -> R.string.care_empty
        CareProductStatus.PAUSED -> R.string.care_paused
        CareProductStatus.DISCONTINUED -> R.string.care_discontinued
    }

internal val CareRoutine.label: Int
    get() = when (this) {
        CareRoutine.MORNING -> R.string.care_morning
        CareRoutine.EVENING -> R.string.care_evening
        CareRoutine.ORAL -> R.string.care_oral
    }

private val CareProductRole.label: Int
    get() = when (this) {
        CareProductRole.CLEANSER -> R.string.care_cleanser
        CareProductRole.MOISTURIZER -> R.string.care_moisturizer
        CareProductRole.SUNSCREEN -> R.string.care_sunscreen
        CareProductRole.TOOTHPASTE -> R.string.care_toothpaste
        CareProductRole.OTHER -> R.string.care_other_product
    }
