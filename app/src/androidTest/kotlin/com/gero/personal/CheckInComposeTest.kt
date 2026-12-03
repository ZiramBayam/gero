package com.gero.personal

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
}
