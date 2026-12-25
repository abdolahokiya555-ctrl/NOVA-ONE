package com.novaone.agent.core.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NovaStateMachineTest {
    @Test
    fun legalTransitionUpdatesCurrentState() {
        val machine = NovaStateMachine(NovaState.IDLE)
        val result = machine.transitionTo(NovaState.LISTENING)
        assertTrue(result.accepted)
        assertEquals(NovaState.LISTENING, machine.currentState)
    }

    @Test
    fun illegalTransitionIsRejectedWithoutChangingState() {
        val machine = NovaStateMachine(NovaState.IDLE)
        val result = machine.transitionTo(NovaState.SPEAKING)
        assertFalse(result.accepted)
        assertEquals("TRANSITION_NOT_ALLOWED", result.reason)
        assertEquals(NovaState.IDLE, machine.currentState)
    }
}
