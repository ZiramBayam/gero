package com.gero.personal

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gero.personal.data.OneTimeReminder
import com.gero.personal.data.ReminderPreferences
import com.gero.personal.domain.clockMinutes
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

private val reminderClock = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
private const val newReminder = "new"

@Composable
internal fun RemindersScreen(
    reminders: List<OneTimeReminder>,
    now: LocalDateTime,
    preferences: ReminderPreferences,
    initialId: String?,
    openEditor: Boolean,
    back: () -> Unit,
    save: (OneTimeReminder, () -> Unit) -> Unit,
    finish: (OneTimeReminder, Boolean) -> Unit,
    snooze: (OneTimeReminder, Int) -> Unit,
) {
    var editing by rememberSaveable(initialId, openEditor) { mutableStateOf(initialId.takeIf { openEditor }) }
    var sessionId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmingCancel by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = reminders.firstOrNull { it.id == editing && it.status == "PENDING" }
    val editingActive = editing == newReminder || selected != null
    BackHandler(enabled = editingActive) { editing = null }
    if (editingActive) {
        key(editing) {
            ReminderEditor(selected, now, preferences, { editing = null }) { entry ->
                val id = selected?.id ?: sessionId ?: UUID.randomUUID().toString().also { sessionId = it }
                save(entry.copy(id = id)) { editing = null; sessionId = null }
            }
        }
        return
    }
    TextButton(onClick = back) { Text(stringResource(R.string.back)) }
    Text(stringResource(R.string.reminder_title), style = MaterialTheme.typography.headlineMedium)
    Button(onClick = { editing = newReminder; sessionId = null }) { Text(stringResource(R.string.reminder_add)) }
    if (reminders.isEmpty()) Text(stringResource(R.string.reminder_empty))
    val visible = if (initialId == null) reminders else reminders.filter { it.id == initialId }
    for (reminder in visible) {
        Surface(shape = MaterialTheme.shapes.medium) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(reminder.title, style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.reminder_due, reminder.date, reminder.minute.reminderTimeText()))
                if (reminder.note.isNotBlank()) Text(reminder.note)
                val status = when {
                    reminder.status == "DONE" -> R.string.routine_done
                    reminder.status == "CANCELLED" -> R.string.reminder_cancelled
                    reminder.localTime() <= now -> R.string.reminder_due_now
                    else -> R.string.routine_pending
                }
                Text(stringResource(status), color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (reminder.status == "PENDING") {
                    Row {
                        TextButton(onClick = { finish(reminder, true) }) { Text(stringResource(R.string.mark_done)) }
                        TextButton(onClick = { snooze(reminder, preferences.snoozeMinutes) }) { Text(stringResource(R.string.reminder_snooze)) }
                    }
                    Row {
                        TextButton(onClick = { editing = reminder.id }) { Text(stringResource(R.string.reminder_reschedule)) }
                        TextButton(onClick = { confirmingCancel = reminder.id }) { Text(stringResource(R.string.reminder_cancel)) }
                    }
                }
            }
        }
    }
    val cancelTarget = reminders.firstOrNull { it.id == confirmingCancel }
    if (cancelTarget != null) {
        AlertDialog(
            onDismissRequest = { confirmingCancel = null },
            title = { Text(stringResource(R.string.reminder_confirm_cancel)) },
            confirmButton = {
                TextButton(onClick = { finish(cancelTarget, false); confirmingCancel = null }) {
                    Text(stringResource(R.string.reminder_cancel))
                }
            },
            dismissButton = { TextButton(onClick = { confirmingCancel = null }) { Text(stringResource(R.string.back)) } },
        )
    }
}

@Composable
private fun ReminderEditor(
    initial: OneTimeReminder?,
    now: LocalDateTime,
    preferences: ReminderPreferences,
    back: () -> Unit,
    save: (OneTimeReminder) -> Unit,
) {
    val defaultTime = now.plusMinutes(15)
    var title by rememberSaveable { mutableStateOf(initial?.title.orEmpty()) }
    var note by rememberSaveable { mutableStateOf(initial?.note.orEmpty()) }
    var date by rememberSaveable { mutableStateOf(initial?.date ?: defaultTime.toLocalDate().toString()) }
    var time by rememberSaveable { mutableStateOf(initial?.minute?.reminderTimeText() ?: defaultTime.format(reminderClock)) }
    var notify by rememberSaveable { mutableStateOf(initial?.notify ?: true) }
    var overrideQuiet by rememberSaveable { mutableStateOf(initial?.allowQuietHours ?: false) }
    var confirmation by rememberSaveable { mutableStateOf(false) }
    var attempted by rememberSaveable { mutableStateOf(false) }
    val parsedDate = runCatching { LocalDate.parse(date.trim()) }.getOrNull()?.takeIf { it.year in 1900..9999 }
    val parsedTime = clockMinutes(time)
    val isQuiet = parsedTime?.let(preferences.quietHours()::contains) == true
    val valid = title.isNotBlank() && parsedTime != null && parsedDate != null
    TextButton(onClick = back) { Text(stringResource(R.string.back)) }
    Text(stringResource(if (initial == null) R.string.reminder_add else R.string.reminder_reschedule), style = MaterialTheme.typography.headlineMedium)
    OutlinedTextField(title, { if (it.length <= 100) title = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.reminder_name)) })
    OutlinedTextField(note, { if (it.length <= 500) note = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.check_in_note)) })
    OutlinedTextField(date, { date = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.habit_record_date)) })
    OutlinedTextField(time, { time = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.reminder_time)) })
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Switch(notify, { notify = it })
        Text(stringResource(R.string.reminder_notify))
    }
    if (notify) Text(stringResource(R.string.reminder_approximate), style = MaterialTheme.typography.bodySmall)
    if (notify && isQuiet) {
        Text(stringResource(R.string.reminder_quiet_hint))
        TextButton(onClick = {
            if (overrideQuiet) overrideQuiet = false else confirmation = true
        }) {
            Text(stringResource(if (overrideQuiet) R.string.reminder_respect_quiet else R.string.reminder_override_quiet))
        }
    }
    if (confirmation) {
        AlertDialog(
            onDismissRequest = { confirmation = false },
            title = { Text(stringResource(R.string.reminder_override_quiet)) },
            text = { Text(stringResource(R.string.reminder_override_detail)) },
            confirmButton = { TextButton(onClick = { overrideQuiet = true; confirmation = false }) { Text(stringResource(R.string.habit_save)) } },
            dismissButton = { TextButton(onClick = { confirmation = false }) { Text(stringResource(R.string.back)) } },
        )
    }
    if (attempted && !valid) Text(stringResource(R.string.reminder_invalid), color = MaterialTheme.colorScheme.error)
    Button(onClick = {
        attempted = true
        if (valid && parsedDate != null && parsedTime != null) {
            save(
                OneTimeReminder(
                    id = initial?.id.orEmpty(), title = title, note = note, date = parsedDate.toString(),
                    minute = parsedTime, notify = notify, allowQuietHours = notify && isQuiet && overrideQuiet,
                    revision = initial?.revision ?: 0L,
                ),
            )
        }
    }) { Text(stringResource(R.string.habit_save)) }
}

private fun Int.reminderTimeText(): String = LocalTime.of(this / 60, this % 60).format(reminderClock)
