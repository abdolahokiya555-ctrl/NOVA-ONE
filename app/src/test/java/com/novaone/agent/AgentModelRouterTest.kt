package com.novaone.agent

import org.junit.Assert.assertEquals
import org.junit.Test

class AgentModelRouterTest {
    @Test
    fun routesSimpleSpecialistWorkToAppropriateModels() {
        assertEquals(
            AgentModelRouter.BALANCED_MODEL,
            AgentModelRouter.modelFor(AgentId.DEVELOPER, "شرح دالة Kotlin")
        )
        assertEquals(
            AgentModelRouter.FAST_MODEL,
            AgentModelRouter.modelFor(AgentId.GENERAL, "مرحبا")
        )
    }

    @Test
    fun routesComplexDevelopmentAndPlanningToReasoningModel() {
        assertEquals(
            AgentModelRouter.REASONING_MODEL,
            AgentModelRouter.modelFor(AgentId.DEVELOPER, "راجع المشروع كاملاً، حلل الأخطاء، وقدم refactor متعدد الملفات.")
        )
        assertEquals(
            AgentModelRouter.REASONING_MODEL,
            AgentModelRouter.modelFor(AgentId.PLANNER, "صمم نظام تنفيذ كامل متعدد الملفات مع اختبارات واضحة.")
        )
    }

    @Test
    fun usesCurrentInteractionsApiModelIds() {
        assertEquals("gemini-3.8-flash", AgentModelRouter.FAST_MODEL)
        assertEquals("gemini-3.7-flash", AgentModelRouter.BALANCED_MODEL)
        assertEquals("gemini-4-argon", AgentModelRouter.REASONING_MODEL)
    }

    @Test
    fun everyAgentHasARealModelInstruction() {
        AgentId.values().forEach { agent ->
            assertEquals(false, AgentModelRouter.systemInstruction(agent).isBlank())
        }
    }
}
