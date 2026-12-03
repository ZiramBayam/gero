package com.gero.personal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import com.gero.personal.domain.CheckIn
import com.gero.personal.domain.Comfort
import com.gero.personal.domain.DayMode
import com.gero.personal.domain.clockMinutes
import com.gero.personal.domain.overnightMinutes
import com.gero.personal.domain.suggestMode
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val checkInClock = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

@Composable
internal fun CheckInScreen(initial: CheckIn?, fromToday: Boolean, onDismiss: () -> Unit, onSave: (CheckIn) -> Unit) {
    var start by rememberSaveable { mutableStateOf(initial?.sleepStart.clockText()) }
    var end by rememberSaveable { mutableStateOf(initial?.sleepEnd.clockText()) }
    var minutes by rememberSaveable {
        mutableStateOf(initial?.takeIf { it.sleepStart == null }?.sleepMinutes?.toString().orEmpty())
    }
    var useDuration by rememberSaveable { mutableStateOf(initial?.sleepStart == null) }
    var comfort by rememberSaveable { mutableStateOf(initial?.comfort) }
    var availability by rememberSaveable { mutableStateOf(initial?.availability ?: DayMode.NORMAL) }
    var pickedMode by rememberSaveable { mutableStateOf(initial?.mode) }
    var discomfort by rememberSaveable { mutableStateOf(initial?.discomfort ?: false) }
    var note by rememberSaveable { mutableStateOf(initial?.note.orEmpty()) }
    var submitted by rememberSaveable { mutableStateOf(false) }

    val startMinute = if (useDuration) null else clockMinutes(start)
    val endMinute = if (useDuration) null else clockMinutes(end)
    val sleep = if (useDuration) {
        minutes.toIntOrNull()?.takeIf { it in 1..1439 }
    } else if (startMinute != null && endMinute != null) {
        overnightMinutes(startMinute, endMinute)
    } else {
        null
    }
    val hasSleepInput = if (useDuration) minutes.isNotBlank() else start.isNotBlank() || end.isNotBlank()
    val invalidSleep = hasSleepInput && sleep == null
    val suggested = suggestMode(sleep, comfort, availability, discomfort)
    val mode = pickedMode ?: suggested ?: DayMode.NORMAL

    Text(stringResource(R.string.check_in_title), style = MaterialTheme.typography.headlineMedium)
    Text(stringResource(R.string.check_in_intro), color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (!fromToday) {
        TextButton(onClick = onDismiss) { Text(stringResource(R.string.check_in_skip)) }
    }
    Text(stringResource(R.string.check_in_sleep), style = MaterialTheme.typography.titleMedium)
    TextButton(onClick = { useDuration = !useDuration }) {
        Text(stringResource(if (useDuration) R.string.check_in_use_times else R.string.check_in_use_duration))
    }
    if (useDuration) {
        SleepField(minutes, { minutes = it }, R.string.check_in_minutes, submitted && invalidSleep, KeyboardType.Number)
    } else {
        ClockField(start, { start = it }, R.string.check_in_sleep_start, submitted && start.isNotBlank() && startMinute == null)
        ClockField(end, { end = it }, R.string.check_in_sleep_end, submitted && end.isNotBlank() && endMinute == null)
    }
    if (submitted && invalidSleep) Text(stringResource(R.string.check_in_invalid_sleep), color = MaterialTheme.colorScheme.error)

    Text(stringResource(R.string.check_in_comfort), style = MaterialTheme.typography.titleMedium)
    Column {
        Comfort.entries.forEach { option ->
            FilterChip(
                selected = comfort == option,
                onClick = { comfort = if (comfort == option) null else option },
                label = {
                    Text(stringResource(when (option) {
                        Comfort.GOOD -> R.string.comfort_good
                        Comfort.OKAY -> R.string.comfort_okay
                        Comfort.LOW -> R.string.comfort_low
                    }))
                },
            )
        }
    }
    Text(stringResource(R.string.check_in_availability), style = MaterialTheme.typography.titleMedium)
    ModeChips(availability) {
        availability = it
        pickedMode = null
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(discomfort, onCheckedChange = { discomfort = it })
        Text(stringResource(R.string.check_in_discomfort))
    }
    OutlinedTextField(
        value = note,
        onValueChange = { if (it.length <= 500) note = it },
        label = { Text(stringResource(R.string.check_in_note)) },
        maxLines = 3,
        modifier = Modifier.fillMaxWidth(),
    )

    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val suggestion = if (suggested == null) stringResource(R.string.check_in_no_suggestion)
                else stringResource(R.string.check_in_suggested, stringResource(suggested.label))
            Text(suggestion, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(when (mode) {
                DayMode.NORMAL -> R.string.mode_normal_detail
                DayMode.BUSY -> R.string.mode_busy_detail
                DayMode.RECOVERY -> R.string.mode_recovery_detail
            }))
            ModeChips(mode) { pickedMode = it }
            if (discomfort && mode != DayMode.RECOVERY) {
                Text(stringResource(R.string.check_in_override_note), color = MaterialTheme.colorScheme.primary)
            }
        }
    }
    Button(
        onClick = {
            submitted = true
            if (!invalidSleep) {
                onSave(CheckIn(startMinute, endMinute, sleep, comfort, availability, mode, discomfort, note.trim()))
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.check_in_save)) }
    if (fromToday) {
        TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.back)) }
    }
}

@Composable
private fun ModeChips(selected: DayMode, select: (DayMode) -> Unit) {
    Column {
        DayMode.entries.forEach { mode ->
            FilterChip(
                selected = selected == mode,
                onClick = { select(mode) },
                label = { Text(stringResource(mode.label)) },
            )
        }
    }
}

@Composable
private fun SleepField(
    value: String,
    onChange: (String) -> Unit,
    label: Int,
    invalid: Boolean,
    keyboard: KeyboardType = KeyboardType.Ascii,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        isError = invalid,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        modifier = Modifier.fillMaxWidth(),
    )
}

private fun Int?.clockText(): String =
    this?.let { LocalTime.of(it / 60, it % 60).format(checkInClock) }.orEmpty()

internal val DayMode.label: Int
    get() = when (this) {
        DayMode.NORMAL -> R.string.mode_normal
        DayMode.BUSY -> R.string.mode_busy
        DayMode.RECOVERY -> R.string.mode_recovery
    }
