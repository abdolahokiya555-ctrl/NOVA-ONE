package com.novaone.agent.autonomy

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean

class AutonomousAgentRuntimeTest {
    private class FakeModel(private val turns: MutableList<ModelTurn>) : NovaToolCallingModel {
        override suspend fun nextTurn(context: AgentTurnContext, availableTools: List<ToolSpec>): ModelTurn =
            turns.removeAt(0)
    }

    private class FakeStore : TaskCheckpointStore {
        val saved = mutableListOf<TaskCheckpoint>()
        override suspend fun save(checkpoint: TaskCheckpoint) { saved += checkpoint }
    }

    private class FakeTool(
        override val spec: ToolSpec,
        private val result: ToolOutcome
    ) : NovaTool {
        var executions = 0
        override suspend fun execute(arguments: Map<String, String>, context: ToolExecutionContext): ToolOutcome {
            executions++
            return result
        }
    }

    @Test fun registrySupportsDynamicSkills() {
        val registry = ToolRegistry()
        val first = FakeTool(ToolSpec("browser.search", "Search the web"), ToolOutcome(true, true, "Found", mapOf("url" to "https://example.com")))
        registry.register(first)
        assertEquals(first, registry.find("browser.search"))
        assertTrue(registry.unregister("browser.search"))
        assertFalse(registry.unregister("browser.search"))
    }

    @Test fun runtimeExecutesToolAndFeedsVerifiedEvidenceBackToModel() = runBlocking {
        val registry = ToolRegistry()
        val tool = FakeTool(ToolSpec("files.create", "Create a file", ToolRisk.REVERSIBLE), ToolOutcome(true, true, "Created", mapOf("path" to "/tmp/a.txt")))
        registry.register(tool)
        val model = FakeModel(mutableListOf(
            ModelTurn("Creating the file", listOf(ToolCall("call-1", "files.create", emptyMap()))),
            ModelTurn("File created and verified.", finished = true)
        ))
        val store = FakeStore()
        val runtime = AutonomousAgentRuntime(model, registry, object : ToolConsentGate {
            override suspend fun approve(spec: ToolSpec, call: ToolCall, goal: String) = ConsentDecision.ALLOW_ONCE
        }, store)
        val result = runtime.run("task-1", "Create a file")
        assertEquals(TaskStatus.COMPLETED, result.status)
        assertEquals(1, tool.executions)
        assertTrue(result.feedback.single().verified)
        assertTrue(store.saved.any { it.status == TaskStatus.RUNNING })
    }

    @Test fun autonomousModeCannotCompleteWithoutAnyToolExecution() = runBlocking {
        val runtime = AutonomousAgentRuntime(
            FakeModel(mutableListOf(ModelTurn("Done", finished = true))),
            ToolRegistry(),
            object : ToolConsentGate { override suspend fun approve(spec: ToolSpec, call: ToolCall, goal: String) = ConsentDecision.ALLOW_ONCE },
            FakeStore(),
            requireToolExecution = true
        )
        val result = runtime.run("task-no-tools", "Build something")
        assertEquals(TaskStatus.NEEDS_ATTENTION, result.status)
    }

    @Test fun unverifiedFinalActionCannotBeReportedAsCompleted() = runBlocking {
        val registry = ToolRegistry()
        registry.register(FakeTool(ToolSpec("screen.tap", "Tap a control", ToolRisk.EXTERNAL_SIDE_EFFECT), ToolOutcome(true, false, "Tap accepted but not verified")))
        val runtime = AutonomousAgentRuntime(
            FakeModel(mutableListOf(
                ModelTurn(toolCalls = listOf(ToolCall("tap-1", "screen.tap", emptyMap()))),
                ModelTurn("I think it worked.", finished = true)
            )),
            registry,
            object : ToolConsentGate { override suspend fun approve(spec: ToolSpec, call: ToolCall, goal: String) = ConsentDecision.ALLOW_ONCE },
            FakeStore()
        )
        val result = runtime.run("task-unverified", "Tap the control")
        assertEquals(TaskStatus.NEEDS_ATTENTION, result.status)
    }

    @Test fun externalSideEffectsWaitForExplicitConsent() = runBlocking {
        val registry = ToolRegistry()
        val tool = FakeTool(ToolSpec("mail.send", "Send an email", ToolRisk.EXTERNAL_SIDE_EFFECT), ToolOutcome(true, true, "Sent", mapOf("messageId" to "123")))
        registry.register(tool)
        val runtime = AutonomousAgentRuntime(
            FakeModel(mutableListOf(ModelTurn(toolCalls = listOf(ToolCall("mail-1", "mail.send", emptyMap()))))),
            registry,
            object : ToolConsentGate { override suspend fun approve(spec: ToolSpec, call: ToolCall, goal: String) = ConsentDecision.DENY },
            FakeStore()
        )
        val result = runtime.run("task-2", "Send email")
        assertEquals(TaskStatus.CONSENT_DENIED, result.status)
        assertEquals(0, tool.executions)
    }

    @Test fun taskScopedConsentIsReusedForSameRiskCategory() = runBlocking {
        val registry = ToolRegistry()
        val first = FakeTool(
            ToolSpec("android.tap_first", "Tap first control", ToolRisk.EXTERNAL_SIDE_EFFECT),
            ToolOutcome(true, true, "First tap verified", mapOf("state" to "first"))
        )
        val second = FakeTool(
            ToolSpec("android.tap_second", "Tap second control", ToolRisk.EXTERNAL_SIDE_EFFECT),
            ToolOutcome(true, true, "Second tap verified", mapOf("state" to "second"))
        )
        registry.register(first)
        registry.register(second)
        var approvalCount = 0
        val runtime = AutonomousAgentRuntime(
            FakeModel(mutableListOf(
                ModelTurn(toolCalls = listOf(ToolCall("tap-1", "android.tap_first", emptyMap()))),
                ModelTurn(toolCalls = listOf(ToolCall("tap-2", "android.tap_second", emptyMap()))),
                ModelTurn("Both controls were verified.", finished = true)
            )),
            registry,
            object : ToolConsentGate {
                override suspend fun approve(spec: ToolSpec, call: ToolCall, goal: String): ConsentDecision {
                    approvalCount++
                    return ConsentDecision.ALLOW_FOR_TASK
                }
            },
            FakeStore()
        )
        val result = runtime.run("task-consent-scope", "Complete a two-step UI workflow")
        assertEquals(TaskStatus.COMPLETED, result.status)
        assertEquals(1, approvalCount)
        assertEquals(1, first.executions)
        assertEquals(1, second.executions)
    }

    @Test fun verifiedReadOnlyTaskCanComplete() = runBlocking {
        val registry = ToolRegistry()
        val tool = FakeTool(
            ToolSpec("workspace.list_files", "List project files", ToolRisk.READ_ONLY),
            ToolOutcome(true, true, "Files listed", mapOf("files" to "project.godot"))
        )
        registry.register(tool)
        val runtime = AutonomousAgentRuntime(
            FakeModel(mutableListOf(
                ModelTurn(toolCalls = listOf(ToolCall("list-1", "workspace.list_files", emptyMap()))),
                ModelTurn("The project file is present.", finished = true)
            )),
            registry,
            object : ToolConsentGate { override suspend fun approve(spec: ToolSpec, call: ToolCall, goal: String) = ConsentDecision.ALLOW_ONCE },
            FakeStore()
        )
        val result = runtime.run("task-read-only", "Inspect the project files")
        assertEquals(TaskStatus.COMPLETED, result.status)
        assertTrue(result.feedback.single().verified)
    }

    @Test fun fileExportRequiresItsOwnMissionApprovalScope() = runBlocking {
        val registry = ToolRegistry()
        val ui = FakeTool(
            ToolSpec("android.tap", "Tap a UI control", ToolRisk.EXTERNAL_SIDE_EFFECT),
            ToolOutcome(true, true, "Tap verified", mapOf("state" to "changed"))
        )
        val export = FakeTool(
            ToolSpec("workspace.export", "Export project ZIP", ToolRisk.FILE_EXPORT),
            ToolOutcome(true, true, "ZIP verified", mapOf("uri" to "content://downloads/item"))
        )
        registry.register(ui)
        registry.register(export)
        var approvalCount = 0
        val runtime = AutonomousAgentRuntime(
            FakeModel(mutableListOf(
                ModelTurn(toolCalls = listOf(ToolCall("ui-1", "android.tap", emptyMap()))),
                ModelTurn(toolCalls = listOf(ToolCall("zip-1", "workspace.export", emptyMap()))),
                ModelTurn("UI and export completed.", finished = true)
            )),
            registry,
            object : ToolConsentGate {
                override suspend fun approve(spec: ToolSpec, call: ToolCall, goal: String): ConsentDecision {
                    approvalCount++
                    return ConsentDecision.ALLOW_FOR_TASK
                }
            },
            FakeStore()
        )
        val result = runtime.run("task-export-scope", "Tap a control then export the project")
        assertEquals(TaskStatus.COMPLETED, result.status)
        assertEquals(2, approvalCount)
    }

    @Test fun duplicateCallsAreRejected() = runBlocking {
        val registry = ToolRegistry()
        val tool = FakeTool(ToolSpec("safe.read", "Read data"), ToolOutcome(true, true, "Read", mapOf("count" to "1")))
        registry.register(tool)
        val runtime = AutonomousAgentRuntime(
            FakeModel(mutableListOf(
                ModelTurn(toolCalls = listOf(ToolCall("same", "safe.read", emptyMap()))),
                ModelTurn(toolCalls = listOf(ToolCall("same", "safe.read", emptyMap()))),
                ModelTurn(toolCalls = listOf(ToolCall("fresh", "safe.read", emptyMap()))),
                ModelTurn("Done", finished = true)
            )),
            registry,
            object : ToolConsentGate { override suspend fun approve(spec: ToolSpec, call: ToolCall, goal: String) = ConsentDecision.ALLOW_ONCE },
            FakeStore()
        )
        val result = runtime.run("task-3", "Read data")
        assertEquals(TaskStatus.COMPLETED, result.status)
        assertEquals(2, tool.executions)
        assertFalse(result.feedback[1].success)
    }
}
