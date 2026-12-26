package com.novaone.agent

/**
 * A short-lived semantic snapshot of the accessible foreground window.
 * The fingerprint is a digest only; it must never contain raw screen text.
 */
internal data class AccessibilityWindowState(
    val packageName: String?,
    val fingerprint: String?
)

internal object AccessibilityStateVerifier {
    /**
     * Accessibility event counters are deliberately not accepted here:
     * an event can fire even when a requested action had no visible effect.
     */
    fun hasChanged(
        before: AccessibilityWindowState,
        after: AccessibilityWindowState
    ): Boolean {
        val packageChanged = !before.packageName.isNullOrBlank() &&
            !after.packageName.isNullOrBlank() &&
            before.packageName != after.packageName
        val treeChanged = !before.fingerprint.isNullOrBlank() &&
            !after.fingerprint.isNullOrBlank() &&
            before.fingerprint != after.fingerprint
        return packageChanged || treeChanged
    }
}
