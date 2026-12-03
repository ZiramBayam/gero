package com.gero.personal

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import com.gero.personal.data.JourneyDay
import com.gero.personal.data.JourneyMonth
import com.gero.personal.domain.DayStatus
import com.gero.personal.domain.calendarWeeks
import kotlinx.coroutines.CancellationException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private val journeyLocale = Locale.forLanguageTag("id-ID")
private val monthFormat = DateTimeFormatter.ofPattern("MMMM yyyy", journeyLocale)
private val recordDateFormat = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", journeyLocale)

@Composable
internal fun JourneyScreen(
    today: LocalDate,
    load: suspend (YearMonth) -> JourneyMonth,
    correctRoutines: (LocalDate) -> Unit,
    openLogs: (LocalDate) -> Unit,
) {
    var displayed by rememberSaveable { mutableStateOf(YearMonth.from(today).toString()) }
    var selected by rememberSaveable { mutableStateOf(today.toString()) }
    var streakView by rememberSaveable { mutableStateOf(false) }
    var retry by rememberSaveable { mutableIntStateOf(0) }
    val month = YearMonth.parse(displayed)
    val result by produceState<Result<JourneyMonth>?>(null, month, today, retry) {
        value = null
        value = try {
            Result.success(load(month))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
    Text(stringResource(R.string.journey_title), style = MaterialTheme.typography.displaySmall)
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        FilterChip(streakView, { streakView = true }, { Text(stringResource(R.string.journey_streak)) })
        FilterChip(!streakView, { streakView = false }, { Text(stringResource(R.string.journey_activity)) })
    }

    val data = result?.getOrNull()
    if (data == null || data.month != month) {
        if (result?.isFailure == true) {
            Text(stringResource(R.string.data_error), color = MaterialTheme.colorScheme.error)
            OutlinedButton(onClick = { retry++ }) { Text(stringResource(R.string.try_again)) }
        } else {
            CircularProgressIndicator()
        }
        return
    }

    if (streakView) {
        Text(
            stringResource(R.string.journey_streak_summary, data.streak.current, data.streak.longest, data.streak.earned),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
    fun move(to: YearMonth) {
        displayed = to.toString()
        selected = maxOf(data.start, minOf(to.atDay(1), today)).toString()
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MonthButton("‹", R.string.previous_month, month > YearMonth.from(data.start)) { move(month.minusMonths(1)) }
        Text(month.format(monthFormat), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        MonthButton("›", R.string.next_month, month < YearMonth.from(today)) { move(month.plusMonths(1)) }
    }
    val chosen = LocalDate.parse(selected)
    Column(Modifier.horizontalScroll(rememberScrollState())) {
        Row {
            DayOfWeek.entries.forEach {
                Box(Modifier.size(48.dp, 30.dp), contentAlignment = Alignment.Center) {
                    Text(it.getDisplayName(TextStyle.NARROW, journeyLocale), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        for (week in calendarWeeks(month)) {
            Row {
                for (date in week) {
                    val day = date?.let(data.days::get)
                    if (date == null || day == null) {
                        Box(Modifier.size(48.dp))
                    } else {
                        CalendarDay(date, day, streakView, date == chosen, date <= data.today) {
                            selected = date.toString()
                        }
                    }
                }
            }
        }
    }
    Text(
        stringResource(if (streakView) R.string.journey_streak_legend else R.string.journey_activity_legend),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
    )
    data.days[chosen]?.let { day ->
        Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.large) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(chosen.format(recordDateFormat), style = MaterialTheme.typography.titleMedium)
                if (streakView) Text(stringResource(day.streak.label))
                if (!day.activity.hasRecords) Text(stringResource(R.string.no_activity_records))
                for (routine in day.activity.routineTitles) Text(routine)
                day.activity.sleepMinutes?.let { Text(stringResource(R.string.journey_sleep_record, it)) }
                for (habit in day.activity.habits) {
                    val detail = when (habit.measure) {
                        "DONE" -> stringResource(R.string.routine_done)
                        "MINUTES" -> "${habit.amount} ${stringResource(R.string.habit_minutes)}"
                        else -> "${habit.amount} ${habit.unit}"
                    }
                    Text(stringResource(R.string.day_streak_semantics, habit.title, detail))
                }
                for (meal in day.activity.meals) {
                    Text(if (meal.cost == null) meal.title else stringResource(
                        R.string.journey_meal_record,
                        meal.title,
                        java.text.NumberFormat.getIntegerInstance(journeyLocale).format(meal.cost),
                    ))
                }
                if (day.activity.logs.isNotEmpty()) {
                    Text(stringResource(R.string.journey_logged_records, day.activity.logs.size))
                }
                if (chosen >= data.start && chosen <= data.today) {
                    androidx.compose.material3.TextButton(onClick = { correctRoutines(chosen) }) {
                        Text(stringResource(R.string.routine_correct))
                    }
                    androidx.compose.material3.TextButton(onClick = { openLogs(chosen) }) {
                        Text(stringResource(R.string.journey_open_logs))
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthButton(symbol: String, label: Int, enabled: Boolean, change: () -> Unit) {
    val description = stringResource(label)
    OutlinedButton(onClick = change, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(symbol, Modifier.clearAndSetSemantics { contentDescription = description })
    }
}

@Composable
private fun CalendarDay(
    date: LocalDate,
    day: JourneyDay,
    streakView: Boolean,
    isSelected: Boolean,
    enabled: Boolean,
    select: () -> Unit,
) {
    val filled = if (streakView) day.streak == DayStatus.EARNED else day.activity.hasRecords
    val colors = MaterialTheme.colorScheme
    val status = if (streakView) day.streak.label else if (filled) R.string.activity_recorded else R.string.no_activity_records
    val description = stringResource(R.string.day_streak_semantics, date.format(recordDateFormat), stringResource(status))
    Surface(
        onClick = select,
        enabled = enabled,
        modifier = Modifier.size(48.dp),
        color = colors.background,
    ) {
        Surface(
            modifier = Modifier.padding(3.dp).clearAndSetSemantics {
                contentDescription = description
                selected = isSelected
            },
            color = when {
                filled -> colors.primary
                enabled -> colors.surfaceVariant
                else -> colors.surface
            },
            contentColor = if (filled) colors.onPrimary else colors.onSurface,
            shape = MaterialTheme.shapes.small,
            border = if (isSelected) androidx.compose.foundation.BorderStroke(2.dp, colors.onSurface) else null,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    date.dayOfMonth.toString() + if (streakView) day.streak.symbol else "",
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

private val DayStatus.symbol: String
    get() = when (this) {
        DayStatus.PROTECTED -> " ◇"
        DayStatus.NEUTRAL -> " ○"
        DayStatus.MISSED -> " ×"
        else -> ""
    }

private val DayStatus.label: Int
    get() = when (this) {
        DayStatus.EARNED -> R.string.day_streak_earned
        DayStatus.OPEN -> R.string.day_streak_open
        DayStatus.MISSED -> R.string.day_streak_missed
        DayStatus.NOT_STARTED -> R.string.day_streak_not_started
        DayStatus.PROTECTED -> R.string.day_streak_protected
        DayStatus.NEUTRAL -> R.string.day_streak_neutral
    }
