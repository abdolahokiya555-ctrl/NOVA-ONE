package com.novaone.agent.device.accessibility

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PostconditionVerifierTest {
    private fun snapshot(
        windowId: Int = 1,
        packageName: String = "com.example.app",
        fingerprint: String = "screen-a",
        field: String? = null,
        target: AccessibilityTargetSnapshot? = null
    ) = AccessibilityWindowSnapshot(
        windowId, packageName, fingerprint, field, target,
        if (field != null) "id/editable" else null
    )

    @Test
    fun openAppRequiresExactForegroundPackage() {
        assertTrue(PostconditionVerifier.verifyOpenApp(
            "com.example.target", "com.example.target"
        ).verified)
        assertFalse(PostconditionVerifier.verifyOpenApp(
            "com.example.target", "com.example.other"
        ).verified)
        assertFalse(PostconditionVerifier.verifyOpenApp(
            "com.example.target", null
        ).verified)
    }

    @Test
    fun typeTextRequiresChangedFocusedFieldWithExactValue() {
        val before = snapshot(field = "old")
        assertTrue(PostconditionVerifier.verifyTypeText(
            before, snapshot(field = "new value"), "new value"
        ).verified)
        assertFalse(PostconditionVerifier.verifyTypeText(
            before, snapshot(field = "old"), "old"
        ).verified)
        assertFalse(PostconditionVerifier.verifyTypeText(
            before, snapshot(field = "prefix new value suffix"), "new value"
        ).verified)
        assertFalse(PostconditionVerifier.verifyTypeText(
            before, snapshot(field = "new value").copy(focusedEditableIdentity = "id/other"),
            "new value"
        ).verified)
        assertFalse(PostconditionVerifier.verifyTypeText(
            before, null, "new value"
        ).verified)
    }

    @Test
    fun clickRequiresWindowOrTargetStateChange() {
        val targetBefore = AccessibilityTargetSnapshot(
            "id/button", "Continue", null, false, false, true, true, "0,0,10,10"
        )
        val targetAfter = targetBefore.copy(isSelected = true)
        assertTrue(PostconditionVerifier.verifyClick(
            snapshot(target = targetBefore), snapshot(target = targetAfter)
        ).verified)
        assertTrue(PostconditionVerifier.verifyClick(
            snapshot(windowId = 1), snapshot(windowId = 2)
        ).verified)
        assertTrue(PostconditionVerifier.verifyClick(
            snapshot(fingerprint = "before"), snapshot(fingerprint = "after")
        ).verified)
        assertFalse(PostconditionVerifier.verifyClick(
            snapshot(target = targetBefore), snapshot(target = targetBefore)
        ).verified)
        assertFalse(PostconditionVerifier.verifyClick(
            snapshot(), null
        ).verified)
    }
}
