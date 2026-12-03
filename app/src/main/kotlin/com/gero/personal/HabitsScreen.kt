package com.gero.personal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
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
import com.gero.personal.data.HabitOverview
import com.gero.personal.data.HabitSession
import com.gero.personal.domain.HabitCadence
import com.gero.personal.domain.HabitConfig
import com.gero.personal.domain.HabitMeasure
import com.gero.personal.domain.clockMinutes
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import java.util.UUID

@Composable
internal fun HabitsList(
    habits: List<HabitOverview>,
    todayOnly: Boolean,
    create: () -> Unit,
    open: (String) -> Unit,
) {
    val visible = if (todayOnly) habits.filter { it.visibleToday } else habits
    Text(stringResource(if (todayOnly) R.string.personal_growth else R.string.habits_title), style = MaterialTheme.typography.titleLarge)
    if (visible.isEmpty()) Text(stringResource(R.string.habits_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
    for (habit in visible) {
        val config = if (todayOnly) habit.today ?: habit.next else habit.next
        Surface(shape = MaterialTheme.shapes.medium, onClick = { open(habit.id) }) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(config.title, style = MaterialTheme.typography.titleMedium)
                if (config.archived) {
                    Text(stringResource(R.string.habit_archived))
                } else if (todayOnly) {
                    HabitProgress(habit, config)
                } else {
                    Text(stringResource(config.cadence.label))
                }
            }
        }
    }
    TextButton(onClick = create) { Text(stringResource(R.string.habit_create)) }
}

@Composable
internal fun HabitDetail(
    habit: HabitOverview,
    date: LocalDate,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onArchive: () -> Unit,
    onLog: (String, LocalDate, Int, String) -> Unit,
    onSkip: (LocalDate) -> Unit,
    onEditSession: (String, Int, String) -> Unit,
    onRemove: (String) -> Unit,
    notificationLog: Long? = null,
    onNotificationLogHandled: () -> Unit = {},
) {
    val config = habit.today ?: habit.next
    var logForm by rememberSaveable { mutableStateOf(false) }
    var editId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirm by rememberSaveable { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(notificationLog) {
        if (notificationLog != null) {
            if (config.measure != HabitMeasure.DONE && config.loggable(date)) logForm = true
            onNotificationLogHandled()
        }
    }
    TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
    Text(config.title, style = MaterialTheme.typography.headlineMedium)
    if (config.description.isNotBlank()) Text(config.description)
    if (config.guide.isNotBlank()) Text(config.guide)
    HabitProgress(habit, config)
    if (habit.next.archived) Text(stringResource(R.string.habit_archived))
    if (!habit.next.archived) {
        Button(onClick = {
            if (config.measure == HabitMeasure.DONE && config.loggable(date)) {
                onLog(UUID.randomUUID().toString(), date, 1, "")
            } else {
                logForm = true
            }
        }, enabled = config.measure != HabitMeasure.DONE || !config.loggable(date) || habit.totalToday == 0L) {
            Text(stringResource(if (config.measure == HabitMeasure.DONE && config.loggable(date)) R.string.mark_done else R.string.habit_add_session))
        }
        if (config.scheduled(date) && habit.totalToday == 0L && !habit.skippedToday) {
            TextButton(onClick = { onSkip(date) }) { Text(stringResource(R.string.habit_skip)) }
        }
    }
    TextButton(onClick = onEdit) { Text(stringResource(R.string.habit_edit)) }
    TextButton(onClick = onArchive) {
        Text(stringResource(if (habit.next.archived) R.string.habit_reactivate else R.string.habit_archive))
    }
    Text(stringResource(R.string.habit_history), style = MaterialTheme.typography.titleLarge)
    if (habit.sessions.isEmpty()) Text(stringResource(R.string.no_activity_records))
    for (session in habit.sessions.asReversed()) {
        Surface(shape = MaterialTheme.shapes.medium) {
            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                Text(stringResource(R.string.habit_session_line, session.date, session.amount))
                if (session.note.isNotBlank()) Text(session.note)
                if (session.changedAtMillis != session.recordedAtMillis) Text(stringResource(R.string.habit_edited))
                Row {
                    TextButton(onClick = { editId = session.id }) { Text(stringResource(R.string.habit_edit)) }
                    TextButton(onClick = { confirm = session.id }) { Text(stringResource(R.string.habit_delete)) }
                }
            }
        }
    }
    if (logForm) {
        HabitSessionForm(date, habit::configAt, null, onCancel = { logForm = false }) { sessionDate, amount, note ->
            onLog(UUID.randomUUID().toString(), sessionDate, amount, note)
            logForm = false
        }
    }
    val editing = habit.sessions.firstOrNull { it.id == editId }
    if (editing != null) {
        HabitSessionForm(date, habit::configAt, editing, onCancel = { editId = null }) { _, amount, note ->
            onEditSession(editing.id, amount, note)
            editId = null
        }
    }
    confirm?.let { id ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(R.string.habit_confirm_delete)) },
            confirmButton = {
                TextButton(onClick = { onRemove(id); confirm = null }) { Text(stringResource(R.string.habit_delete)) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.back)) } },
        )
    }
}

@Composable
private fun HabitProgress(habit: HabitOverview, config: HabitConfig) {
    if (config.cadence == HabitCadence.WEEKLY_FLEX) {
        Text(stringResource(R.string.habit_week_progress, habit.currentWeekTotal, config.target))
    } else if (habit.skippedToday) {
        Text(stringResource(R.string.habit_skipped))
    } else if (config.measure == HabitMeasure.DONE) {
        Text(stringResource(if (habit.totalToday > 0) R.string.routine_done else R.string.routine_pending))
    } else {
        val unit = if (config.measure == HabitMeasure.MINUTES) stringResource(R.string.habit_minutes) else config.unit
        Text(stringResource(R.string.habit_amount_progress, habit.totalToday, config.target, unit))
    }
    if (config.trackStreak && config.cadence !in setOf(HabitCadence.AS_NEEDED, HabitCadence.WEEKLY_FLEX)) {
        val label = if (config.cadence == HabitCadence.DAILY) R.string.streak_days else R.string.habit_streak_sessions
        Text(stringResource(label, habit.streak.current), color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
internal fun HabitEditor(date: LocalDate, initial: HabitConfig?, onBack: () -> Unit, save: (HabitConfig) -> Unit) {
    var title by rememberSaveable { mutableStateOf(initial?.title.orEmpty()) }
    var description by rememberSaveable { mutableStateOf(initial?.description.orEmpty()) }
    var guide by rememberSaveable { mutableStateOf(initial?.guide.orEmpty()) }
    var category by rememberSaveable { mutableStateOf(initial?.category.orEmpty()) }
    var icon by rememberSaveable { mutableStateOf(initial?.icon.orEmpty()) }
    var measure by rememberSaveable { mutableStateOf(initial?.measure ?: HabitMeasure.DONE) }
    var cadence by rememberSaveable { mutableStateOf(initial?.cadence ?: HabitCadence.DAILY) }
    var start by rememberSaveable { mutableStateOf((initial?.start ?: date).toString()) }
    var target by rememberSaveable { mutableStateOf(initial?.target?.toString().orEmpty()) }
    var unit by rememberSaveable { mutableStateOf(initial?.unit.orEmpty()) }
    var weekdayBits by rememberSaveable { mutableStateOf(initial?.weekdays?.fold(0) { bits, day -> bits or (1 shl day) } ?: 0) }
    var interval by rememberSaveable { mutableStateOf((initial?.interval ?: 1).toString()) }
    var track by rememberSaveable { mutableStateOf(initial?.trackStreak ?: false) }
    var busy by rememberSaveable { mutableStateOf(initial?.showOnBusy ?: true) }
    var recovery by rememberSaveable { mutableStateOf(initial?.showOnRecovery ?: false) }
    var windowStart by rememberSaveable { mutableStateOf(initial?.windowStart.habitClock()) }
    var windowEnd by rememberSaveable { mutableStateOf(initial?.windowEnd.habitClock()) }
    var reminder by rememberSaveable { mutableStateOf(initial?.reminderMinutes.habitClock()) }
    var increment by rememberSaveable { mutableStateOf(initial?.progressionIncrement?.toString().orEmpty()) }
    var cap by rememberSaveable { mutableStateOf(initial?.progressionCap?.toString().orEmpty()) }
    var attempted by rememberSaveable { mutableStateOf(false) }
    val parsedStart = localDate(start)
    val scheduled = cadence !in setOf(HabitCadence.AS_NEEDED, HabitCadence.WEEKLY_FLEX)
    val parsedTarget = if (measure == HabitMeasure.DONE && cadence != HabitCadence.WEEKLY_FLEX) 1 else target.toIntOrNull()
    val parsedInterval = if (cadence == HabitCadence.INTERVAL) interval.toIntOrNull() else 1
    val hasInvalidTime = listOf(windowStart, windowEnd, reminder).any { it.isNotBlank() && clockMinutes(it) == null }
    val adjustable = measure != HabitMeasure.DONE && cadence != HabitCadence.WEEKLY_FLEX
    val parsedIncrement = increment.toIntOrNull().takeIf { adjustable }
    val parsedCap = cap.toIntOrNull().takeIf { adjustable && parsedIncrement != null }
    val hasInvalidProgression = adjustable && ((increment.isNotBlank() && parsedIncrement == null) ||
        (cap.isNotBlank() && parsedCap == null))
    val config = if (parsedStart != null && parsedTarget != null && parsedInterval != null && !hasInvalidTime && !hasInvalidProgression) {
        HabitConfig(
            title = title.trim(), measure = measure, target = parsedTarget, unit = unit.trim(), cadence = cadence,
            start = parsedStart, weekdays = (1..7).filter { weekdayBits and (1 shl it) != 0 }.toSet(), interval = parsedInterval,
            trackStreak = track && scheduled, description = description.trim(), guide = guide.trim(),
            category = category.trim(), icon = icon.trim(), windowStart = clockMinutes(windowStart),
            windowEnd = clockMinutes(windowEnd), reminderMinutes = clockMinutes(reminder), showOnBusy = busy,
            showOnRecovery = recovery, progressionIncrement = parsedIncrement, progressionCap = parsedCap,
            archived = initial?.archived ?: false,
        ).takeIf { runCatching(it::validate).isSuccess }
    } else {
        null
    }
    TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
    Text(stringResource(if (initial == null) R.string.habit_create else R.string.habit_edit), style = MaterialTheme.typography.headlineMedium)
    HabitField(title, { title = it }, R.string.habit_name)
    HabitField(description, { description = it }, R.string.habit_description)
    HabitField(category, { category = it }, R.string.habit_category)
    HabitField(icon, { icon = it }, R.string.habit_icon)
    HabitField(guide, { guide = it }, R.string.habit_guide)
    Text(stringResource(R.string.habit_schedule), style = MaterialTheme.typography.titleMedium)
    for (option in HabitCadence.entries) {
        FilterChip(selected = cadence == option, onClick = { cadence = option }, label = { Text(stringResource(option.label)) })
    }
    HabitField(start, { start = it }, R.string.habit_start)
    if (cadence == HabitCadence.INTERVAL) HabitField(interval, { interval = it }, R.string.habit_interval, KeyboardType.Number)
    if (cadence == HabitCadence.WEEKDAYS) {
        for (day in DayOfWeek.entries) {
            val bit = 1 shl day.value
            HabitCheck(day.getDisplayName(TextStyle.FULL, Locale.forLanguageTag("id-ID")), weekdayBits and bit != 0) {
                weekdayBits = weekdayBits xor bit
            }
        }
    }
    Text(stringResource(R.string.habit_measure), style = MaterialTheme.typography.titleMedium)
    for (option in HabitMeasure.entries) {
        FilterChip(selected = measure == option, onClick = { measure = option }, label = { Text(stringResource(option.label)) })
    }
    if (measure != HabitMeasure.DONE || cadence == HabitCadence.WEEKLY_FLEX) HabitField(target, { target = it }, R.string.habit_target, KeyboardType.Number)
    if (measure == HabitMeasure.QUANTITY) HabitField(unit, { unit = it }, R.string.habit_unit)
    if (scheduled) HabitCheck(stringResource(R.string.habit_track_streak), track) { track = it }
    HabitCheck(stringResource(R.string.habit_show_busy), busy) { busy = it }
    HabitCheck(stringResource(R.string.habit_show_recovery), recovery) { recovery = it }
    HabitField(windowStart, { windowStart = it }, R.string.habit_window_start)
    HabitField(windowEnd, { windowEnd = it }, R.string.habit_window_end)
    HabitField(reminder, { reminder = it }, R.string.habit_remind)
    if (adjustable) {
        HabitField(increment, { increment = it }, R.string.habit_increment, KeyboardType.Number)
        HabitField(cap, { cap = it }, R.string.habit_cap, KeyboardType.Number)
    }
    if (config != null && scheduled) {
        val first = maxOf(config.start, if (initial == null) date else date.plusDays(1))
        val preview = (0L..730L).asSequence().map(first::plusDays).filter(config::scheduled).take(3).toList()
        if (preview.isNotEmpty()) Text(stringResource(R.string.habit_preview, preview.joinToString(" · ")))
    }
    if (attempted && config == null) Text(stringResource(R.string.habit_invalid), color = MaterialTheme.colorScheme.error)
    Button(onClick = {
        attempted = true
        if (config != null) save(config)
    }) { Text(stringResource(R.string.habit_save)) }
}

@Composable
private fun HabitSessionForm(
    today: LocalDate,
    configAt: (LocalDate) -> HabitConfig?,
    initial: HabitSession?,
    onCancel: () -> Unit,
    save: (LocalDate, Int, String) -> Unit,
) {
    var date by rememberSaveable { mutableStateOf(initial?.date ?: today.toString()) }
    var amount by rememberSaveable { mutableStateOf(initial?.amount?.toString().orEmpty()) }
    var note by rememberSaveable { mutableStateOf(initial?.note.orEmpty()) }
    val parsedDate = localDate(date)?.takeIf { it <= today }
    val config = parsedDate?.let { day -> configAt(day)?.takeIf { it.loggable(day) } }
    val measure = config?.measure
    val parsedAmount = if (measure == HabitMeasure.DONE) 1 else amount.toIntOrNull()?.takeIf { it in 1..1_000_000 }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.habit_add_session)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (initial == null) HabitField(date, { date = it }, R.string.habit_record_date)
                if (parsedDate != null && config == null) Text(stringResource(R.string.habit_invalid_date))
                if (measure != HabitMeasure.DONE) HabitField(amount, { amount = it }, R.string.habit_amount, KeyboardType.Number)
                HabitField(note, { if (it.length <= 500) note = it }, R.string.check_in_note)
            }
        },
        confirmButton = {
            TextButton(
                enabled = config != null && parsedDate != null && parsedAmount != null,
                onClick = { if (parsedDate != null && parsedAmount != null) save(parsedDate, parsedAmount, note) },
            ) { Text(stringResource(R.string.habit_save)) }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.back)) } },
    )
}

@Composable
private fun HabitField(value: String, change: (String) -> Unit, label: Int, keyboard: KeyboardType = KeyboardType.Text) {
    OutlinedTextField(
        value, change, Modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) },
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
    )
}

@Composable
private fun HabitCheck(label: String, checked: Boolean, select: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, select)
        Text(label)
    }
}

private fun localDate(value: String): LocalDate? =
    runCatching { LocalDate.parse(value.trim()) }.getOrNull()?.takeIf { it.year in 1900..9999 }

private fun Int?.habitClock(): String =
    this?.let { LocalTime.of(it / 60, it % 60).format(DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)) }.orEmpty()

private val HabitCadence.label: Int
    get() = when (this) {
        HabitCadence.DAILY -> R.string.habit_daily
        HabitCadence.WEEKDAYS -> R.string.habit_weekdays
        HabitCadence.INTERVAL -> R.string.habit_every_n
        HabitCadence.WEEKLY_FLEX -> R.string.habit_weekly_flex
        HabitCadence.AS_NEEDED -> R.string.habit_as_needed
    }

private val HabitMeasure.label: Int
    get() = when (this) {
        HabitMeasure.DONE -> R.string.habit_boolean
        HabitMeasure.MINUTES -> R.string.habit_duration
        HabitMeasure.QUANTITY -> R.string.habit_quantity
    }
