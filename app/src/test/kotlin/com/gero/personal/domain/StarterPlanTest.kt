package com.gero.personal.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class StarterPlanTest {
    @Test
    fun readsPrivateSeedDataByStableIdAndRejectsDuplicateIds() {
        val preset = readStarterPlan(
            """{"version":1,"products":[{"id":"cleanser","name":"Gentle cleanser","role":"CLEANSER"}],
                "routines":[{"id":"body_daily","title":"Body care","guide":"Wash gently."}]}""",
        )
        assertEquals("cleanser", preset.products.single().id)
        assertEquals(false, preset.routines.single().required)
        assertThrows(IllegalArgumentException::class.java) {
            readStarterPlan(
                """{"version":1,"products":[{"id":"cleanser","name":"A","role":"OTHER"},
                    {"id":"cleanser","name":"B","role":"OTHER"}]}""",
            )
        }
    }
    @Test
    fun versionedPresetAppliesOnlyProvidedSettings() {
        val result = readStarterPlan(
            """{"version":1,"wake":"09:15","dailyFoodBudget":25000,"reminders":true}""",
        )

        assertEquals(StarterPlan(wakeMinutes = 555, dailyFoodBudget = 25_000, remindersEnabled = true), result)
    }

    @Test
    fun rejectsUnsupportedPresetVersions() {
        assertThrows(IllegalArgumentException::class.java) {
            readStarterPlan("""{"version":2}""")
        }
    }

    @Test
    fun rejectsInvalidClockTimesAndAmounts() {
        for (json in listOf(
            """{"version":1,"wake":"24:00"}""",
            """{"version":1,"dailyFoodBudget":-100}""",
            """{"version":1,"dailyFoodBudget":"50000"}""",
            """{"version":1,"reminders":"true"}""",
            """{"version":1,"unknownField":true}""",
        )) {
            assertThrows(json, IllegalArgumentException::class.java) { readStarterPlan(json) }
        }
    }
}
