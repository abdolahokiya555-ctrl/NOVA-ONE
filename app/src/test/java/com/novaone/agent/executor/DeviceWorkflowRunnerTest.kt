package com.novaone.agent.executor

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceWorkflowRunnerTest {
    private class FakeExecutor(private val results: List<ActionResult>) : ActionExecutor {
        val executed = mutableListOf<String>()
        override suspend fun execute(command: NovaCommand): ActionResult {
            executed += command.intent
            return results[executed.lastIndex]
        }
    }

    private fun result(id: String, status: ActionStatus) = ActionResult(
        commandId = id,
        status = status,
        code = status.name,
        message = "test",
        recoverable = false,
        timestamp = 100L + id.length,
        evidence = if (status == ActionStatus.VERIFIED_SUCCESS) mapOf("verified" to "true") else emptyMap()
    )

    private fun plan() = DeviceWorkflowPlan(
        "test workflow",
        listOf("one", "two", "three").mapIndexed { index, name ->
            NovaCommand(name, name, NovaAction.OPEN_APP, mapOf("label" to name), false)
        }
    )

    @Test
    fun executesStepsInOrderWhenEveryStepIsVerified() = runBlocking {
        val commands = plan()
        val executor = FakeExecutor(commands.steps.map { result(it.commandId, ActionStatus.VERIFIED_SUCCESS) })
        val observed = mutableListOf<Int>()
        val outcome = DeviceWorkflowRunner(executor, 0L).execute(commands) { index, _, _ -> observed += index }
        assertTrue(outcome.completed)
        assertEquals(null, outcome.stoppedAtIndex)
        assertEquals(listOf("one", "two", "three"), executor.executed)
        assertEquals(listOf(0, 1, 2), observed)
    }

    @Test
    fun stopsImmediatelyWhenAnyStepIsNotVerified() = runBlocking {
        val commands = plan()
        val executor = FakeExecutor(listOf(
            result("one", ActionStatus.VERIFIED_SUCCESS),
            result("two", ActionStatus.UNVERIFIED),
            result("three", ActionStatus.VERIFIED_SUCCESS)
        ))
        val outcome = DeviceWorkflowRunner(executor, 0L).execute(commands)
        assertFalse(outcome.completed)
        assertEquals(1, outcome.stoppedAtIndex)
        assertEquals(listOf("one", "two"), executor.executed)
        assertEquals(2, outcome.stepResults.size)
    }
}
