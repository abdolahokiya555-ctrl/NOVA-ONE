package com.novaone.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DynamicAgentDecisionTest {
    private fun screen(vararg labels: String) = ScreenObservation(
        packageName = "com.example.app",
        capturedAtMillis = 1L,
        screenshotAvailable = false,
        elements = labels.map {
            ScreenTextElement(it, 0, 0, 100, 40, "accessibility")
        }
    )

    @Test
    fun acceptsClickOnlyWhenExactLabelIsVisible() {
        val decision = AiDeviceTaskPlanner.parseNextDecision(
            """{"status":"continue","action":"click_text","target":"Search","reason":"open search"}""",
            screen("Search", "Home"),
            "افتح التطبيق وابحث عن خرائط",
            null
        )
        assertTrue(decision is NextDeviceDecision.Next)
        assertEquals("Search", (decision as NextDeviceDecision.Next).step.let {
            (it as DeviceTaskStep.ClickText).exactText
        })
    }

    @Test
    fun rejectsClickLabelThatIsNotOnCurrentScreen() {
        val decision = AiDeviceTaskPlanner.parseNextDecision(
            """{"status":"continue","action":"click_text","target":"Search","reason":"search"}""",
            screen("Home"),
            "افتح التطبيق وابحث عن خرائط",
            null
        )
        assertTrue(decision is NextDeviceDecision.NeedsUser)
    }

    @Test
    fun rejectsSensitiveClickTargets() {
        val decision = AiDeviceTaskPlanner.parseNextDecision(
            """{"status":"continue","action":"click_text","target":"Send","reason":"send"}""",
            screen("Send"),
            "افتح التطبيق",
            null
        )
        assertTrue(decision is NextDeviceDecision.NeedsUser)
    }

    @Test
    fun typedTextMustBeExplicitlyPresentInTheUserGoal() {
        val click = DeviceTaskStep.ClickText("Search")
        val allowed = AiDeviceTaskPlanner.parseNextDecision(
            """{"status":"continue","action":"type_text","text":"weather map","reason":"enter query"}""",
            screen("Search"),
            "افتح التطبيق ثم اكتب weather map",
            click
        )
        assertTrue(allowed is NextDeviceDecision.Next)

        val rejected = AiDeviceTaskPlanner.parseNextDecision(
            """{"status":"continue","action":"type_text","text":"secret extra text","reason":"type"}""",
            screen("Search"),
            "افتح التطبيق ثم اكتب weather map",
            click
        )
        assertTrue(rejected is NextDeviceDecision.NeedsUser)
    }

    @Test
    fun recognizesDoneDecision() {
        val decision = AiDeviceTaskPlanner.parseNextDecision(
            """{"status":"done","action":"","reason":"result is visible"}""",
            screen("Done"),
            "افتح التطبيق",
            null
        )
        assertTrue(decision is NextDeviceDecision.Done)
    }

    @Test
    fun observationRejectsTextFromWrongPackage() {
        assertFalse(screen("Search").containsExactText("Search", "com.other.app"))
        assertTrue(screen("Search").containsExactText("Search", "com.example.app"))
    }
}
