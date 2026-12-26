package com.novaone.agent

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

enum class TaskState { PENDING, RUNNING, SUCCEEDED, FAILED, SKIPPED, CANCELLED }

enum class DeviceAction {
    LAUNCH_APP, INSPECT_WINDOW, CLICK_LABEL, SET_FOCUSED_TEXT,
    SCROLL_FORWARD, SCROLL_BACKWARD, SWIPE, GO_BACK, WAIT_FOR_STATE, PRESS_IME_ACTION
}

data class TaskStep(
    val id: String,
    val title: String,
    val action: DeviceAction,
    val argument: String = "",
    val dependsOn: List<String> = emptyList(),
    val successCondition: String,
    val timeoutMs: Long = 15_000,
    val retryLimit: Int = 0,
    val requiresConfirmation: Boolean = false,
    val idempotencyKey: String = id
)

data class TaskPlan(
    val id: String,
    val request: String,
    val steps: List<TaskStep>
)

data class RuntimeCheck(val succeeded: Boolean, val detail: String)

data class StepResult(
    val stepId: String,
    val state: TaskState,
    val attempts: Int,
    val detail: String
)

data class TaskExecutionResult(
    val planId: String,
    val state: TaskState,
    val steps: List<StepResult>
)

interface TaskActionRuntime {
    suspend fun confirm(step: TaskStep): Boolean
    suspend fun checkPrecondition(step: TaskStep): RuntimeCheck
    suspend fun perform(step: TaskStep): RuntimeCheck
    suspend fun verify(step: TaskStep): RuntimeCheck
}

/** Validates model-produced plans before any Android side effect is allowed. */
object TaskPlanValidator {
    private val idPattern = Regex("[A-Za-z0-9_-]{1,64}")

    fun validate(plan: TaskPlan): List<String> {
        val errors = mutableListOf<String>()
        if (!idPattern.matches(plan.id)) errors += "Invalid plan id"
        if (plan.request.isBlank() || plan.request.length > 2_000) errors += "Request must contain 1..2000 characters"
        if (plan.steps.isEmpty() || plan.steps.size > 30) errors += "Plan must contain 1..30 steps"

        val seen = mutableSetOf<String>()
        val idempotencyKeys = mutableSetOf<String>()
        val positions = mutableMapOf<String, Int>()
        plan.steps.forEachIndexed { index, step ->
            if (!idPattern.matches(step.id)) errors += "Invalid step id: ${step.id}"
            if (!seen.add(step.id)) errors += "Duplicate step id: ${step.id}"
            positions[step.id] = index
            if (step.title.isBlank() || step.title.length > 160) errors += "Invalid title: ${step.id}"
            if (step.successCondition.isBlank() || step.successCondition.length > 200) errors += "Invalid success condition: ${step.id}"
            if (step.argument.length > 1_000) errors += "Argument too long: ${step.id}"
            if (step.action == DeviceAction.CLICK_LABEL &&
                DeviceActionRiskPolicy.requiresConfirmation(step.action, step.argument) &&
                !step.requiresConfirmation
            ) {
                errors += "Sensitive action must require confirmation: ${step.id}"
            }
            if (step.timeoutMs !in 1_000L..60_000L) errors += "Timeout out of range: ${step.id}"
            if (step.retryLimit !in 0..2) errors += "Retry limit out of range: ${step.id}"
            if (step.dependsOn.size > 30) errors += "Too many dependencies: ${step.id}"
            if (step.idempotencyKey.isBlank() || step.idempotencyKey.length > 128) {
                errors += "Invalid idempotency key: ${step.id}"
            } else if (!idempotencyKeys.add(step.idempotencyKey)) {
                errors += "Duplicate idempotency key: ${step.idempotencyKey}"
            }

            when (step.action) {
                DeviceAction.LAUNCH_APP -> if (step.argument.isBlank()) errors += "Launch target is missing: ${step.id}"
                DeviceAction.CLICK_LABEL -> if (step.argument.isBlank() || step.argument.length > 80) errors += "Invalid click label: ${step.id}"
                DeviceAction.SET_FOCUSED_TEXT -> if (step.argument.isBlank() || step.argument.length > 500) errors += "Invalid text value: ${step.id}"
                DeviceAction.SWIPE -> if (step.argument !in setOf("up", "down", "left", "right")) errors += "Invalid swipe direction: ${step.id}"
                DeviceAction.WAIT_FOR_STATE -> if (step.argument.isBlank() || step.argument.length > 120) errors += "Invalid wait condition: ${step.id}"
                DeviceAction.INSPECT_WINDOW,
                DeviceAction.SCROLL_FORWARD,
                DeviceAction.SCROLL_BACKWARD,
                DeviceAction.GO_BACK,
                DeviceAction.PRESS_IME_ACTION -> Unit
            }
            if (step.retryLimit > 0 && step.action !in setOf(
                    DeviceAction.INSPECT_WINDOW,
                    DeviceAction.WAIT_FOR_STATE,
                    DeviceAction.LAUNCH_APP
                )) {
                errors += "Retries are unsafe for non-idempotent action ${step.action} in ${step.id}"
            }
        }
        plan.steps.forEachIndexed { index, step ->
            step.dependsOn.forEach { dependency ->
                val dependencyIndex = positions[dependency]
                if (dependencyIndex == null) errors += "Unknown dependency $dependency in ${step.id}"
                else if (dependencyIndex >= index) errors += "Dependency must precede ${step.id}: $dependency"
            }
            if (step.dependsOn.distinct().size != step.dependsOn.size) {
                errors += "Duplicate dependency in ${step.id}"
            }
        }
        return errors.distinct()
    }
}

/**
 * Sequential executor. It never interprets action arguments as code; all effects
 * go through a reviewed runtime implementation and every step is verified.
 */
class TaskPlanExecutor(
    private val coordinator: ExecutionCoordinator,
    private val runtime: TaskActionRuntime
) {
    suspend fun execute(
        plan: TaskPlan,
        onProgress: (step: TaskStep, state: TaskState, detail: String) -> Unit = { _, _, _ -> }
    ): TaskExecutionResult {
        val validationErrors = TaskPlanValidator.validate(plan)
        require(validationErrors.isEmpty()) { validationErrors.joinToString("; ") }

        return coordinator.execute("plan:${plan.id}") {
            val results = mutableListOf<StepResult>()
            val completed = mutableSetOf<String>()
            var terminalState = TaskState.SUCCEEDED

            // Collect every required approval before the first side effect. This keeps
            // confirmation dialogs in NOVA's foreground before launching another app.
            for (step in plan.steps.filter { it.requiresConfirmation }) {
                onProgress(step, TaskState.RUNNING, "بانتظار موافقتك")
                val confirmed = try {
                    withTimeout(60_000L) { runtime.confirm(step) }
                } catch (_: TimeoutCancellationException) {
                    results += StepResult(step.id, TaskState.CANCELLED, 0, "Confirmation timed out")
                    onProgress(step, TaskState.CANCELLED, "انتهت مهلة التأكيد")
                    terminalState = TaskState.CANCELLED
                    break
                }
                if (!confirmed) {
                    results += StepResult(step.id, TaskState.CANCELLED, 0, "User did not confirm")
                    onProgress(step, TaskState.CANCELLED, "تم إلغاء الخطوة")
                    terminalState = TaskState.CANCELLED
                    break
                }
            }
            if (terminalState == TaskState.CANCELLED) {
                return@execute TaskExecutionResult(plan.id, terminalState, results)
            }

            for (step in plan.steps) {
                if (step.dependsOn.any { it !in completed }) {
                    results += StepResult(step.id, TaskState.SKIPPED, 0, "Dependency did not succeed")
                    terminalState = TaskState.FAILED
                    break
                }

                onProgress(step, TaskState.RUNNING, "جاري التنفيذ والتحقق")
                var attempts = 0
                var result: StepResult? = null
                while (attempts <= step.retryLimit) {
                    attempts++
                    try {
                        result = withTimeout(step.timeoutMs) {
                            val precondition = runtime.checkPrecondition(step)
                            if (!precondition.succeeded) {
                                StepResult(step.id, TaskState.FAILED, attempts, "Precondition: ${precondition.detail}")
                            } else {
                                val action = runtime.perform(step)
                                if (!action.succeeded) {
                                    StepResult(step.id, TaskState.FAILED, attempts, "Action: ${action.detail}")
                                } else {
                                    val verification = runtime.verify(step)
                                    if (verification.succeeded) {
                                        StepResult(step.id, TaskState.SUCCEEDED, attempts, verification.detail)
                                    } else {
                                        StepResult(step.id, TaskState.FAILED, attempts, "Verification: ${verification.detail}")
                                    }
                                }
                            }
                        }
                        if (result.state == TaskState.SUCCEEDED) break
                        if (attempts > step.retryLimit || result.detail.startsWith("Precondition:")) break
                    } catch (timeout: TimeoutCancellationException) {
                        result = StepResult(step.id, TaskState.FAILED, attempts, "Timeout after ${step.timeoutMs} ms")
                        if (attempts > step.retryLimit) break
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        result = StepResult(step.id, TaskState.FAILED, attempts, failure.message ?: failure::class.java.simpleName)
                        if (attempts > step.retryLimit) break
                    }
                }

                val finalResult = result ?: StepResult(step.id, TaskState.FAILED, attempts, "No result")
                results += finalResult
                onProgress(step, finalResult.state, finalResult.detail)
                if (finalResult.state != TaskState.SUCCEEDED) {
                    terminalState = TaskState.FAILED
                    break
                }
                completed += step.id
            }

            TaskExecutionResult(plan.id, terminalState, results)
        }
    }
}
