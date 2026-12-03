package com.gero.personal

import android.app.AlarmManager
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gero.personal.data.ReminderPreferences
import com.gero.personal.domain.clockMinutes
import java.time.LocalTime

@Composable
internal fun NotificationSettings(
    preferences: ReminderPreferences,
    notificationEnabled: Boolean,
    requestPermission: () -> Unit,
    onTest: () -> Unit,
    save: (ReminderPreferences) -> Unit,
) {
    val context = LocalContext.current
    val exact = Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    val restricted = Build.VERSION.SDK_INT >= 28 && context.getSystemService(ActivityManager::class.java).isBackgroundRestricted
    var quiet by rememberSaveable(preferences.quietEnabled) { mutableStateOf(preferences.quietEnabled) }
    var start by rememberSaveable(preferences.quietStart) { mutableStateOf(preferences.quietStart.notificationClock()) }
    var end by rememberSaveable(preferences.quietEnd) { mutableStateOf(preferences.quietEnd.notificationClock()) }
    var snooze by rememberSaveable(preferences.snoozeMinutes) { mutableStateOf(preferences.snoozeMinutes) }
    var precise by rememberSaveable(preferences.preciseOptIn) { mutableStateOf(preferences.preciseOptIn) }
    var previews by rememberSaveable(preferences.showPreview) { mutableStateOf(preferences.showPreview) }
    var meal by rememberSaveable(preferences.mealNudge) { mutableStateOf(preferences.mealNudge) }
    var movement by rememberSaveable(preferences.movementNudge) { mutableStateOf(preferences.movementNudge) }
    var movementTime by rememberSaveable(preferences.movementMinute) { mutableStateOf(preferences.movementMinute.notificationClock()) }
    var streak by rememberSaveable(preferences.streakNudge) { mutableStateOf(preferences.streakNudge) }
    var upkeep by rememberSaveable(preferences.maintenanceNudge) { mutableStateOf(preferences.maintenanceNudge) }
    var review by rememberSaveable(preferences.reviewNudge) { mutableStateOf(preferences.reviewNudge) }
    var stock by rememberSaveable(preferences.stockNudge) { mutableStateOf(preferences.stockNudge) }
    var breaks by rememberSaveable(preferences.activeBreaks) { mutableStateOf(preferences.activeBreaks) }
    var focusStart by rememberSaveable(preferences.focusStart) { mutableStateOf(preferences.focusStart.notificationClock()) }
    var focusEnd by rememberSaveable(preferences.focusEnd) { mutableStateOf(preferences.focusEnd.notificationClock()) }
    var interval by rememberSaveable(preferences.breakMinutes) { mutableStateOf(preferences.breakMinutes) }
    var cap by rememberSaveable(preferences.dailyNudgeLimit) { mutableStateOf(preferences.dailyNudgeLimit.toString()) }
    var attempted by rememberSaveable { mutableStateOf(false) }
    val startMinutes = clockMinutes(start)
    val endMinutes = clockMinutes(end)
    val moveMinute = clockMinutes(movementTime)
    val startFocus = clockMinutes(focusStart)
    val endFocus = clockMinutes(focusEnd)
    val limit = cap.toIntOrNull()?.takeIf { it in 1..12 }
    val valid = (!quiet || (startMinutes != null && endMinutes != null && startMinutes != endMinutes)) &&
        (!movement || moveMinute != null) && (!breaks || (startFocus != null && endFocus != null && endFocus > startFocus)) &&
        limit != null
    Text(stringResource(R.string.notification_settings_title), style = MaterialTheme.typography.headlineMedium)
    Text(stringResource(if (notificationEnabled) R.string.notification_enabled else R.string.notification_disabled))
    if (!notificationEnabled) {
        TextButton(onClick = requestPermission) { Text(stringResource(R.string.notification_allow)) }
    }
    TextButton(onClick = {
        context.launchSettings(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
        )
    }) { Text(stringResource(R.string.notification_system_settings)) }
    if (notificationEnabled) TextButton(onClick = onTest) { Text(stringResource(R.string.notification_test)) }
    if (restricted) Text(stringResource(R.string.notification_battery_restricted))
    Text(stringResource(R.string.notification_manufacturer_hint), style = MaterialTheme.typography.bodySmall)
    ReminderSettingToggle(R.string.notification_quiet_hours, quiet) { quiet = it }
    if (quiet) {
        OutlinedTextField(start, { start = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.notification_quiet_start)) })
        OutlinedTextField(end, { end = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.notification_quiet_end)) })
    }
    Text(stringResource(R.string.notification_snooze_duration), style = MaterialTheme.typography.titleMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (minutes in listOf(15, 30, 60)) {
            FilterChip(snooze == minutes, { snooze = minutes }, { Text(minutes.toString()) })
        }
    }
    ReminderSettingToggle(R.string.notification_precise, precise) { precise = it }
    if (precise && !exact) {
        Text(stringResource(R.string.reminder_approximate))
        if (Build.VERSION.SDK_INT >= 31) {
            TextButton(onClick = {
                context.launchSettings(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}")))
            }) { Text(stringResource(R.string.notification_exact_settings)) }
        }
    }
    ReminderSettingToggle(R.string.notification_previews, previews) { previews = it }
    Text(stringResource(R.string.notification_categories), style = MaterialTheme.typography.titleMedium)
    ReminderSettingToggle(R.string.notification_meal, meal) { meal = it }
    ReminderSettingToggle(R.string.notification_movement_channel, movement) { movement = it }
    if (movement) OutlinedTextField(movementTime, { movementTime = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.reminder_time)) })
    ReminderSettingToggle(R.string.notification_streak, streak) { streak = it }
    ReminderSettingToggle(R.string.notification_maintenance_channel, upkeep) { upkeep = it }
    ReminderSettingToggle(R.string.notification_review_channel, review) { review = it }
    ReminderSettingToggle(R.string.notification_stock_channel, stock) { stock = it }
    ReminderSettingToggle(R.string.notification_breaks, breaks) { breaks = it }
    if (breaks) {
        OutlinedTextField(focusStart, { focusStart = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.notification_focus_start)) })
        OutlinedTextField(focusEnd, { focusEnd = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.notification_focus_end)) })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (minutes in listOf(60, 75, 90)) {
                FilterChip(interval == minutes, { interval = minutes }, { Text(stringResource(R.string.notification_every_minutes, minutes)) })
            }
        }
    }
    OutlinedTextField(cap, { cap = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.notification_cap)) })
    if (attempted && !valid) Text(stringResource(R.string.notification_quiet_invalid), color = MaterialTheme.colorScheme.error)
    Button(onClick = {
        attempted = true
        if (valid) save(
            preferences.copy(
                quietEnabled = quiet, quietStart = startMinutes ?: preferences.quietStart,
                quietEnd = endMinutes ?: preferences.quietEnd,
                snoozeMinutes = snooze, preciseOptIn = precise, showPreview = previews,
                mealNudge = meal, movementNudge = movement, movementMinute = moveMinute ?: preferences.movementMinute,
                streakNudge = streak, maintenanceNudge = upkeep, reviewNudge = review, stockNudge = stock,
                activeBreaks = breaks, focusStart = startFocus ?: preferences.focusStart,
                focusEnd = endFocus ?: preferences.focusEnd, breakMinutes = interval,
                dailyNudgeLimit = limit ?: preferences.dailyNudgeLimit,
            ),
        )
    }) { Text(stringResource(R.string.habit_save)) }
}

@Composable
private fun ReminderSettingToggle(label: Int, active: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f))
        Switch(active, change)
    }
}

private fun Int.notificationClock(): String =
    LocalTime.of(this / 60, this % 60).toString()

private fun Context.launchSettings(intent: Intent) {
    if (intent.resolveActivity(packageManager) != null) {
        startActivity(intent)
    } else {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }
}
