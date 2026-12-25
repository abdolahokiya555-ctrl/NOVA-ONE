package com.novaone.agent.executor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionContractTest {
    @Test
    fun verifiedSuccessRequiresEvidence() {
        val result = ActionResult("cmd-1", ActionStatus.VERIFIED_SUCCESS, "POSTCONDITION_OK",
            "Observed expected window change.", true, 100L, mapOf("windowId" to "7"))
        assertEquals(ActionStatus.VERIFIED_SUCCESS, result.status)
        assertTrue(result.evidence.isNotEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun verifiedSuccessWithoutEvidenceIsRejected() {
        ActionResult("cmd-2", ActionStatus.VERIFIED_SUCCESS, "OK", "No proof", true, 100L)
    }

    @Test
    fun failedAndUnverifiedAreDistinctStatuses() {
        assertFalse(ActionStatus.FAILED == ActionStatus.UNVERIFIED)
        assertEquals(ActionStatus.UNVERIFIED, ActionStatus.valueOf("UNVERIFIED"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun blankCommandIdIsRejected() {
        NovaCommand("", "open app", NovaAction.OPEN_APP, mapOf("package" to "x.y"), false)
    }
}
