package com.novaone.agent.executor

/**
 * Parsed, validated command envelope. params are strings in schema v1 to keep
 * tool arguments deterministic until typed parameter objects are introduced.
 */
data class NovaCommand(
    val intent: String,
    val action: String,
    val params: Map<String, String>,
    val requiresConfirmation: Boolean,
    val fallback: String?
)

enum class ActionStatus {
    SUCCEEDED,
    PARTIAL,
    FAILED,
    PERMISSION_REQUIRED
}

data class ActionResult(
    val commandId: String,
    val status: ActionStatus,
    val code: String,
    val message: String,
    val startedAtEpochMs: Long,
    val finishedAtEpochMs: Long,
    val evidence: Map<String, String> = emptyMap()
) {
    init {
        require(commandId.isNotBlank()) { "commandId must not be blank" }
        require(code.isNotBlank()) { "code must not be blank" }
        require(message.isNotBlank()) { "message must not be blank" }
        require(finishedAtEpochMs >= startedAtEpochMs) {
            "finishedAtEpochMs must be >= startedAtEpochMs"
        }
    }
}

interface ActionExecutor {
    suspend fun execute(command: NovaCommand): ActionResult
}
