package com.gero.personal

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.gero.personal.data.CareStore
import com.gero.personal.data.CareSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class CareDestination(val title: Int) {
    HOME(R.string.care_title),
    LIBRARY(R.string.care_library),
    MAINTENANCE(R.string.care_maintenance),
    INVENTORY(R.string.care_inventory),
    SHOPPING(R.string.care_shopping),
    HEALTH(R.string.care_health_todo),
}

internal typealias CareWrite = (suspend () -> Unit, () -> Unit) -> Unit

@Composable
internal fun CareScreen(
    today: LocalDate,
    store: CareStore,
    openHabits: () -> Unit,
    openReminders: () -> Unit,
) {
    var destination by rememberSaveable { mutableStateOf(CareDestination.HOME) }
    var retry by remember { mutableIntStateOf(0) }
    val result by produceState<Result<CareSnapshot>?>(null, store, retry) {
        try {
            store.snapshot.collect { value = Result.success(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            value = Result.failure(e)
        }
    }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val write: CareWrite = { action, finished ->
        if (!saving) {
            saving = true
            error = false
            scope.launch {
                try {
                    action()
                    finished()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    error = true
                } finally {
                    saving = false
                }
            }
        }
    }
    val goHome = { destination = CareDestination.HOME }
    BackHandler(destination != CareDestination.HOME, onBack = goHome)
    if (destination != CareDestination.HOME) TextButton(onClick = goHome) { Text(stringResource(R.string.back)) }
    Text(stringResource(destination.title), style = MaterialTheme.typography.displaySmall)
    if (error) {
        AlertDialog(
            onDismissRequest = { error = false },
            title = { Text(stringResource(R.string.data_error)) },
            confirmButton = { TextButton(onClick = { error = false }) { Text(stringResource(android.R.string.ok)) } },
        )
    }
    val data = result?.getOrNull()
    if (data == null) {
        if (result?.isFailure == true) {
            Text(stringResource(R.string.data_error), color = MaterialTheme.colorScheme.error)
            OutlinedButton(onClick = { retry++ }) { Text(stringResource(R.string.try_again)) }
        } else {
            CircularProgressIndicator()
        }
        return
    }
    when (destination) {
        CareDestination.HOME -> CareHome(data, today) { destination = it }
        CareDestination.LIBRARY -> CareLibrary(data.products, openHabits, openReminders)
        CareDestination.MAINTENANCE -> MaintenanceScreen(data, today, store, write)
        CareDestination.INVENTORY -> InventoryScreen(data.products, today, store, write)
        CareDestination.SHOPPING -> CareShoppingScreen(data, today, store, write)
        CareDestination.HEALTH -> CareHealthScreen(data.healthTodos, today, store, write)
    }
}

@Composable
private fun CareHome(data: CareSnapshot, today: LocalDate, navigate: (CareDestination) -> Unit) {
    val due = data.maintenance.count { it.nextDue?.let(LocalDate::parse)?.let { date -> date <= today } == true }
    CareRow(
        title = if (due == 0) stringResource(R.string.care_no_due) else stringResource(R.string.care_due_summary, due),
        detail = stringResource(R.string.care_due_action),
        highlighted = true,
    ) { navigate(CareDestination.MAINTENANCE) }
    CareHeading(R.string.care_your_care)
    CareRow(stringResource(R.string.care_library), stringResource(R.string.care_library_description)) { navigate(CareDestination.LIBRARY) }
    CareRow(stringResource(R.string.care_maintenance), stringResource(R.string.care_maintenance_description)) { navigate(CareDestination.MAINTENANCE) }
    CareRow(stringResource(R.string.care_inventory), stringResource(R.string.care_inventory_description)) { navigate(CareDestination.INVENTORY) }
    CareRow(stringResource(R.string.care_shopping)) { navigate(CareDestination.SHOPPING) }
    CareRow(stringResource(R.string.care_health_todo)) { navigate(CareDestination.HEALTH) }
}

@Composable
internal fun CareHeading(id: Int) {
    Text(stringResource(id), style = MaterialTheme.typography.titleMedium)
}

@Composable
internal fun CareRow(title: String, detail: String? = null, highlighted: Boolean = false, open: () -> Unit) {
    Surface(
        onClick = open,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        color = if (highlighted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        contentColor = if (highlighted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        shape = MaterialTheme.shapes.large,
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
            Text("›")
        }
    }
}

@Composable
internal fun CareAddButton(label: Int, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth()) { Text(stringResource(label)) }
}

@Composable
internal fun CareForm(
    title: Int,
    close: () -> Unit,
    valid: Boolean = true,
    confirmLabel: Int = R.string.care_save,
    save: () -> Unit,
    fields: @Composable () -> Unit,
) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(title)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) { fields() }
        },
        confirmButton = { TextButton(onClick = save, enabled = valid) { Text(stringResource(confirmLabel)) } },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.care_cancel)) } },
    )
}

@Composable
internal fun CareDeletePrompt(name: String, close: () -> Unit, delete: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.care_remove_confirm, name)) },
        confirmButton = { TextButton(onClick = delete) { Text(stringResource(R.string.care_delete)) } },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.care_cancel)) } },
    )
}

@Composable
internal fun CareField(label: Int, value: String, update: (String) -> Unit, keyboard: KeyboardType = KeyboardType.Text) {
    OutlinedTextField(
        value,
        update,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) },
        singleLine = label != R.string.care_note,
        minLines = if (label == R.string.care_note) 2 else 1,
        maxLines = if (label == R.string.care_note) 4 else 1,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
    )
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun CareDateField(label: Int, date: String?, update: (String?) -> Unit, minimum: LocalDate? = null) {
    var open by rememberSaveable { mutableStateOf(false) }
    Text(stringResource(label), style = MaterialTheme.typography.labelLarge)
    OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
        Text(date?.careDate() ?: stringResource(R.string.care_choose_date))
    }
    if (date != null) TextButton(onClick = { update(null) }) { Text(stringResource(R.string.care_clear_date)) }
    if (open) {
        val state = rememberDatePickerState(initialSelectedDateMillis = date?.let(LocalDate::parse)?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli())
        val selected = state.selectedDateMillis?.let { Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC).toLocalDate() }
        val valid = selected != null && (minimum == null || selected >= minimum)
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = { update(selected.toString()); open = false }, enabled = valid) {
                    Text(stringResource(android.R.string.ok))
                }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.care_cancel)) } },
        ) {
            if (minimum != null && selected != null && !valid) {
                Text(stringResource(R.string.care_min_date, minimum.toString().careDate()), Modifier.padding(horizontal = 20.dp))
            }
            DatePicker(state = state)
        }
    }
}

private val careDateFormat = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.forLanguageTag("id-ID"))

internal fun String.careDate(): String = LocalDate.parse(this).format(careDateFormat)
