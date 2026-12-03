package com.gero.personal

import android.content.ActivityNotFoundException
import androidx.activity.result.ActivityResultLauncher

internal fun <T> ActivityResultLauncher<T>.launchFilePicker(input: T, onUnavailable: () -> Unit) {
    try {
        launch(input)
    } catch (_: ActivityNotFoundException) {
        onUnavailable()
    }
}
