package com.novaone.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentEngineTest {
    @Test
    fun autoRoutesWifiToDeviceAgent() {
        val reply = AgentEngine.reply("افتح إعدادات الواي فاي")
        assertEquals(AgentId.DEVICE, reply.agent)
        assertEquals("wifi", reply.action)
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
    fun deviceRouterOnlyProducesAllowlistedActions() {
        val allowed = setOf("wifi", "bluetooth", "camera", "settings")
        val requests = listOf(
            "افتح الواي فاي" to "wifi",
            "افتح البلوتوث" to "bluetooth",
            "افتح الكاميرا" to "camera",
            "افتح الإعدادات" to "settings"
        )
        requests.forEach { (request, expected) ->
            assertEquals(expected, AgentEngine.reply(request).action)
        }
        val unsupportedAction = AgentEngine.reply("حول المال إلى شخص").action
        assertTrue(unsupportedAction == null || unsupportedAction !in allowed)
    }

    @Test
    fun unknownQuestionsAreNotPretendedToBeAnsweredByAnLlm() {
        val reply = AgentEngine.reply("سؤال ما عندوش skill")
        assertEquals(AgentId.GENERAL, reply.agent)
        assertTrue(reply.text.contains("نموذج لغوي توليدي"))
    }
    @Test
    fun deviceAgentRoutesExpandedCommands() {
        assertEquals("launch:youtube", AgentEngine.reply("افتح تطبيق YouTube").action)
        val tapReply = AgentEngine.reply("اضغط على تسجيل الدخول")
        assertEquals(AgentId.DEVICE, tapReply.agent)
        assertEquals("tap:تسجيل الدخول", tapReply.action)
        assertEquals("tap:فتح القائمة", AgentEngine.reply("اضغط على فتح القائمة").action)
        assertEquals("type:مرحبا", AgentEngine.reply("اكتب في الحقل مرحبا").action)
        assertEquals("scroll_down", AgentEngine.reply("مرر للأسفل").action)
        assertEquals("notifications", AgentEngine.reply("افتح الإشعارات").action)
        assertEquals("quick_settings", AgentEngine.reply("افتح الإعدادات السريعة").action)
    }
}
