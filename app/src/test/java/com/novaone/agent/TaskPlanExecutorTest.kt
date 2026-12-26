package com.novaone.agent

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class TaskPlanExecutorTest {
    private class FakeRuntime(
        private val failingVerifications: MutableMap<String, Int> = mutableMapOf(),
        private val confirmed: Boolean = true
    ) : TaskActionRuntime {
        val performed = mutableListOf<String>()
        override suspend fun confirm(step: TaskStep) = confirmed
        override suspend fun checkPrecondition(step: TaskStep) = RuntimeCheck(true, "ready")
        override suspend fun perform(step: TaskStep): RuntimeCheck {
            performed += step.id
            return RuntimeCheck(true, "performed")
        }
        override suspend fun verify(step: TaskStep): RuntimeCheck {
            val remaining = failingVerifications[step.id] ?: 0
            if (remaining > 0) {
                failingVerifications[step.id] = remaining - 1
                return RuntimeCheck(false, "not visible yet")
            }
            return RuntimeCheck(true, "observed")
        }
    }

    private fun step(id: String, dependsOn: List<String> = emptyList(), retries: Int = 0,
                     confirmation: Boolean = false) = TaskStep(
        id = id, title = id, action = DeviceAction.INSPECT_WINDOW,
        dependsOn = dependsOn, successCondition = "window is visible",
        retryLimit = retries, requiresConfirmation = confirmation
    )

    @Test fun executesStepsInOrderAndVerifiesEachStep() = runBlocking {
        val runtime = FakeRuntime()
        val plan = TaskPlan("ordered", "Open and inspect", listOf(step("open"), step("inspect", listOf("open"))))
        val result = TaskPlanExecutor(ExecutionCoordinator(), runtime).execute(plan)
        assertEquals(TaskState.SUCCEEDED, result.state)
        assertEquals(listOf("open", "inspect"), runtime.performed)
        assertTrue(result.steps.all { it.state == TaskState.SUCCEEDED })
    }

    @Test fun reportsStepProgressInExecutionOrder() = runBlocking {
        val events = mutableListOf<String>()
        val plan = TaskPlan("progress", "Run two steps", listOf(step("first"), step("second", listOf("first"))))
        val result = TaskPlanExecutor(ExecutionCoordinator(), FakeRuntime()).execute(plan) { current, state, _ ->
            events += current.id + ":" + state.name
        }
        assertEquals(TaskState.SUCCEEDED, result.state)
        assertEquals(
            listOf("first:RUNNING", "first:SUCCEEDED", "second:RUNNING", "second:SUCCEEDED"),
            events
        )
    }

    @Test fun retriesOnlyUntilVerificationSucceeds() = runBlocking {
        val runtime = FakeRuntime(mutableMapOf("inspect" to 1))
        val plan = TaskPlan("retry", "Inspect with retry", listOf(step("inspect", retries = 1)))
        val result = TaskPlanExecutor(ExecutionCoordinator(), runtime).execute(plan)
        assertEquals(TaskState.SUCCEEDED, result.state)
        assertEquals(2, result.steps.single().attempts)
    }

    @Test fun failedStepStopsDependentSteps() = runBlocking {
        val runtime = FakeRuntime(mutableMapOf("first" to 5))
        val plan = TaskPlan("stop", "Stop on failed verification",
            listOf(step("first"), step("second", listOf("first"))))
        val result = TaskPlanExecutor(ExecutionCoordinator(), runtime).execute(plan)
        assertEquals(TaskState.FAILED, result.state)
        assertEquals(listOf("first"), runtime.performed)
        assertEquals(1, result.steps.size)
    }

    @Test fun declinedConfirmationStopsBeforeAction() = runBlocking {
        val runtime = FakeRuntime(confirmed = false)
        val result = TaskPlanExecutor(ExecutionCoordinator(), runtime).execute(
            TaskPlan("confirm", "Confirm action", listOf(step("send", confirmation = true)))
        )
        assertEquals(TaskState.CANCELLED, result.state)
        assertTrue(runtime.performed.isEmpty())
    }


    @Test fun timesOutHungActionAndDoesNotReportSuccess() = runBlocking {
        val runtime = object : TaskActionRuntime {
            override suspend fun confirm(step: TaskStep) = true
            override suspend fun checkPrecondition(step: TaskStep) = RuntimeCheck(true, "ready")
            override suspend fun perform(step: TaskStep): RuntimeCheck {
                delay(5_000)
                return RuntimeCheck(true, "late")
            }
            override suspend fun verify(step: TaskStep) = RuntimeCheck(true, "verified")
        }
        val timedStep = step("slow").copy(timeoutMs = 1_000)
        val result = TaskPlanExecutor(ExecutionCoordinator(), runtime).execute(
            TaskPlan("timeout", "Timeout a hung action", listOf(timedStep))
        )
        assertEquals(TaskState.FAILED, result.state)
        assertEquals(TaskState.FAILED, result.steps.single().state)
        assertTrue(result.steps.single().detail.contains("Timeout"))
    }

    @Test fun routineDeviceActionsDoNotRequireRepeatedConfirmation() {
        val plan = DeviceTaskPlanFactory.create(
            planId = "routine_actions",
            request = "Open YouTube, search and scroll",
            actions = listOf(
                "app:youtube",
                "a11y:click:Search|بحث",
                "a11y:type:cats",
                "a11y:ime_enter",
                "a11y:scroll:forward"
            )
        ) ?: throw AssertionError("Expected a valid routine plan")

        assertTrue(plan.steps.none { it.requiresConfirmation })
    }

    @Test fun sensitiveClickTargetsRequireConfirmation() {
        val sensitiveTargets = listOf(
            "Delete", "Send", "Pay now", "Publish", "Share",
            "حذف", "إرسال", "شراء", "نشر", "تحويل"
        )
        sensitiveTargets.forEachIndexed { index, target ->
            val plan = DeviceTaskPlanFactory.create(
                planId = "sensitive_$index",
                request = "Click $target",
                actions = listOf("a11y:click:$target")
            ) ?: throw AssertionError("Expected a valid plan for $target")
            assertTrue("$target must require confirmation", plan.steps.single().requiresConfirmation)
        }
    }

    @Test fun ordinaryClickTargetsRemainLowFriction() {
        listOf("Search", "Settings", "Next", "بحث", "الإعدادات", "التالي").forEach { target ->
            assertFalse(
                "$target should not require confirmation",
                DeviceActionRiskPolicy.requiresConfirmation(DeviceAction.CLICK_LABEL, target)
            )
        }
    }

    @Test fun validatorRejectsSensitiveActionWithoutApproval() {
        val unsafe = step("delete").copy(
            action = DeviceAction.CLICK_LABEL,
            argument = "Delete account",
            requiresConfirmation = false
        )
        val plan = TaskPlan("unsafe_click", "Delete account", listOf(unsafe))
        assertTrue(TaskPlanValidator.validate(plan).any { it.contains("must require confirmation") })
    }

    @Test fun validatorRejectsForwardDependenciesAndDuplicateIds() {
        val plan = TaskPlan("bad", "Invalid plan", listOf(step("same", listOf("later")), step("same")))
        assertTrue(TaskPlanValidator.validate(plan).isNotEmpty())
    }

    @Test fun obtainsAllApprovalsBeforeFirstDeviceSideEffect() = runBlocking {
        val confirmations = mutableListOf<String>()
        val performed = mutableListOf<String>()
        val runtime = object : TaskActionRuntime {
            override suspend fun confirm(step: TaskStep): Boolean {
                confirmations += step.id
                return step.id != "step_3"
            }
            override suspend fun checkPrecondition(step: TaskStep) = RuntimeCheck(true, "ready")
            override suspend fun perform(step: TaskStep): RuntimeCheck {
                performed += step.id
                return RuntimeCheck(true, "performed")
            }
            override suspend fun verify(step: TaskStep) = RuntimeCheck(true, "verified")
        }
        val plan = DeviceTaskPlanFactory.create(
            planId = "approval_preflight",
            request = "Open app then perform two sensitive actions",
            actions = listOf(
                "app:youtube",
                "a11y:click:Send",
                "a11y:click:Delete"
            )
        ) ?: throw AssertionError("Expected a valid plan")

        val result = TaskPlanExecutor(ExecutionCoordinator(), runtime).execute(plan)

        assertEquals(TaskState.CANCELLED, result.state)
        assertEquals(listOf("step_2", "step_3"), confirmations)
        assertTrue("No action may run until every approval is collected", performed.isEmpty())
    }
}
