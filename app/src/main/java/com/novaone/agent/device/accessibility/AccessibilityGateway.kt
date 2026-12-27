package com.novaone.agent.device.accessibility

sealed class AccessibilityCommand {
    data class TapText(val text: String) : AccessibilityCommand()
    data class TapPoint(val x: Float, val y: Float) : AccessibilityCommand() {
        init { require(x in 0f..1f && y in 0f..1f) }
    }
    data class Swipe(val startX: Float, val startY: Float, val endX: Float, val endY: Float, val durationMs: Long = 450L) : AccessibilityCommand() {
        init { require(startX in 0f..1f && startY in 0f..1f && endX in 0f..1f && endY in 0f..1f && durationMs in 100L..2000L) }
    }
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
