package com.novaone.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedWorkflowStoreTest {
    @Test
    fun encodeAndDecodePreservePlanAndOriginalGoal() {
        val workflow = SavedDeviceWorkflow(
            id = "workflow-1",
            name = "Find a map",
            createdAtMillis = 1234L,
            userGoal = "Open Maps and type El Ksiba",
            plan = DeviceTaskPlan("Map search", listOf(
                DeviceTaskStep.LaunchApp("com.example.maps", "Maps"),
                DeviceTaskStep.ClickText("Search"),
                DeviceTaskStep.TypeText("El Ksiba"),
                DeviceTaskStep.WaitBriefly,
                DeviceTaskStep.ExpectText("El Ksiba")
            ))
        )
        val decoded = SavedWorkflowStore.decode(SavedWorkflowStore.encode(listOf(workflow)))
        assertEquals(1, decoded.size)
        assertEquals(workflow.name, decoded.single().name)
        assertEquals(workflow.userGoal, decoded.single().userGoal)
        assertEquals(workflow.plan.title, decoded.single().plan.title)
        assertEquals(workflow.plan.steps, decoded.single().plan.steps)
    }

    @Test
    fun corruptedOrUnsafeWorkflowIsDiscarded() {
        val raw = """[{"id":"bad","name":"Unsafe","createdAt":1,"userGoal":"goal","title":"bad","steps":[{"action":"open_app","package":"p","label":"App"},{"action":"click_text","target":"Send"}]}]"""
        assertTrue(SavedWorkflowStore.decode(raw).isEmpty())
    }
}