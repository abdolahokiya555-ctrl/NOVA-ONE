package com.novaone.agent.executor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceWorkflowPlannerTest {
    @Test
    fun parsesDarijaYoutubeSearchAsFourTypedSteps() {
        val plan = DeviceWorkflowPlanner.fromRequest("افتح يوتيوب وابحث عن شرح Godot 4")
        assertEquals(4, plan?.steps?.size)
        assertEquals(NovaAction.OPEN_APP, plan?.steps?.get(0)?.action)
        assertEquals("youtube", plan?.steps?.get(0)?.params?.get("label"))
        assertEquals(NovaAction.ACCESSIBILITY_TAP, plan?.steps?.get(1)?.action)
        assertEquals(NovaAction.ACCESSIBILITY_TYPE, plan?.steps?.get(2)?.action)
        assertEquals("شرح Godot 4", plan?.steps?.get(2)?.params?.get("text"))
        assertEquals(NovaAction.ACCESSIBILITY_TAP, plan?.steps?.get(3)?.action)
    }

    @Test
    fun parsesEnglishYoutubeSearch() {
        val plan = DeviceWorkflowPlanner.fromRequest("Open YouTube and search for Kotlin coroutines")
        assertEquals("Kotlin coroutines", plan?.steps?.get(2)?.params?.get("text"))
    }

    @Test
    fun rejectsAmbiguousOrOverlongRequests() {
        assertNull(DeviceWorkflowPlanner.fromRequest("افتح يوتيوب"))
        assertNull(DeviceWorkflowPlanner.fromRequest("ابحث عن فيديو"))
        assertNull(DeviceWorkflowPlanner.fromRequest("افتح يوتيوب وابحث عن " + "x".repeat(161)))
        assertNull(DeviceWorkflowPlanner.fromRequest("x".repeat(501)))
    }

    @Test
    fun generatedCommandsAreTypedAndDoNotSelfApprove() {
        val plan = DeviceWorkflowPlanner.fromRequest("افتح يوتيوب وابحث عن Godot")
        assertTrue(plan!!.steps.all { !it.requiresConfirmation })
        assertTrue(plan.steps.all { it.commandId.isNotBlank() && it.intent.isNotBlank() })
    }
}
