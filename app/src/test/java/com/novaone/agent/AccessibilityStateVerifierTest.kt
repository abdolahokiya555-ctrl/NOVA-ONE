package com.novaone.agent

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityStateVerifierTest {
    @Test
    fun unchangedWindowIsNotSuccessfulEvenWhenAccessibilityMayEmitEvents() {
        val before = AccessibilityWindowState("com.example.app", "same-tree")
        val after = AccessibilityWindowState("com.example.app", "same-tree")
        assertFalse(AccessibilityStateVerifier.hasChanged(before, after))
    }

    @Test
    fun changedAccessibleTreeIsObserved() {
        val before = AccessibilityWindowState("com.example.app", "before")
        val after = AccessibilityWindowState("com.example.app", "after")
        assertTrue(AccessibilityStateVerifier.hasChanged(before, after))
    }

    @Test
    fun changedForegroundPackageIsObserved() {
        val before = AccessibilityWindowState("com.example.first", "tree")
        val after = AccessibilityWindowState("com.example.second", "tree")
        assertTrue(AccessibilityStateVerifier.hasChanged(before, after))
    }

    @Test
    fun missingSnapshotsDoNotProduceFalseSuccess() {
        val before = AccessibilityWindowState("com.example.app", null)
        val after = AccessibilityWindowState("com.example.app", null)
        assertFalse(AccessibilityStateVerifier.hasChanged(before, after))
    }
}
