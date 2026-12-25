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
    fun autoRoutesWebTasksToBrowserAgent() {
        val reply = AgentEngine.reply("تصفح موقع وابحث عن معلومات")
        assertEquals(AgentId.BROWSER, reply.agent)
        assertEquals(null, reply.action)
        assertEquals(AgentId.BROWSER, AgentEngine.reply("افتح موقع وابحث عن الطقس").agent)
    }

    @Test
    fun autoRoutesMultiStepTasksToAutomationAgent() {
        val reply = AgentEngine.reply("نفذ المهمة على عدة خطوات")
        assertEquals(AgentId.AUTOMATION, reply.agent)
        assertEquals(null, reply.action)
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
        assertEquals("quick_settings", AgentEngine.reply("افتح لوحة الاختصارات").action)
        assertEquals("settings", AgentEngine.reply("افتح إعدادات الهاتف").action)
        assertEquals("home", AgentEngine.reply("رجعني للشاشة الرئيسية").action)
        assertEquals("home", AgentEngine.reply("سير للرئيسية").action)
        assertEquals("home", AgentEngine.reply("رجعني للشاشة الرئيسية").action)
        assertEquals("tap:تسجيل الدخول", AgentEngine.reply("كليكي على تسجيل الدخول").action)
        assertEquals("tap:فتح القائمة", AgentEngine.reply("نقر على فتح القائمة").action)
    }

    @Test
    fun spokenAppLaunchPhrasesRouteToDeviceActions() {
        assertEquals("launch:يوتيوب", AgentEngine.reply("افتح يوتيوب").action)
        assertEquals("launch:واتساب", AgentEngine.reply("شغل واتساب").action)
        assertEquals("launch:يوتيوب", AgentEngine.reply("سير ليوتيوب").action)
        assertEquals("launch:كروم", AgentEngine.reply("مشي لكروم").action)
    }

    @Test
    fun genericInstalledAppLaunchSupportsDarijaEnterCommands() {
        assertEquals("launch:يوتيوب", AgentEngine.reply("دخل ليوتيوب").action)
        assertEquals("launch:Instagram", AgentEngine.reply("دخل للتطبيق Instagram").action)
        assertEquals("launch:Netflix", AgentEngine.reply("دخل لتطبيق Netflix").action)
    }

    @Test
    fun specificQuickSettingsCommandWinsOverGenericSettingsKeyword() {
        val requests = listOf(
            "افتح الإعدادات السريعة",
            "افتح لوحة الاختصارات",
            "الاختصارات السريعة"
        )
        requests.forEach { request ->
            assertEquals(request, "quick_settings", AgentEngine.reply(request).action)
        }
        assertEquals("settings", AgentEngine.reply("افتح الإعدادات").action)
    }

    @Test
    fun godotEditorLaunchRequestsBecomeExecutableActions() {
        val requests = listOf("دخل للتطبيق غودوت", "افتح غودوت", "شغل Godot", "open godot")
        requests.forEach { request ->
            val reply = AgentEngine.reply(request)
            assertEquals(AgentId.DEVICE, reply.agent)
            assertEquals("launch:godot", reply.action)
        }
    }

    @Test
    fun horrorGameCreationRequestsProduceGodotBuildTask() {
        val requests = listOf("قاد لعبة رعب", "صايب ليا لعبة رعب", "أنشئ لعبة ثلاثية الأبعاد")
        requests.forEach { request ->
            val reply = AgentEngine.reply(request)
            assertEquals(AgentId.DEVELOPER, reply.agent)
            assertEquals("godot:create_horror_game", reply.action)
        }
    }

    @Test
    fun deviceActionsRemainExplicitAndAllowlisted() {
        val expected = mapOf(
            "افتح Wi-Fi" to "wifi",
            "افتح Bluetooth" to "bluetooth",
            "افتح البلوتوث" to "bluetooth",
            "افتح الكاميرا" to "camera",
            "افتح الإشعارات" to "notifications",
            "رجع للخلف" to "back",
            "اذهب للشاشة الرئيسية" to "home",
            "سير للرئيسية" to "home",
            "مشي للرئيسية" to "home"
        )
        expected.forEach { (request, action) ->
            val actual = AgentEngine.reply(request).action
            println("NOVA_ROUTE_DIAGNOSTIC request=[$request] expected=[$action] actual=[$actual]")
            assertEquals("request=$request expected=$action actual=$actual", action, actual)
        }
    }
}
