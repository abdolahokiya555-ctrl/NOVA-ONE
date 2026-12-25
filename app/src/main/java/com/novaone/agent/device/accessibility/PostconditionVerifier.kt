package com.novaone.agent.device.accessibility

/**
 * Immutable, privacy-minimized observations used to prove an action's postcondition.
 * Text values are held only for the duration of one command and must not be logged.
 */
data class AccessibilityWindowSnapshot(
    val windowId: Int,
    val packageName: String,
    val windowFingerprint: String,
    val focusedEditableText: String? = null,
    val target: AccessibilityTargetSnapshot? = null,
    val focusedEditableIdentity: String? = null
)

data class AccessibilityTargetSnapshot(
    val viewId: String?,
    val text: String?,
    val contentDescription: String?,
    val isChecked: Boolean,
    val isSelected: Boolean,
    val isEnabled: Boolean,
    val isVisibleToUser: Boolean,
    val bounds: String
)

data class PostconditionDecision(
    val verified: Boolean,
    val code: String,
    val message: String,
    val evidence: Map<String, String> = emptyMap()
)

object PostconditionVerifier {
    fun verifyOpenApp(expectedPackage: String, actualPackage: String?): PostconditionDecision {
        if (expectedPackage.isBlank()) {
            return PostconditionDecision(false, "EXPECTED_PACKAGE_MISSING",
                "The expected application package is missing.")
        }
        val actual = actualPackage.orEmpty()
        return if (actual.equals(expectedPackage, ignoreCase = true)) {
            PostconditionDecision(true, "FOREGROUND_PACKAGE_MATCHED",
                "The expected application package is the active foreground window.",
                mapOf("expectedPackage" to expectedPackage, "actualPackage" to actual))
        } else {
            PostconditionDecision(false, "FOREGROUND_PACKAGE_NOT_MATCHED",
                "The expected application is not yet the active foreground window.",
                mapOf("expectedPackage" to expectedPackage, "actualPackage" to actual))
        }
    }

    fun verifyTypeText(
        before: AccessibilityWindowSnapshot,
        after: AccessibilityWindowSnapshot?,
        expectedText: String
    ): PostconditionDecision {
        if (expectedText.isEmpty()) {
            return PostconditionDecision(false, "TYPE_TEXT_EMPTY",
                "An empty text value cannot prove a text-entry operation.")
        }
        val actual = after?.focusedEditableText
        val previous = before.focusedEditableText
        val sameFocusedField = after != null &&
            before.windowId == after.windowId &&
            before.packageName.equals(after.packageName, ignoreCase = true) &&
            before.focusedEditableIdentity != null &&
            before.focusedEditableIdentity == after.focusedEditableIdentity
        val verified = sameFocusedField && actual != null &&
            actual == expectedText && actual != previous
        return if (verified) {
            PostconditionDecision(true, "FOCUSED_FIELD_VALUE_CHANGED",
                "The focused editable field changed to the requested value.",
                mapOf("beforeLength" to (previous?.length ?: -1).toString(),
                    "afterLength" to actual.length.toString(),
                    "valueMatched" to "true"))
        } else {
            PostconditionDecision(false, "FOCUSED_FIELD_CHANGE_NOT_PROVEN",
                "The focused field's value did not demonstrably change to the requested value.",
                mapOf("beforeAvailable" to (previous != null).toString(),
                    "afterAvailable" to (actual != null).toString(),
                    "sameFocusedField" to sameFocusedField.toString(),
                    "afterMatchesRequested" to (actual == expectedText).toString()))
        }
    }

    fun verifyClick(
        before: AccessibilityWindowSnapshot,
        after: AccessibilityWindowSnapshot?
    ): PostconditionDecision {
        if (after == null) {
            return PostconditionDecision(false, "CLICK_POST_STATE_UNAVAILABLE",
                "No readable post-click window was available.")
        }
        val windowChanged = before.windowId != after.windowId ||
            !before.packageName.equals(after.packageName, ignoreCase = true) ||
            before.windowFingerprint != after.windowFingerprint
        val targetChanged = targetStateChanged(before.target, after.target)
        val verified = windowChanged || targetChanged
        return if (verified) {
            PostconditionDecision(true, "CLICK_STATE_CHANGE_OBSERVED",
                "A window transition or target-element state change was observed.",
                mapOf("windowChanged" to windowChanged.toString(),
                    "targetStateChanged" to targetChanged.toString(),
                    "beforePackage" to before.packageName,
                    "afterPackage" to after.packageName))
        } else {
            PostconditionDecision(false, "CLICK_STATE_CHANGE_NOT_PROVEN",
                "The click was accepted, but neither the window nor the target element showed a verifiable state change.")
        }
    }

    private fun targetStateChanged(
        before: AccessibilityTargetSnapshot?,
        after: AccessibilityTargetSnapshot?
    ): Boolean {
        if (before == null || after == null) return before != after
        return before.text != after.text ||
            before.contentDescription != after.contentDescription ||
            before.isChecked != after.isChecked ||
            before.isSelected != after.isSelected ||
            before.isEnabled != after.isEnabled ||
            before.isVisibleToUser != after.isVisibleToUser
    }
}
