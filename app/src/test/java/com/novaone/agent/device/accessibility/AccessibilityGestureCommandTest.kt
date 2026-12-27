package com.novaone.agent.device.accessibility

import org.junit.Assert.assertEquals
import org.junit.Test

class AccessibilityGestureCommandTest {
    @Test fun normalizedTapCoordinatesAreAccepted() {
        val command = AccessibilityCommand.TapPoint(0.5f, 0.25f)
        assertEquals(0.5f, command.x)
        assertEquals(0.25f, command.y)
    }

    @Test(expected = IllegalArgumentException::class)
    fun tapOutsideScreenIsRejected() {
        AccessibilityCommand.TapPoint(1.2f, 0.5f)
    }

    @Test fun swipeDurationAndCoordinatesAreBounded() {
        val command = AccessibilityCommand.Swipe(0.1f, 0.8f, 0.9f, 0.2f, 650L)
        assertEquals(650L, command.durationMs)
    }

    @Test(expected = IllegalArgumentException::class)
    fun swipeWithOutOfRangeCoordinatesIsRejected() {
        AccessibilityCommand.Swipe(0f, 0f, 2f, 1f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun excessivelyLongSwipeIsRejected() {
        AccessibilityCommand.Swipe(0f, 0f, 1f, 1f, 9000L)
    }
}
