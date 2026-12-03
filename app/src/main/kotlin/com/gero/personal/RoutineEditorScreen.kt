package com.gero.personal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gero.personal.data.RoutineInstance
import com.gero.personal.data.RoutineTemplate
import com.gero.personal.data.TodayPlan
import com.gero.personal.domain.clockMinutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale

@Composable
internal fun EditDayScreen(plan: TodayPlan, back: () -> Unit, save: (Set<String>, String?) -> Unit) {
    val initial = plan.items.fold(0) { mask, task ->
        if (task.routineKey in plan.requirements) mask or (1 shl task.position) else mask
    }
    var mask by rememberSaveable(plan.date) { mutableIntStateOf(initial) }
    var pause by rememberSaveable(plan.date) { mutableStateOf(plan.protection == "PROTECTED") }
    TextButton(onClick = back) { Text(stringResource(R.string.back)) }
    Text(stringResource(R.string.edit_day), style = MaterialTheme.typography.headlineMedium)
    Text(stringResource(R.string.edit_day_intro))
    RoutineCheck(stringResource(R.string.edit_day_pause), pause) { pause = it }
    if (!pause) {
        for (task in plan.items) {
            val bit = 1 shl task.position
            RoutineCheck(task.title, mask and bit != 0) { mask = mask xor bit }
        }
    }
    if (pause || mask == 0) {
        Text(stringResource(if (pause) R.string.edit_day_pause_help else R.string.edit_day_neutral_help))
    }
    Button(onClick = {
        val keys = plan.items.filter { mask and (1 shl it.position) != 0 }.map { it.routineKey }.toSet()
        save(keys, if (pause) "PROTECTED" else if (keys.isEmpty()) "NEUTRAL" else null)
    }) { Text(stringResource(R.string.habit_save)) }
}

@Composable
internal fun RoutineTemplateScreen(
    date: LocalDate,
    load: suspend (LocalDate) -> List<RoutineTemplate>,
    onBack: () -> Unit,
    onSave: (RoutineTemplate, () -> Unit) -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var revision by rememberSaveable { mutableIntStateOf(0) }
    val result by produceState<Result<List<RoutineTemplate>>?>(null, date, revision) {
        value = routineResult { load(date.plusDays(1)) }
    }
    val template = result?.getOrNull()?.firstOrNull { it.key == selected }
    TextButton(onClick = { if (selected == null) onBack() else selected = null }) {
        Text(stringResource(R.string.back))
    }
    if (template == null) {
        Text(stringResource(R.string.routine_templates), style = MaterialTheme.typography.headlineMedium)
        Text(stringResource(R.string.routine_templates_apply_tomorrow))
        when {
            result == null -> CircularProgressIndicator()
            result?.isFailure == true -> TextButton(onClick = { revision++ }) { Text(stringResource(R.string.try_again)) }
            else -> result?.getOrNull().orEmpty().forEach {
                TextButton(onClick = { selected = it.key }) {
                    Text(if (it.enabled) it.title else stringResource(R.string.routine_archived_format, it.title))
                }
            }
        }
    } else key(template.key) {
        var title by rememberSaveable { mutableStateOf(template.title) }
        var guide by rememberSaveable { mutableStateOf(template.guide) }
        var required by rememberSaveable { mutableStateOf(template.required) }
        var enabled by rememberSaveable { mutableStateOf(template.enabled) }
        var weekdays by rememberSaveable { mutableIntStateOf(template.weekdays) }
        var time by rememberSaveable { mutableStateOf(template.scheduledMinute.routineClock()) }
        val minutes = clockMinutes(time)
        Text(template.title, style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(title, { if (it.length <= 100) title = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.habit_name)) })
        OutlinedTextField(guide, { if (it.length <= 4000) guide = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.guide)) })
        RoutineCheck(stringResource(R.string.routine_template_active), enabled) { enabled = it }
        RoutineCheck(stringResource(R.string.required_routines), required) { required = it }
        for (day in DayOfWeek.entries) {
            val bit = 1 shl (day.value - 1)
            RoutineCheck(day.getDisplayName(TextStyle.FULL, Locale.forLanguageTag("id-ID")), weekdays and bit != 0) {
                weekdays = weekdays xor bit
            }
        }
        OutlinedTextField(
            time, { time = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.habit_remind)) },
            isError = time.isNotBlank() && minutes == null,
        )
        Button(
            enabled = title.isNotBlank() && weekdays != 0 && (time.isBlank() || minutes != null),
            onClick = {
                onSave(
                    template.copy(
                        title = title.trim(), guide = guide.trim(), enabled = enabled, required = required,
                        weekdays = weekdays, scheduledMinute = minutes,
                    ),
                ) {
                    selected = null
                    revision++
                }
            },
        ) { Text(stringResource(R.string.habit_save)) }
    }
}

@Composable
internal fun RoutineHistoryScreen(
    date: LocalDate,
    load: suspend (LocalDate) -> List<RoutineInstance>,
    correct: suspend (LocalDate, String, Boolean) -> Unit,
    onBack: () -> Unit,
) {
    var revision by rememberSaveable { mutableIntStateOf(0) }
    var saving by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val result by produceState<Result<List<RoutineInstance>>?>(null, date, revision) {
        value = routineResult { load(date) }
    }
    TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
    Text(stringResource(R.string.routine_correct_day, date.toString()), style = MaterialTheme.typography.headlineMedium)
    Text(stringResource(R.string.routine_correct_intro))
    if (error || result?.isFailure == true) Text(stringResource(R.string.save_error), color = MaterialTheme.colorScheme.error)
    val tasks = result?.getOrNull()
    if (result == null) CircularProgressIndicator()
    for (task in tasks.orEmpty()) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(task.title, Modifier.weight(1f))
            if (task.editedAtMillis != null) Text(stringResource(R.string.habit_edited), style = MaterialTheme.typography.labelSmall)
            FilterChip(
                selected = task.status == "DONE",
                enabled = !saving,
                onClick = {
                    saving = true
                    scope.launch {
                        try {
                            error = routineResult { correct(date, task.routineKey, task.status != "DONE") }.isFailure
                            if (!error) revision++
                        } finally {
                            saving = false
                        }
                    }
                },
                label = { Text(stringResource(if (task.status == "DONE") R.string.routine_done else R.string.routine_pending)) },
            )
        }
    }
}

@Composable
internal fun RoutineRescheduleDialog(task: RoutineInstance, cancel: () -> Unit, save: (Int?) -> Unit) {
    var time by rememberSaveable(task.date, task.routineKey) { mutableStateOf(task.scheduledMinute.routineClock()) }
    val minute = clockMinutes(time)
    AlertDialog(
        onDismissRequest = cancel,
        title = { Text(stringResource(R.string.reminder_reschedule)) },
        text = {
            OutlinedTextField(
                time, { time = it }, label = { Text(stringResource(R.string.reminder_time)) },
                isError = time.isNotBlank() && minute == null,
            )
        },
        confirmButton = {
            TextButton(enabled = minute != null || time.isBlank(), onClick = { save(minute) }) {
                Text(stringResource(R.string.habit_save))
            }
        },
        dismissButton = { TextButton(onClick = cancel) { Text(stringResource(R.string.back)) } },
    )
}

@Composable
private fun RoutineCheck(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, change)
        Text(label)
    }
}

private fun Int?.routineClock(): String = this?.let { LocalTime.of(it / 60, it % 60).toString() }.orEmpty()

private suspend fun <T> routineResult(action: suspend () -> T): Result<T> =
    try {
        Result.success(action())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
