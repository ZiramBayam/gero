package com.gero.personal

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.gero.personal.domain.clockMinutes
import java.time.LocalTime

@Composable
internal fun ClockField(value: String, onChange: (String) -> Unit, @StringRes label: Int, invalid: Boolean = false) {
    val focusManager = LocalFocusManager.current
    var wasFocused by remember { mutableStateOf(false) }
    val normalized = clockMinutes(value)?.let { LocalTime.of(it / 60, it % 60).toString() }
    val preview = normalized?.takeIf { it != value }
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth().onFocusChanged { state ->
            if (wasFocused && !state.isFocused && preview != null) onChange(preview)
            wasFocused = state.isFocused
        },
        label = { Text(stringResource(label)) },
        placeholder = { Text(stringResource(R.string.clock_example)) },
        supportingText = when {
            invalid -> ({ Text(stringResource(R.string.invalid_time)) })
            preview != null -> ({ Text(stringResource(R.string.clock_preview, preview), color = MaterialTheme.colorScheme.primary) })
            else -> null
        },
        isError = invalid,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
    )
}
