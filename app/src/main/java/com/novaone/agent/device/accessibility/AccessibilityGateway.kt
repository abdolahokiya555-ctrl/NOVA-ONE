package com.novaone.agent.device.accessibility

sealed class AccessibilityCommand {
    data class TapText(val text: String) : AccessibilityCommand()
    data class SetFocusedText(val text: String) : AccessibilityCommand()
    data class Scroll(val forward: Boolean) : AccessibilityCommand()
    data class GlobalAction(val action: GlobalAccessibilityAction) : AccessibilityCommand()
}

enum class GlobalAccessibilityAction { BACK, HOME, RECENTS, NOTIFICATIONS, QUICK_SETTINGS, LOCK_SCREEN, POWER_DIALOG }
enum class AccessibilityVerification { VERIFIED_SUCCESS, UNVERIFIED, FAILED, PERMISSION_REQUIRED }

data class AccessibilityOperationResult(
    val verification: AccessibilityVerification,
    val code: String,
    val message: String,
    val recoverable: Boolean,
    val timestamp: Long,
    val evidence: Map<String, String> = emptyMap()
) {
    init {
        require(code.isNotBlank())
        require(message.isNotBlank())
        require(timestamp > 0L)
        require(verification != AccessibilityVerification.VERIFIED_SUCCESS || evidence.isNotEmpty())
    }
}

interface AccessibilityGateway {
    fun isServiceEnabled(): Boolean
    suspend fun execute(command: AccessibilityCommand): AccessibilityOperationResult
    suspend fun awaitForegroundPackage(packageName: String, timeoutMs: Long = 2500L): AccessibilityOperationResult
}
