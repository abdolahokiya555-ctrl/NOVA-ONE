package com.novaone.agent.autonomy

import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException

enum class ToolRisk { READ_ONLY, REVERSIBLE, PRIVATE_DATA, EXTERNAL_SIDE_EFFECT, FILE_EXPORT, DESTRUCTIVE }

data class ToolSpec(
    val id: String,
    val description: String,
    val risk: ToolRisk = ToolRisk.READ_ONLY,
    val inputSchema: Map<String, String> = emptyMap()
) {
    init {
        require(id.matches(Regex("[a-z][a-z0-9_.-]{1,79}")))
        require(description.isNotBlank())
    }
}

data class ToolCall(val callId: String, val toolId: String, val arguments: Map<String, String>) {
    init { require(callId.isNotBlank()); require(toolId.isNotBlank()) }
}

data class ToolOutcome(
    val success: Boolean,
    val verified: Boolean,
    val summary: String,
    val evidence: Map<String, String> = emptyMap(),
    val recoverable: Boolean = false
) {
    init {
        require(summary.isNotBlank())
        require(!verified || (success && evidence.isNotEmpty())) {
            "A verified result must be successful and include evidence."
        }
    }
}

interface NovaTool {
    val spec: ToolSpec
    suspend fun execute(arguments: Map<String, String>, context: ToolExecutionContext): ToolOutcome
}

data class ToolExecutionContext(
    val taskId: String,
    val goal: String,
    val step: Int,
    val cancellation: AtomicBoolean
)

class ToolRegistry {
    private val tools = LinkedHashMap<String, NovaTool>()

    @Synchronized
    fun register(tool: NovaTool) {
        require(tools.putIfAbsent(tool.spec.id, tool) == null) {
            "Tool already registered: ${tool.spec.id}"
        }
    }

    @Synchronized
    fun replace(tool: NovaTool) { tools[tool.spec.id] = tool }

    @Synchronized
    fun unregister(id: String): Boolean = tools.remove(id) != null

    @Synchronized
    fun find(id: String): NovaTool? = tools[id]

    @Synchronized
    fun specifications(): List<ToolSpec> = tools.values.map { it.spec }
}

data class ModelTurn(
    val assistantMessage: String = "",
    val toolCalls: List<ToolCall> = emptyList(),
    val finished: Boolean = false
)

data class ToolFeedback(
    val callId: String,
    val toolId: String,
    val success: Boolean,
    val verified: Boolean,
    val summary: String,
    val evidence: Map<String, String> = emptyMap()
)

data class AgentTurnContext(
    val taskId: String,
    val goal: String,
    val step: Int,
    val previousFeedback: List<ToolFeedback>,
    val previousAssistantMessage: String
)

interface NovaToolCallingModel {
    suspend fun nextTurn(context: AgentTurnContext, availableTools: List<ToolSpec>): ModelTurn
}

enum class ConsentDecision { DENY, ALLOW_ONCE, ALLOW_FOR_TASK }

interface ToolConsentGate {
    suspend fun approve(spec: ToolSpec, call: ToolCall, goal: String): ConsentDecision
}

interface TaskCheckpointStore {
    suspend fun save(checkpoint: TaskCheckpoint)
}

data class TaskCheckpoint(
    val taskId: String,
    val goal: String,
    val step: Int,
    val status: TaskStatus,
    val transcript: List<ToolFeedback>,
    val updatedAtMillis: Long
)

enum class TaskStatus {
    RUNNING, WAITING_FOR_CONSENT, CONSENT_DENIED, COMPLETED,
    NEEDS_ATTENTION, CANCELLED, STEP_LIMIT_REACHED
}

data class AgentRunResult(
    val taskId: String,
    val status: TaskStatus,
    val finalMessage: String,
    val feedback: List<ToolFeedback>,
    val stepsExecuted: Int
)

class AutonomousAgentRuntime(
    private val model: NovaToolCallingModel,
    private val registry: ToolRegistry,
    private val consentGate: ToolConsentGate,
    private val checkpoints: TaskCheckpointStore,
    private val maxSteps: Int = 12,
    private val requireToolExecution: Boolean = true
) {
    init { require(maxSteps in 1..64) }

    suspend fun run(
        taskId: String,
        goal: String,
        cancellation: AtomicBoolean = AtomicBoolean(false)
    ): AgentRunResult {
        require(taskId.isNotBlank() && goal.isNotBlank())
        val feedback = mutableListOf<ToolFeedback>()
        val seenCallIds = mutableSetOf<String>()
        val approvedRisksForTask = mutableSetOf<ToolRisk>()
        var assistantMessage = ""
        var step = 0

        suspend fun checkpoint(status: TaskStatus) {
            checkpoints.save(TaskCheckpoint(taskId, goal, step, status, feedback.toList(), System.currentTimeMillis()))
        }

        while (step < maxSteps) {
            if (cancellation.get()) {
                checkpoint(TaskStatus.CANCELLED)
                return AgentRunResult(taskId, TaskStatus.CANCELLED, assistantMessage, feedback, step)
            }

            val turn = try {
                model.nextTurn(
                    AgentTurnContext(taskId, goal, step, feedback.toList(), assistantMessage),
                    registry.specifications()
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                assistantMessage = "Model planning failed: ${error.message ?: error.javaClass.simpleName}"
                checkpoint(TaskStatus.NEEDS_ATTENTION)
                return AgentRunResult(taskId, TaskStatus.NEEDS_ATTENTION, assistantMessage, feedback, step)
            }

            if (cancellation.get()) {
                checkpoint(TaskStatus.CANCELLED)
                return AgentRunResult(taskId, TaskStatus.CANCELLED, assistantMessage, feedback, step)
            }
            if (turn.assistantMessage.isNotBlank()) assistantMessage = turn.assistantMessage
            if (turn.toolCalls.isEmpty()) {
                val lastToolResult = feedback.lastOrNull()
                val hasRequiredEvidence = !requireToolExecution || feedback.any { it.success && it.verified }
                val finalFeedbackSucceeded = lastToolResult?.success != false
                val hasVerifiedFinalAction = if (!requireToolExecution && lastToolResult == null) true
                    else lastToolResult?.verified == true && finalFeedbackSucceeded
                val status = if (turn.finished && hasRequiredEvidence && hasVerifiedFinalAction) {
                    TaskStatus.COMPLETED
                } else TaskStatus.NEEDS_ATTENTION
                checkpoint(status)
                return AgentRunResult(taskId, status, assistantMessage, feedback, step)
            }

            for (call in turn.toolCalls.take(1)) {
                if (cancellation.get()) break
                step++
                if (!seenCallIds.add(call.callId)) {
                    feedback += ToolFeedback(call.callId, call.toolId, false, false, "Rejected duplicate tool-call id.")
                    continue
                }
                val tool = registry.find(call.toolId)
                if (tool == null) {
                    feedback += ToolFeedback(call.callId, call.toolId, false, false, "Unknown tool. Discover or register this capability first.")
                    continue
                }
                val spec = tool.spec
                val unexpectedArguments = call.arguments.keys - spec.inputSchema.keys
                if (unexpectedArguments.isNotEmpty()) {
                    feedback += ToolFeedback(
                        call.callId, call.toolId, false, false,
                        "Rejected unsupported arguments: ${unexpectedArguments.joinToString()}"
                    )
                    continue
                }
                if (spec.risk in setOf(ToolRisk.PRIVATE_DATA, ToolRisk.EXTERNAL_SIDE_EFFECT, ToolRisk.FILE_EXPORT, ToolRisk.DESTRUCTIVE) &&
                    spec.risk !in approvedRisksForTask
                ) {
                    when (consentGate.approve(spec, call, goal)) {
                        ConsentDecision.DENY -> {
                            checkpoint(TaskStatus.CONSENT_DENIED)
                            return AgentRunResult(taskId, TaskStatus.CONSENT_DENIED, "User declined: ${spec.description}", feedback, step)
                        }
                        ConsentDecision.ALLOW_ONCE -> Unit
                        ConsentDecision.ALLOW_FOR_TASK -> approvedRisksForTask += spec.risk
                    }
                }

                val outcome = try {
                    tool.execute(call.arguments, ToolExecutionContext(taskId, goal, step, cancellation))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    ToolOutcome(false, false, error.message ?: error.javaClass.simpleName, recoverable = true)
                }
                feedback += ToolFeedback(call.callId, call.toolId, outcome.success, outcome.verified, outcome.summary, outcome.evidence)
                checkpoint(TaskStatus.RUNNING)
                if (step >= maxSteps) break
            }
            turn.toolCalls.drop(1).forEach { deferred ->
                feedback += ToolFeedback(
                    deferred.callId, deferred.toolId, false, false,
                    "Deferred: NOVA executes one tool per observation cycle; this call was not executed."
                )
            }
        }

        checkpoint(TaskStatus.STEP_LIMIT_REACHED)
        return AgentRunResult(taskId, TaskStatus.STEP_LIMIT_REACHED, "Step limit reached; task paused safely for replanning.", feedback, step)
    }
}
