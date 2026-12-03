package com.gero.personal

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.gero.personal.data.CoachingOverview
import com.gero.personal.data.CoachingReview
import com.gero.personal.data.CoachingSuggestionEntity
import com.gero.personal.domain.CoachingCoverage
import com.gero.personal.domain.CoachingDecision
import com.gero.personal.domain.CoachingDomain
import com.gero.personal.domain.CoachingPriority
import com.gero.personal.domain.coachingMinimumDays
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

private val coachingLocale = Locale.forLanguageTag("id-ID")
private val coachingDate = DateTimeFormatter.ofPattern("d MMM yyyy", coachingLocale)
private val coachingTime = DateTimeFormatter.ofPattern("HH:mm", coachingLocale)

@Composable
internal fun WeeklyReviewScreen(
    today: LocalDate,
    load: suspend () -> CoachingOverview,
    onDecision: suspend (String, CoachingDecision) -> Unit,
    onFinish: suspend (String) -> Unit,
    onExtendCalibration: suspend () -> Unit,
    onSkipCalibration: suspend () -> Unit,
    onSaveWalkingTarget: suspend (Int) -> Unit,
    onSaveReviewSchedule: suspend (DayOfWeek, LocalTime) -> Unit,
    onBack: () -> Unit,
) {
    var page by rememberSaveable { mutableStateOf("") }
    var attempt by rememberSaveable { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    var failedSave by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val result by produceState<Result<CoachingOverview>?>(null, today, attempt) {
        value = try {
            Result.success(load())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun back() {
        if (page.isEmpty()) onBack() else page = ""
    }

    fun save(action: suspend () -> Unit) {
        if (saving) return
        saving = true
        failedSave = false
        scope.launch {
            try {
                action()
                page = ""
                attempt++
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failedSave = true
            } finally {
                saving = false
            }
        }
    }

    BackHandler { back() }
    TextButton(onClick = { back() }, enabled = !saving) { Text(stringResource(R.string.back)) }
    if (failedSave) Text(stringResource(R.string.save_error), color = MaterialTheme.colorScheme.error)
    val overview = result?.getOrNull()
    if (overview == null) {
        if (result?.isFailure == true) {
            Text(stringResource(R.string.data_error), color = MaterialTheme.colorScheme.error)
            OutlinedButton(onClick = { attempt++ }) { Text(stringResource(R.string.try_again)) }
        } else CircularProgressIndicator()
        return
    }

    when (page) {
        "previous" -> overview.previous?.let { review ->
            Text(stringResource(R.string.coaching_previous), style = MaterialTheme.typography.displaySmall)
            CoachingReviewSummary(review)
            review.suggestions.forEach { CoachingSuggestionCard(it) }
        }
        "walking" -> CoachingWalkingEditor(overview, !saving) { save { onSaveWalkingTarget(it) } }
        "schedule" -> CoachingScheduleEditor(overview, !saving) { day, time ->
            save { onSaveReviewSchedule(day, time) }
        }
        "" -> {
            val calibration = overview.calibration
            val openReview = overview.review
            if (calibration != null) {
                Text(stringResource(R.string.coaching_calibration), style = MaterialTheme.typography.displaySmall)
                if (openReview == null) {
                    val total = ChronoUnit.DAYS.between(calibration.first, calibration.last).toInt() + 1
                    val day = (ChronoUnit.DAYS.between(calibration.first, today).toInt() + 1).coerceIn(1, total)
                    CoachingCard {
                        Text(stringResource(R.string.coaching_day_of_total, day, total), style = MaterialTheme.typography.titleLarge)
                        Text(stringResource(R.string.coaching_calibration_intro))
                    }
                    overview.calibrationCoverage?.let { CoachingCoverageCard(it) }
                }
            } else Text(stringResource(R.string.coaching_review), style = MaterialTheme.typography.displaySmall)

            if (openReview != null) {
                CoachingReviewSummary(openReview)
                if (openReview.suggestions.isEmpty()) Text(stringResource(R.string.coaching_no_suggestions))
                openReview.suggestions.forEach { suggestion ->
                    CoachingSuggestionCard(suggestion) {
                        if (suggestion.decision == null) {
                            OutlinedButton(onClick = { page = suggestion.id }, enabled = !saving) {
                                Text(stringResource(R.string.coaching_review_suggestion))
                            }
                        }
                    }
                }
                Button(
                    onClick = { save { onFinish(openReview.snapshot.id) } },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !saving,
                ) { Text(stringResource(R.string.coaching_finish)) }
            } else if (calibration == null) Text(stringResource(R.string.coaching_waiting))

            if (overview.canChangeCalibration) {
                val coverage = overview.calibrationCoverage
                if (coverage != null && coverage.isLimited()) Text(stringResource(R.string.coaching_calibration_low_coverage))
                OutlinedButton(onClick = { save { onExtendCalibration() } }, enabled = !saving) {
                    Text(stringResource(R.string.coaching_extend))
                }
                TextButton(onClick = { save { onSkipCalibration() } }, enabled = !saving) {
                    Text(stringResource(R.string.coaching_skip))
                }
            }

            CoachingGoals(overview, !saving, { page = "walking" })
            if (overview.previous != null) {
                OutlinedButton(onClick = { page = "previous" }, enabled = !saving) {
                    Text(stringResource(R.string.coaching_previous))
                }
            }
            CoachingCard {
                Text(stringResource(R.string.coaching_schedule), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(
                    R.string.coaching_schedule_value,
                    overview.schedule.day.getDisplayName(TextStyle.FULL, coachingLocale),
                    overview.schedule.time.format(coachingTime),
                ))
                OutlinedButton(onClick = { page = "schedule" }, enabled = !saving) {
                    Text(stringResource(R.string.coaching_edit_schedule))
                }
            }
        }
        else -> overview.review?.suggestions?.firstOrNull { it.id == page }?.let { suggestion ->
            Text(stringResource(R.string.coaching_review_suggestion), style = MaterialTheme.typography.displaySmall)
            CoachingSuggestionCard(suggestion)
            if (suggestion.decision == null) {
                if (suggestion.proposedTarget != null) {
                    val guarded = overview.movementGuard && suggestion.domain == CoachingDomain.WALKING.name
                    if (guarded) Text(stringResource(R.string.coaching_current_guard))
                    Button(
                        onClick = { save { onDecision(suggestion.id, CoachingDecision.ACCEPT) } },
                        enabled = !saving && !guarded, modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.coaching_accept)) }
                }
                if (suggestion.currentTarget != null || suggestion.proposedTarget != null) {
                    OutlinedButton(
                        onClick = { save { onDecision(suggestion.id, CoachingDecision.KEEP) } },
                        enabled = !saving, modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.coaching_keep)) }
                }
                suggestion.easierTarget?.let { easier ->
                    OutlinedButton(
                        onClick = { save { onDecision(suggestion.id, CoachingDecision.MAKE_EASIER) } },
                        enabled = !saving, modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.coaching_ease, easier, suggestion.unit)) }
                }
                TextButton(
                    onClick = { save { onDecision(suggestion.id, CoachingDecision.DISMISS) } },
                    enabled = !saving,
                ) { Text(stringResource(R.string.coaching_dismiss)) }
            }
        }
    }
}

@Composable
private fun CoachingReviewSummary(review: CoachingReview) {
    val snapshot = review.snapshot
    Text(stringResource(
        R.string.coaching_dates,
        LocalDate.parse(snapshot.firstDate).format(coachingDate),
        LocalDate.parse(snapshot.lastDate).format(coachingDate),
    ))
    if (snapshot.coverage.isLimited()) {
        CoachingCard(highlighted = true) {
            Text(stringResource(R.string.coaching_insufficient), style = MaterialTheme.typography.titleMedium)
            if (snapshot.coverage.sleepDays < coachingMinimumDays) {
                Text(stringResource(R.string.coaching_sleep_count, snapshot.coverage.sleepDays))
            }
        }
    }
    CoachingCoverageCard(snapshot.coverage)
    if (review.suggestions.any { it.decision == null && (it.proposedTarget != null || it.easierTarget != null) }) {
        Text(stringResource(R.string.coaching_changes), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.coaching_needs_approval))
    }
}

private fun CoachingCoverage.isLimited() =
    minOf(sleepDays, walkDays, mealDays, pricedDays, careDays) < coachingMinimumDays

@Composable
private fun CoachingCoverageCard(coverage: CoachingCoverage) = CoachingCard {
    Text(stringResource(R.string.coaching_summary), style = MaterialTheme.typography.titleLarge)
    val sleep = stringResource(R.string.coaching_sleep_count, coverage.sleepDays)
    val walking = stringResource(R.string.coaching_movement_count, coverage.walkSessions, coverage.walkDays)
    CoachingMetric(
        R.string.coaching_sleep,
        if (coverage.sleepDays == 0) null else coverage.typicalSleepMinutes?.let {
            stringResource(R.string.coaching_typical, sleep, it)
        } ?: sleep,
    )
    CoachingMetric(
        R.string.coaching_movement,
        if (coverage.walkDays == 0) null else coverage.typicalWalkMinutes?.let {
            stringResource(R.string.coaching_typical, walking, it)
        } ?: walking,
    )
    CoachingMetric(
        R.string.coaching_care, if (coverage.careDays == 0) null
        else stringResource(R.string.coaching_care_count, coverage.careCompleteDays, coverage.careDays),
    )
    CoachingMetric(
        R.string.coaching_meals, if (coverage.mealDays == 0) null
        else stringResource(R.string.coaching_meal_count, coverage.mealDays),
    )
    CoachingMetric(R.string.coaching_spend, coverage.observedFoodSpend?.let {
        val idr = NumberFormat.getCurrencyInstance(coachingLocale).apply { maximumFractionDigits = 0 }.format(it)
        stringResource(R.string.coaching_spend_count, idr, coverage.pricedDays)
    })
}

@Composable
private fun CoachingMetric(label: Int, value: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(label), style = MaterialTheme.typography.titleSmall)
        Text(value ?: stringResource(R.string.coaching_unknown), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun CoachingSuggestionCard(suggestion: CoachingSuggestionEntity, content: @Composable () -> Unit = {}) =
    CoachingCard(highlighted = suggestion.guarded) {
        val priority = when (CoachingPriority.valueOf(suggestion.priority)) {
            CoachingPriority.ADJUST -> R.string.coaching_adjust
            CoachingPriority.READY -> R.string.coaching_ready
            CoachingPriority.KEEP -> R.string.coaching_keep_going
        }
        Text(stringResource(priority), style = MaterialTheme.typography.labelLarge)
        Text(suggestion.title, style = MaterialTheme.typography.titleLarge)
        Text(suggestion.evidence, style = MaterialTheme.typography.bodyMedium)
        Text(suggestion.reason)
        if (suggestion.currentTarget != null || suggestion.proposedTarget != null) {
            CoachingMetric(R.string.coaching_current_target, suggestion.currentTarget?.let {
                stringResource(R.string.coaching_target_value, it, suggestion.unit)
            } ?: stringResource(R.string.coaching_no_target))
            suggestion.proposedTarget?.let {
                CoachingMetric(R.string.coaching_suggested_target, stringResource(R.string.coaching_target_value, it, suggestion.unit))
            }
        }
        suggestion.decision?.let {
            val status = when (CoachingDecision.valueOf(it)) {
                CoachingDecision.ACCEPT -> R.string.coaching_accepted
                CoachingDecision.KEEP -> R.string.coaching_kept
                CoachingDecision.MAKE_EASIER -> R.string.coaching_eased
                CoachingDecision.DISMISS -> R.string.coaching_dismissed
            }
            Text(stringResource(status), style = MaterialTheme.typography.labelLarge)
        }
        content()
    }

@Composable
private fun CoachingGoals(overview: CoachingOverview, enabled: Boolean, editWalking: () -> Unit) = CoachingCard {
    Text(stringResource(R.string.coaching_goals), style = MaterialTheme.typography.titleLarge)
    CoachingMetric(R.string.coaching_movement, overview.walking?.let {
        stringResource(R.string.coaching_target_value, it.target, it.unit)
    } ?: stringResource(R.string.coaching_no_target))
    overview.nextWalking?.let {
        val date = stringResource(R.string.coaching_active_from, LocalDate.parse(it.effectiveDate).format(coachingDate))
        CoachingMetric(R.string.coaching_suggested_target, stringResource(R.string.coaching_target_value, it.target, it.unit) + " · " + date)
    }
    OutlinedButton(onClick = editWalking, enabled = enabled) { Text(stringResource(R.string.coaching_edit_walking)) }
    if (overview.revisions.isNotEmpty()) {
        Text(stringResource(R.string.coaching_history), style = MaterialTheme.typography.titleMedium)
        overview.revisions.forEach {
            val value = stringResource(R.string.coaching_target_value, it.target, it.unit)
            val transition = it.previousTarget?.let { previous ->
                stringResource(R.string.coaching_revision_value, previous, value)
            } ?: value
            Text(it.title + " · " + transition)
            Text(stringResource(R.string.coaching_active_from, LocalDate.parse(it.effectiveDate).format(coachingDate)),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun CoachingWalkingEditor(overview: CoachingOverview, enabled: Boolean, save: (Int) -> Unit) {
    Text(stringResource(R.string.coaching_edit_walking), style = MaterialTheme.typography.displaySmall)
    Text(stringResource(R.string.coaching_walking_note))
    var value by rememberSaveable {
        mutableStateOf((overview.nextWalking?.target ?: overview.walking?.target ?: 3).toString())
    }
    OutlinedTextField(
        value = value,
        onValueChange = { value = it.filter(Char::isDigit).take(1) },
        label = { Text(stringResource(R.string.coaching_walking_target)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(), singleLine = true,
    )
    val target = value.toIntOrNull()
    Button(onClick = { target?.let(save) }, enabled = enabled && target != null && target in 1..7) {
        Text(stringResource(R.string.coaching_save))
    }
}

@Composable
private fun CoachingScheduleEditor(overview: CoachingOverview, enabled: Boolean, save: (DayOfWeek, LocalTime) -> Unit) {
    Text(stringResource(R.string.coaching_schedule), style = MaterialTheme.typography.displaySmall)
    var weekday by rememberSaveable { mutableIntStateOf(overview.schedule.weekday) }
    var expanded by remember { mutableStateOf(false) }
    var hour by rememberSaveable { mutableStateOf(overview.schedule.time.hour.toString()) }
    var minute by rememberSaveable { mutableStateOf(overview.schedule.time.minute.toString().padStart(2, '0')) }
    OutlinedButton(onClick = { expanded = true }) {
        Text(DayOfWeek.of(weekday).getDisplayName(TextStyle.FULL, coachingLocale))
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        DayOfWeek.entries.forEach {
            DropdownMenuItem(
                text = { Text(it.getDisplayName(TextStyle.FULL, coachingLocale)) },
                onClick = { weekday = it.value; expanded = false },
            )
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        OutlinedTextField(hour, { hour = it.filter(Char::isDigit).take(2) }, Modifier.weight(1f),
            label = { Text(stringResource(R.string.coaching_hour)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
        OutlinedTextField(minute, { minute = it.filter(Char::isDigit).take(2) }, Modifier.weight(1f),
            label = { Text(stringResource(R.string.coaching_minute)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
    }
    val hours = hour.toIntOrNull()
    val minutes = minute.toIntOrNull()
    Button(
        onClick = { if (hours != null && minutes != null) save(DayOfWeek.of(weekday), LocalTime.of(hours, minutes)) },
        enabled = enabled && hours != null && hours in 0..23 && minutes != null && minutes in 0..59,
    ) { Text(stringResource(R.string.coaching_save)) }
}

@Composable
private fun CoachingCard(highlighted: Boolean = false, content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        color = if (highlighted) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}
