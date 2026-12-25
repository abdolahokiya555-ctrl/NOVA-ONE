package com.novaone.agent.device.accessibility

/** Typed boundary for the user-enabled Android AccessibilityService adapter. */
interface AccessibilityGateway {
    fun isServiceEnabled(): Boolean
    fun isActiveWindowReadable(): Boolean
    suspend fun perform(action: AccessibilityAction): AccessibilityOperationResult
}

enum class AccessibilityAction {
    TAP,
    TYPE_TEXT,
    SCROLL_FORWARD,
    SCROLL_BACKWARD
}

data class AccessibilityOperationResult(
    val status: AccessibilityOperationStatus,
    val code: String,
    val message: String,
    val verified: Boolean
)

enum class AccessibilityOperationStatus {
    SUCCEEDED,
    PARTIAL,
    FAILED,
    PERMISSION_REQUIRED
}
