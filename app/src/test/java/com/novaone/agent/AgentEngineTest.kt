package com.novaone.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentEngineTest {
    @Test
    fun autoRoutesWifiToDeviceAgent() {
        val reply = AgentEngine.reply("افتح إعدادات الواي فاي")
        assertEquals(AgentId.DEVICE, reply.agent)
        assertEquals("settings:wifi", reply.action)
    }

    @Test
    fun autoRoutesProgrammingQuestions() {
        val reply = AgentEngine.reply("شرح Python")
        assertEquals(AgentId.DEVELOPER, reply.agent)
    }

    @Test
    fun autoRoutesWritingRequests() {
        val reply = AgentEngine.reply("كتب ليا طلب عمل")
        assertEquals(AgentId.WRITER, reply.agent)
        assertTrue(reply.text.contains("طلب عمل"))
    }

    @Test
    fun explicitAgentSelectionWins() {
        val reply = AgentEngine.reply("مرحبا", AgentId.PLANNER)
        assertEquals(AgentId.PLANNER, reply.agent)
    }

    @Test
    fun unknownQuestionsAreNotPretendedToBeAnsweredByAnLlm() {
        val reply = AgentEngine.reply("سؤال ما عندوش skill")
        assertEquals(AgentId.GENERAL, reply.agent)
        assertTrue(reply.text.contains("نموذج لغوي توليدي"))
    }
}
