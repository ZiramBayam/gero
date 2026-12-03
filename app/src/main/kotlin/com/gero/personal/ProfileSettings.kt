package com.gero.personal

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.gero.personal.data.PlanSettings
import com.gero.personal.domain.StarterPlan
import com.gero.personal.domain.clockMinutes
import java.time.LocalTime
import java.time.ZoneId

@Composable
internal fun ProfileSettings(profile: PlanSettings, save: (PlanSettings) -> Unit) {
    var wake by rememberSaveable(profile.wakeMinutes) { mutableStateOf(profile.wakeMinutes.profileClock()) }
    var bed by rememberSaveable(profile.bedtimeMinutes) { mutableStateOf(profile.bedtimeMinutes.profileClock()) }
    var budget by rememberSaveable(profile.dailyFoodBudget) { mutableStateOf(profile.dailyFoodBudget.toString()) }
    var zone by rememberSaveable(profile.zoneId) { mutableStateOf(profile.zoneId) }
    var weight by rememberSaveable(profile.weightVisible) { mutableStateOf(profile.weightVisible) }
    var reminders by rememberSaveable(profile.remindersEnabled) { mutableStateOf(profile.remindersEnabled) }
    var attempted by rememberSaveable { mutableStateOf(false) }
    val wakeMinute = clockMinutes(wake)
    val bedMinute = clockMinutes(bed)
    val foodBudget = budget.toLongOrNull()?.takeIf { it in 0..StarterPlan.MAX_BUDGET }
    val zoneId = runCatching { ZoneId.of(zone.trim()).id }.getOrNull()

    Text(stringResource(R.string.profile_title), style = MaterialTheme.typography.headlineMedium)
    ProfileField(wake, { wake = it }, R.string.wake_time, attempted && wakeMinute == null)
    ProfileField(bed, { bed = it }, R.string.bedtime, attempted && bedMinute == null)
    ProfileField(budget, { budget = it }, R.string.food_budget, attempted && foodBudget == null, KeyboardType.Number)
    ProfileField(zone, { zone = it }, R.string.profile_time_zone, attempted && zoneId == null)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.profile_device_zone), Modifier.weight(1f))
        androidx.compose.material3.TextButton(onClick = { zone = ZoneId.systemDefault().id }) {
            Text(stringResource(R.string.profile_use_device_zone))
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.profile_weight_visible), Modifier.weight(1f))
        Switch(weight, { weight = it })
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.setup_reminders), Modifier.weight(1f))
        Switch(reminders, { reminders = it })
    }
    Button(onClick = {
        attempted = true
        if (wakeMinute != null && bedMinute != null && foodBudget != null && zoneId != null) {
            save(profile.copy(
                wakeMinutes = wakeMinute, bedtimeMinutes = bedMinute, dailyFoodBudget = foodBudget,
                remindersEnabled = reminders, zoneId = zoneId, weightVisible = weight,
            ))
        }
    }) { Text(stringResource(R.string.habit_save)) }
}

@Composable
private fun ProfileField(
    text: String, set: (String) -> Unit, label: Int, error: Boolean, keyboard: KeyboardType = KeyboardType.Ascii,
) {
    OutlinedTextField(
        text, set, Modifier.fillMaxWidth(), label = { Text(stringResource(label)) },
        singleLine = true, isError = error, keyboardOptions = KeyboardOptions(keyboardType = keyboard),
    )
}

private fun Int.profileClock(): String = LocalTime.of(this / 60, this % 60).toString()
