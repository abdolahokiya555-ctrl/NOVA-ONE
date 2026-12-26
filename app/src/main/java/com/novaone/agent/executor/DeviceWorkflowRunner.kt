package com.novaone.agent.executor

import kotlinx.coroutines.delay

data class DeviceWorkflowResult(
    val stepResults: List<ActionResult>,
    val completed: Boolean,
    val stoppedAtIndex: Int? = null
) {
    init {
        require(completed == (stoppedAtIndex == null))
        require(stepResults.isNotEmpty())
        require(stoppedAtIndex == null || stoppedAtIndex in stepResults.indices)
    }
}

/**
 * Executes an already-confirmed workflow in order. A step is considered complete
 * only when the executor returns VERIFIED_SUCCESS; ambiguous outcomes stop the run.
 */
class DeviceWorkflowRunner(
    private val executor: ActionExecutor,
    private val delayBetweenStepsMs: Long = 500L
) {
    init { require(delayBetweenStepsMs >= 0L) }

    suspend fun execute(
        plan: DeviceWorkflowPlan,
        onStep: suspend (index: Int, command: NovaCommand, result: ActionResult) -> Unit = { _, _, _ -> }
    ): DeviceWorkflowResult {
        val results = mutableListOf<ActionResult>()
        for ((index, command) in plan.steps.withIndex()) {
            val result = executor.execute(command)
            results += result
            onStep(index, command, result)
            if (result.status != ActionStatus.VERIFIED_SUCCESS) {
                return DeviceWorkflowResult(results.toList(), completed = false, stoppedAtIndex = index)
            }
            if (index < plan.steps.lastIndex && delayBetweenStepsMs > 0L) {
                delay(delayBetweenStepsMs)
            }
        }
        return DeviceWorkflowResult(results.toList(), completed = true)
    }
}
