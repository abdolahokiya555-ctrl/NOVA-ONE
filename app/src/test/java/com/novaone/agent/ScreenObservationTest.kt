package com.novaone.agent

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenObservationTest {
    @Test
    fun matchesVisibleTextIgnoringCaseAndWhitespace() {
        val observation = ScreenObservation(
            packageName = "com.example.app",
            capturedAtMillis = 1L,
            screenshotAvailable = true,
            elements = listOf(ScreenTextElement("  Sign   in ", 10, 20, 100, 40, "ocr-latin"))
        )
        assertTrue(observation.containsExactText("sign in"))
        assertFalse(observation.containsExactText("sign"))
    }

    @Test
    fun emptyOrBlankTargetNeverMatches() {
        val observation = ScreenObservation(null, 1L, false, emptyList())
        assertFalse(observation.containsExactText(""))
        assertFalse(observation.containsExactText("Home"))
    }
}
