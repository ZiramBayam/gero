package com.gero.personal

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import com.gero.personal.data.CareSnapshot
import com.gero.personal.data.CareStore
import com.gero.personal.data.MaintenanceAction
import com.gero.personal.data.MaintenanceTask
import com.gero.personal.data.cadence
import com.gero.personal.domain.MaintenanceCadence
import com.gero.personal.domain.MaintenanceRepeat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun MaintenanceScreen(data: CareSnapshot, today: LocalDate, store: CareStore, write: CareWrite) {
    var selectedId by rememberSaveable { mutableStateOf<Long?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var rescheduling by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val task = data.maintenance.firstOrNull { it.id == selectedId }
    BackHandler(task != null) { selectedId = null }
    if (task == null) {
        val overdue = data.maintenance.filter { it.nextDue?.let(LocalDate::parse)?.isBefore(today) == true }
        val due = data.maintenance.filter { it.nextDue == today.toString() }
        val upcoming = data.maintenance.filter { it.nextDue?.let(LocalDate::parse)?.isAfter(today) == true }
        val asNeeded = data.maintenance.filter { it.nextDue == null }
        for ((label, items) in listOf(R.string.care_overdue to overdue, R.string.care_due to due, R.string.care_upcoming to upcoming, R.string.care_as_needed to asNeeded)) {
            if (items.isEmpty()) continue
            CareHeading(label)
            for (item in items) {
                CareRow(item.title, item.nextDue?.careDate() ?: item.cadence().label(), highlighted = label == R.string.care_overdue) {
                    selectedId = item.id
                }
            }
        }
        if (data.maintenance.isEmpty()) Text(stringResource(R.string.care_maintenance_empty))
        CareAddButton(R.string.care_add_maintenance) { adding = true }
        if (data.history.isNotEmpty()) {
            CareHeading(R.string.care_history)
            for (event in data.history.take(15)) {
                Text(stringResource(R.string.care_history_entry, event.title, event.localDate.careDate()))
                Text(stringResource(event.action.label), style = MaterialTheme.typography.bodySmall)
            }
        }
    } else {
        TextButton(onClick = { selectedId = null }) { Text(stringResource(R.string.care_maintenance)) }
        Text(task.title, style = MaterialTheme.typography.headlineMedium)
        Surface(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(task.cadence().label(), style = MaterialTheme.typography.titleMedium)
                Text(task.nextDue?.careDate() ?: stringResource(R.string.care_no_date))
                if (task.nextDue?.let(LocalDate::parse)?.isBefore(today) == true) CareHeading(R.string.care_overdue)
                task.lastCompleted?.let { Text(stringResource(R.string.care_last_done, it.careDate())) }
            }
        }
        CareAddButton(R.string.care_mark_done) {
            write({ store.changeMaintenance(task, MaintenanceAction.DONE, today) }, { selectedId = null })
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { rescheduling = true }) { Text(stringResource(R.string.care_reschedule)) }
            if (task.nextDue?.let(LocalDate::parse)?.let { it <= today } == true) {
                TextButton(onClick = { write({ store.changeMaintenance(task, MaintenanceAction.SNOOZED, today) }, {}) }) {
                    Text(stringResource(R.string.care_snooze))
                }
            }
            if (task.nextDue != null) {
                TextButton(onClick = { write({ store.changeMaintenance(task, MaintenanceAction.SKIPPED, today) }, { selectedId = null }) }) {
                    Text(stringResource(R.string.care_skip))
                }
            }
            TextButton(onClick = { editing = true }) { Text(stringResource(R.string.care_edit)) }
            TextButton(onClick = { deleting = true }) { Text(stringResource(R.string.care_delete)) }
        }
        val history = data.history.filter { it.taskId == task.id }
        if (history.isNotEmpty()) CareHeading(R.string.care_history)
        for (event in history.take(15)) {
            Text(stringResource(R.string.care_history_entry, stringResource(event.action.label), event.localDate.careDate()))
        }
        if (rescheduling) {
            var date by rememberSaveable { mutableStateOf<String?>(null) }
            CareForm(
                R.string.care_reschedule,
                { rescheduling = false },
                date != null,
                save = { write({ store.changeMaintenance(task, MaintenanceAction.RESCHEDULED, today, date?.let(LocalDate::parse)) }, { rescheduling = false }) },
            ) { CareDateField(R.string.care_date, date, { date = it }, today) }
        }
        if (deleting) CareDeletePrompt(task.title, { deleting = false }) {
            write({ store.deleteMaintenance(task) }) { deleting = false; selectedId = null }
        }
    }
    if (adding || (editing && task != null)) {
        val original = if (editing) task else null
        MaintenanceForm(original, today, { adding = false; editing = false }) { draft ->
            write({ store.saveMaintenance(original, draft) }) { adding = false; editing = false }
        }
    }
}

private data class MaintenancePreset(val name: Int, val repeat: MaintenanceRepeat, val every: Int = 1)

private val maintenancePresets = listOf(
    MaintenancePreset(R.string.care_preset_bedding, MaintenanceRepeat.WEEKDAYS),
    MaintenancePreset(R.string.care_preset_comb, MaintenanceRepeat.WEEKDAYS),
    MaintenancePreset(R.string.care_preset_nails, MaintenanceRepeat.AS_NEEDED),
    MaintenancePreset(R.string.care_preset_haircut, MaintenanceRepeat.AS_NEEDED),
    MaintenancePreset(R.string.care_preset_stock, MaintenanceRepeat.MONTHLY),
    MaintenancePreset(R.string.care_preset_toothbrush, MaintenanceRepeat.MONTHS, 3),
    MaintenancePreset(R.string.care_preset_weight, MaintenanceRepeat.WEEKDAYS),
    MaintenancePreset(R.string.care_preset_photo, MaintenanceRepeat.MONTHLY),
    MaintenancePreset(R.string.care_preset_review, MaintenanceRepeat.WEEKDAYS),
)

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun MaintenanceForm(task: MaintenanceTask?, today: LocalDate, close: () -> Unit, save: (MaintenanceTask) -> Unit) {
    var title by rememberSaveable { mutableStateOf(task?.title.orEmpty()) }
    var repeat by rememberSaveable { mutableStateOf(task?.repeat ?: MaintenanceRepeat.WEEKDAYS) }
    var interval by rememberSaveable { mutableStateOf((task?.interval ?: 1).toString()) }
    var mask by rememberSaveable { mutableStateOf(task?.weekdayMask?.takeIf { it != 0 } ?: (1 shl DayOfWeek.SUNDAY.ordinal)) }
    var due by rememberSaveable { mutableStateOf(task?.nextDue) }
    var showPresets by rememberSaveable { mutableStateOf(false) }
    val weekdays = DayOfWeek.entries.filter { mask and (1 shl it.ordinal) != 0 }.toSet()
    val cadence = runCatching { MaintenanceCadence(repeat, interval.toIntOrNull() ?: 0, weekdays) }.getOrNull()
    CareForm(
        if (task == null) R.string.care_add_maintenance else R.string.care_edit,
        close,
        title.isNotBlank() && cadence != null,
        save = {
            val schedule = requireNotNull(cadence)
            val next = due ?: schedule.firstDue(today)?.toString()
            save(MaintenanceTask(id = task?.id ?: 0, title = title.trim(), repeat = repeat, interval = schedule.every, weekdayMask = mask, nextDue = next))
        },
    ) {
        if (task == null) TextButton(onClick = { showPresets = !showPresets }) { Text(stringResource(R.string.care_presets)) }
        if (showPresets) {
            maintenancePresets.forEach { preset ->
                val name = stringResource(preset.name)
                TextButton(onClick = { title = name; repeat = preset.repeat; interval = preset.every.toString(); due = null; showPresets = false }) {
                    Text(name)
                }
            }
        }
        CareField(R.string.care_title_field, title, { title = it })
        CareHeading(R.string.care_repeat)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MaintenanceRepeat.entries.forEach { option ->
                FilterChip(repeat == option, { repeat = option; due = null }, { Text(stringResource(option.label)) })
            }
        }
        when (repeat) {
            MaintenanceRepeat.WEEKDAYS -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (day in DayOfWeek.entries) {
                    val bit = 1 shl day.ordinal
                    FilterChip(mask and bit != 0, { mask = mask xor bit; due = null }, { Text(day.getDisplayName(TextStyle.SHORT, careLocale)) })
                }
            }
            MaintenanceRepeat.AS_NEEDED -> Unit
            else -> CareField(repeat.numberLabel, interval, { interval = it; due = null }, KeyboardType.Number)
        }
        CareDateField(R.string.care_date, due, { due = it }, today)
        val suggested = cadence?.firstDue(today)
        if (due == null && suggested != null) Text(stringResource(R.string.care_suggested_due, suggested.toString().careDate()))
    }
}

private val careLocale = Locale.forLanguageTag("id-ID")

@Composable
private fun MaintenanceCadence.label(): String = when (repeat) {
    MaintenanceRepeat.WEEKDAYS -> weekdays.joinToString { it.getDisplayName(TextStyle.FULL, careLocale) }
    MaintenanceRepeat.MONTHLY -> stringResource(R.string.care_repeat_monthly_label, every)
    MaintenanceRepeat.DAYS -> stringResource(R.string.care_repeat_days_label, every)
    MaintenanceRepeat.MONTHS -> stringResource(R.string.care_repeat_months_label, every)
    MaintenanceRepeat.AS_NEEDED -> stringResource(repeat.label)
}

private val MaintenanceRepeat.numberLabel: Int
    get() = when (this) {
        MaintenanceRepeat.MONTHLY -> R.string.care_monthly_day
        MaintenanceRepeat.MONTHS -> R.string.care_interval_months
        else -> R.string.care_interval_days
    }

private val MaintenanceRepeat.label: Int
    get() = when (this) {
        MaintenanceRepeat.WEEKDAYS -> R.string.care_weekdays
        MaintenanceRepeat.MONTHLY -> R.string.care_monthly
        MaintenanceRepeat.DAYS -> R.string.care_interval_days
        MaintenanceRepeat.MONTHS -> R.string.care_interval_months
        MaintenanceRepeat.AS_NEEDED -> R.string.care_as_needed
    }

private val MaintenanceAction.label: Int
    get() = when (this) {
        MaintenanceAction.DONE -> R.string.care_done
        MaintenanceAction.SKIPPED -> R.string.care_skipped
        MaintenanceAction.SNOOZED -> R.string.care_snoozed
        MaintenanceAction.RESCHEDULED -> R.string.care_rescheduled
    }
