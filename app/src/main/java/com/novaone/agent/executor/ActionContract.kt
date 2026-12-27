package com.novaone.agent.executor

enum class NovaAction { OPEN_APP, OPEN_URL, OPEN_SYSTEM_PAGE, ACCESSIBILITY_TAP, ACCESSIBILITY_TAP_POINT, ACCESSIBILITY_SWIPE, ACCESSIBILITY_TYPE, ACCESSIBILITY_SCROLL_FORWARD, ACCESSIBILITY_SCROLL_BACKWARD, GLOBAL_BACK, GLOBAL_HOME, GLOBAL_RECENTS, GLOBAL_NOTIFICATIONS, GLOBAL_QUICK_SETTINGS, GLOBAL_LOCK_SCREEN, GLOBAL_POWER_DIALOG }

data class NovaCommand(
    val commandId: String,
    val intent: String,
    val action: NovaAction,
    val params: Map<String, String>,
    val requiresConfirmation: Boolean,
    val fallback: String? = null
) {
    init {
        require(commandId.isNotBlank()) { "commandId must not be blank" }
        require(intent.isNotBlank()) { "intent must not be blank" }
        require(params.keys.none(String::isBlank)) { "parameter keys must not be blank" }
    }
}

enum class ActionStatus { VERIFIED_SUCCESS, UNVERIFIED, FAILED, PERMISSION_REQUIRED, CONFIRMATION_REQUIRED }

data class ActionFailure(val code: String, val message: String, val recoverable: Boolean, val timestamp: Long) {
    init { require(code.isNotBlank()); require(message.isNotBlank()); require(timestamp > 0L) }
}

data class ActionResult(
    val commandId: String,
    val status: ActionStatus,
    val code: String,
    val message: String,
    val recoverable: Boolean,
    val timestamp: Long,
    val evidence: Map<String, String> = emptyMap()
) {
    init {
        require(commandId.isNotBlank())
        require(code.isNotBlank())
        require(message.isNotBlank())
        require(timestamp > 0L)
        require(status != ActionStatus.VERIFIED_SUCCESS || evidence.isNotEmpty()) {
            "Verified success must include evidence"
        }
    }
}

interface ActionExecutor { suspend fun execute(command: NovaCommand): ActionResult }
