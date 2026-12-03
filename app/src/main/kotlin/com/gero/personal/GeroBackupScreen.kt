package com.gero.personal

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import com.gero.personal.data.GeroBackupPreview
import com.gero.personal.data.GeroBackupStore
import com.gero.personal.data.ScheduledAlert
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalDate

@Composable
internal fun GeroBackupScreen(
    today: LocalDate,
    store: GeroBackupStore,
    readAlertsBeforeChange: suspend () -> List<ScheduledAlert>,
    onChanged: (List<ScheduledAlert>) -> Unit,
    back: () -> Unit,
) {
    var photos by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var reset by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Int?>(null) }
    var preview by remember { mutableStateOf<GeroBackupPreview?>(null) }
    val scope = rememberCoroutineScope()
    fun run(error: Int, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = null
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = error
            } finally {
                busy = false
            }
        }
    }
    fun leave() {
        val pending = preview
        if (pending == null) back()
        else run(R.string.backup_read_error) {
            store.discard(pending)
            preview = null
            back()
        }
    }
    BackHandler { if (!busy) leave() }
    val output = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        uri?.let { run(R.string.backup_write_error) {
            store.exportTo(it, photos)
            message = R.string.backup_saved
        } }
    }
    val input = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { run(R.string.backup_read_error) { preview = store.preview(it) } }
    }

    TextButton(onClick = ::leave, enabled = !busy) { Text(stringResource(R.string.back)) }
    Text(stringResource(R.string.backup_title), style = MaterialTheme.typography.headlineMedium)
    Text(stringResource(R.string.backup_sensitive))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(photos, { photos = it }, enabled = !busy)
        Text(stringResource(R.string.backup_include_photos))
    }
    Button(onClick = {
        output.launchFilePicker("gero-backup-$today.zip") { message = R.string.file_picker_unavailable }
    }, enabled = !busy) {
        Text(stringResource(R.string.backup_export))
    }
    TextButton(onClick = {
        input.launchFilePicker(arrayOf("application/zip", "application/octet-stream")) {
            message = R.string.file_picker_unavailable
        }
    }, enabled = !busy) {
        Text(stringResource(R.string.backup_import))
    }
    TextButton(onClick = { reset = true }, enabled = !busy) { Text(stringResource(R.string.backup_reset)) }
    if (busy) CircularProgressIndicator()
    message?.let { Text(stringResource(it)) }
    preview?.let { staged ->
        AlertDialog(
            onDismissRequest = {
                if (!busy) run(R.string.backup_read_error) { store.discard(staged); preview = null }
            },
            title = { Text(stringResource(R.string.backup_replace)) },
            text = {
                androidx.compose.foundation.layout.Column {
                    Text(stringResource(R.string.backup_replace_detail))
                    Text(stringResource(R.string.backup_preview, staged.recordCount, staged.photoCount))
                    if (staged.earliest != null && staged.latest != null) {
                        Text(stringResource(R.string.backup_dates, staged.earliest.toString(), staged.latest.toString()))
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    run(R.string.backup_write_error) {
                        val previousAlerts = readAlertsBeforeChange()
                        store.restore(staged)
                        preview = null
                        onChanged(previousAlerts)
                    }
                }) { Text(stringResource(R.string.backup_replace)) }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = {
                    run(R.string.backup_read_error) { store.discard(staged); preview = null }
                }) { Text(stringResource(R.string.back)) }
            },
        )
    }
    if (reset) {
        AlertDialog(
            onDismissRequest = { if (!busy) reset = false },
            title = { Text(stringResource(R.string.backup_reset_confirm)) },
            text = { Text(stringResource(R.string.backup_reset_detail)) },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    run(R.string.backup_write_error) {
                        val previousAlerts = readAlertsBeforeChange()
                        store.reset()
                        reset = false
                        onChanged(previousAlerts)
                    }
                }) { Text(stringResource(R.string.backup_reset)) }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { reset = false }) { Text(stringResource(R.string.back)) }
            },
        )
    }
}
