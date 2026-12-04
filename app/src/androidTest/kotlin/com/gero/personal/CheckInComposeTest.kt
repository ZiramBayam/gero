package com.gero.personal

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class CheckInComposeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun firstDailyPromptCanBeSkipped() {
        var calls = 0
        compose.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    CheckInScreen(initial = null, fromToday = false, onDismiss = { calls++ }, onSave = {})
                }
            }
        }
        compose.onNodeWithText("Check-in").assertIsDisplayed()
        compose.onNodeWithText("Lewati hari ini").performClick()
        compose.runOnIdle { assertEquals(1, calls) }
    }

    @Test
    fun clockPreviewsWhileTypingAndFormatsAfterDone() {
        val value = mutableStateOf("")
        compose.setContent { MaterialTheme { ClockField(value.value, { value.value = it }, R.string.wake_time) } }
        val field = compose.onNode(hasSetTextAction())
        field.performClick().performTextInput("1")
        compose.onNodeWithText("Akan disimpan sebagai 01:00").assertIsDisplayed()
        field.performTextInput("6")
        compose.onNodeWithText("Akan disimpan sebagai 16:00").assertIsDisplayed()
        field.performImeAction()
        field.assertTextContains("16:00")
        compose.runOnIdle { assertEquals("16:00", value.value) }
    }
}
