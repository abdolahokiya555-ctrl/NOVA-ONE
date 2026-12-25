package com.novaone.agent.executor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Test

class NovaCommandFactoryTest {
    @Test
    fun mapsTapCommandToTypedAccessibilityAction() {
        val command = NovaCommandFactory.fromDeviceActionSpec("id-1", "tap:Settings")
        assertEquals(NovaAction.ACCESSIBILITY_TAP, command?.action)
        assertEquals("Settings", command?.params?.get("text"))
        assertFalse(command?.requiresConfirmation ?: true)
    }

    @Test
    fun mapsMissingApplicationToOpenAppIntent() {
        val command = NovaCommandFactory.fromDeviceActionSpec("id-2", "launch:app-that-is-not-installed")
        assertEquals(NovaAction.OPEN_APP, command?.action)
        assertEquals("app-that-is-not-installed", command?.params?.get("label"))
    }

    @Test
    fun rejectsEmptyTapTarget() {
        assertNull(NovaCommandFactory.fromDeviceActionSpec("id-3", "tap:"))
    }

    @Test
    fun rejectsUnknownLegacyAction() {
        assertNull(NovaCommandFactory.fromDeviceActionSpec("id-4", "format:device"))
    }
}
