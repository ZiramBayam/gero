package com.gero.personal

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.gero.personal.data.JourneyYear
import com.gero.personal.domain.DayStatus
import com.gero.personal.domain.calendarWeeks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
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
    scroll: ScrollState,
    load: suspend (Int) -> JourneyYear,
    correctRoutines: (LocalDate) -> Unit,
    openLogs: (LocalDate) -> Unit,
) {
    var year by rememberSaveable { mutableIntStateOf(today.year) }
    var monthNumber by rememberSaveable { mutableStateOf<Int?>(null) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var streakView by rememberSaveable { mutableStateOf(false) }
    var retry by rememberSaveable { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    fun goToTop() { scope.launch { scroll.scrollTo(0) } }
    fun back() {
        if (selected != null) selected = null else monthNumber = null
        goToTop()
    }
    BackHandler(enabled = monthNumber != null, onBack = ::back)

    val result by produceState<Result<JourneyYear>?>(null, year, today, retry) {
        value = null
        value = try {
            Result.success(load(year))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
    val data = result?.getOrNull()
    if (data == null || data.year != year) {
        Text(stringResource(R.string.journey_title), style = MaterialTheme.typography.displaySmall)
        if (result?.isFailure == true) {
            Text(stringResource(R.string.data_error), color = MaterialTheme.colorScheme.error)
            OutlinedButton(onClick = { retry++ }) { Text(stringResource(R.string.try_again)) }
        } else {
            CircularProgressIndicator()
        }
        return
    }

    val month = monthNumber?.let { YearMonth.of(year, it) }
    val chosen = selected?.let(LocalDate::parse)
    if (month == null) {
        Text(stringResource(R.string.journey_title), style = MaterialTheme.typography.displaySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!streakView, { streakView = false }, { Text(stringResource(R.string.journey_activity)) })
            FilterChip(streakView, { streakView = true }, { Text(stringResource(R.string.journey_streak)) })
        }
        PeriodPicker(
            year.toString(), R.string.journey_previous_year, R.string.journey_next_year,
            canGoBack = year > data.earliest.year, canGoForward = year < today.year,
            earlier = { year-- }, later = { year++ },
        )
        val summary = if (streakView) {
            stringResource(R.string.journey_streak_summary, data.streak.current, data.streak.longest, data.streak.earned)
        } else {
            stringResource(R.string.journey_active_days, data.days.values.count { it.activity.hasRecords })
        }
        Text(summary, style = MaterialTheme.typography.bodyLarge)
        OutlinedButton(onClick = {
            monthNumber = if (year == today.year) today.monthValue else 12
            goToTop()
        }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.journey_open_months))
        }
        YearDots(data, streakView)
        Text(
            stringResource(if (streakView) R.string.journey_streak_legend else R.string.journey_activity_legend),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else if (chosen == null) {
        TextButton(onClick = ::back, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.journey_back_year))
        }
        Text(stringResource(if (streakView) R.string.journey_streak else R.string.journey_activity),
            style = MaterialTheme.typography.headlineMedium)
        PeriodPicker(
            month.format(monthFormat), R.string.previous_month, R.string.next_month,
            canGoBack = month.monthValue > 1,
            canGoForward = month.monthValue < 12 && month < YearMonth.from(today),
            earlier = { monthNumber = month.monthValue - 1 },
            later = { monthNumber = month.monthValue + 1 },
        )
        for (dayOfMonth in minOf(month.lengthOfMonth(), if (month == YearMonth.from(today)) today.dayOfMonth else 31) downTo 1) {
            val date = month.atDay(dayOfMonth)
            val day = data.days.getValue(date)
            val status = if (streakView) day.streak.label else if (day.activity.hasRecords) R.string.activity_recorded else R.string.no_activity_records
            Surface(
                onClick = { selected = date.toString(); goToTop() },
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.medium,
            ) {
                Column(Modifier.padding(8.dp, 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(date.format(recordDateFormat), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(status),
                        color = if (day.activity.hasRecords && !streakView || streakView && day.streak == DayStatus.EARNED) {
                            MaterialTheme.colorScheme.primary
                        } else MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    } else {
        TextButton(onClick = ::back, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.journey_back_month))
        }
        JourneyDate(data, chosen, streakView, correctRoutines, openLogs)
    }
}

@Composable
private fun PeriodPicker(
    title: String,
    previousLabel: Int,
    nextLabel: Int,
    canGoBack: Boolean,
    canGoForward: Boolean,
    earlier: () -> Unit,
    later: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PeriodButton("‹", previousLabel, canGoBack, earlier)
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        PeriodButton("›", nextLabel, canGoForward, later)
    }
}

@Composable
private fun PeriodButton(symbol: String, label: Int, enabled: Boolean, change: () -> Unit) {
    val description = stringResource(label)
    OutlinedButton(onClick = change, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(symbol, Modifier.clearAndSetSemantics { contentDescription = description })
    }
}

@Composable
private fun YearDots(data: JourneyYear, streakView: Boolean) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surface, shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            for (startMonth in 1..10 step 3) {
                val month = YearMonth.of(data.year, startMonth)
                val weeks = remember(data.year, startMonth) { calendarWeeks(month, 3) }
                val names = (0L..2L).map { month.plusMonths(it).month.getDisplayName(TextStyle.SHORT, journeyLocale) }
                val count = weeks.sumOf { week -> week.count { date ->
                    val day = date?.let(data.days::get)
                    if (streakView) day?.streak == DayStatus.EARNED else day?.activity?.hasRecords == true
                } }
                val announcement = stringResource(
                    if (streakView) R.string.journey_quarter_streak else R.string.journey_quarter_activity,
                    names.first(), names.last(), count,
                )
                Column(
                    Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = announcement },
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val gap = 8.dp
                        val diameter = minOf(8.dp, (maxWidth - gap * (weeks.size - 1)) / weeks.size)
                        val step = diameter + gap
                        val first = month.atDay(1)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.fillMaxWidth()) {
                                names.forEachIndexed { index, name ->
                                    val start = month.plusMonths(index.toLong()).atDay(1)
                                    val column = (start.dayOfYear - first.dayOfYear + first.dayOfWeek.value - 1) / 7
                                    Text(name, Modifier.offset(x = step * column), style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            Canvas(Modifier.fillMaxWidth().height(104.dp)) {
                                val radius = diameter.toPx() / 2
                                if (radius <= 0f) return@Canvas
                                weeks.forEachIndexed { column, week ->
                                    week.forEachIndexed row@ { row, date ->
                                        if (date == null || date > data.today || date < data.earliest) return@row
                                        val day = data.days.getValue(date)
                                        val active = if (streakView) day.streak == DayStatus.EARNED else day.activity.hasRecords
                                        val center = Offset(column * step.toPx() + radius, row * step.toPx() + radius)
                                        if (streakView && day.streak == DayStatus.PROTECTED) {
                                            drawCircle(colors.primary, (radius - 0.5.dp.toPx()).coerceAtLeast(0f), center, style = Stroke(1.dp.toPx()))
                                        } else {
                                            drawCircle(if (active) colors.primary else colors.outline, radius, center)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun JourneyDate(
    data: JourneyYear,
    chosen: LocalDate,
    streakView: Boolean,
    correctRoutines: (LocalDate) -> Unit,
    openLogs: (LocalDate) -> Unit,
) {
    val day = data.days[chosen]
    if (day != null) {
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
                    TextButton(onClick = { correctRoutines(chosen) }) {
                        Text(stringResource(R.string.routine_correct))
                    }
                }
                TextButton(onClick = { openLogs(chosen) }) {
                    Text(stringResource(R.string.journey_open_logs))
                }
            }
        }
    }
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
