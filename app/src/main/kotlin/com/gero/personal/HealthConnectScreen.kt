package com.gero.personal

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.PermissionController
import com.gero.personal.data.HealthStepAccess
import com.gero.personal.data.HealthStepStatus
import com.gero.personal.data.HealthStepStore
import com.gero.personal.data.stepsPermission
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun HealthConnectScreen(date: LocalDate, zone: ZoneId, store: HealthStepStore) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf<HealthStepStatus?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var failure by remember { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        revision++
    }
    LaunchedEffect(date, zone, revision) {
        data = store.status(date, zone, refresh = revision > 0)
    }
    Text(stringResource(R.string.health_title), style = MaterialTheme.typography.headlineMedium)
    Text(stringResource(R.string.health_rationale))
    data?.let { state ->
        Text(stringResource(when (state.access) {
            HealthStepAccess.UNAVAILABLE -> R.string.health_unavailable
            HealthStepAccess.PROVIDER_REQUIRED -> R.string.health_provider_required
            HealthStepAccess.DENIED -> R.string.health_denied
            HealthStepAccess.READY -> R.string.health_connected
            HealthStepAccess.FAILED -> R.string.health_failed
        }))
        when (state.access) {
            HealthStepAccess.DENIED -> Button(onClick = {
                try {
                    request.launch(setOf(stepsPermission))
                } catch (_: ActivityNotFoundException) {
                    failure = true
                }
            }) { Text(stringResource(R.string.health_allow)) }
            HealthStepAccess.PROVIDER_REQUIRED -> TextButton(onClick = {
                val provider = "com.google.android.apps.healthdata"
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$provider")))
                } catch (_: ActivityNotFoundException) {
                    failure = true
                }
            }) { Text(stringResource(R.string.health_install)) }
            HealthStepAccess.READY -> {
                val count = state.day?.count
                Text(if (count != null) stringResource(R.string.health_step_count, count) else stringResource(R.string.health_unknown))
                state.day?.let {
                    val timestamp = Instant.ofEpochMilli(it.syncedAt).atZone(zone).format(DateTimeFormatter.ofPattern("d MMM, HH:mm"))
                    Text(stringResource(R.string.health_last_sync, timestamp))
                }
            }
            else -> Unit
        }
    }
    if (failure) Text(stringResource(R.string.health_failed), color = MaterialTheme.colorScheme.error)
    TextButton(onClick = { revision++ }) { Text(stringResource(R.string.health_refresh)) }
    TextButton(onClick = {
        scope.launch {
            store.clear()
            data = data?.copy(day = null)
        }
    }) { Text(stringResource(R.string.health_clear)) }
}

class GeroHealthPrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Column(Modifier.padding(24.dp)) {
                    Text(stringResource(R.string.health_title), style = MaterialTheme.typography.headlineSmall)
                    Text(stringResource(R.string.health_rationale))
                    TextButton(onClick = { finish() }) { Text(stringResource(R.string.back)) }
                }
            }
        }
    }
}
