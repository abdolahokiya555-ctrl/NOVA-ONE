package com.novaone.agent

import com.novaone.agent.executor.NovaAction
import com.novaone.agent.executor.NovaCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentEngineTest {
    private fun assertCommand(
        request: String,
        expectedAction: NovaAction,
        parameter: String? = null,
        expectedValue: String? = null
    ): NovaCommand {
        val command = AgentEngine.reply(request).command
        assertNotNull("Expected typed command for request: $request", command)
        command!!
        assertEquals("request=$request", expectedAction, command.action)
        if (parameter != null) {
            assertEquals("request=$request parameter=$parameter", expectedValue, command.params[parameter])
        }
        return command
    }

    @Test
    fun autoRoutesWifiToTypedDeviceCommand() {
        val reply = AgentEngine.reply("افتح إعدادات الواي فاي")
        assertEquals(AgentId.DEVICE, reply.agent)
        assertEquals(NovaAction.OPEN_SYSTEM_PAGE, reply.command?.action)
        assertNotNull(reply.command?.params?.get("intentAction"))
        assertNull(reply.localTask)
    }

    @Test
    fun autoRoutesProgrammingQuestions() {
        val reply = AgentEngine.reply("شرح Python")
        assertEquals(AgentId.DEVELOPER, reply.agent)
        assertNull(reply.command)
    }

    @Test
    fun autoRoutesWritingRequests() {
        val reply = AgentEngine.reply("كتب ليا طلب عمل")
        assertEquals(AgentId.WRITER, reply.agent)
        assertTrue(reply.text.contains("طلب عمل"))
        assertNull(reply.command)
    }

    @Test
    fun autoRoutesWebTasksToBrowserAgent() {
        val reply = AgentEngine.reply("تصفح موقع وابحث عن معلومات")
        assertEquals(AgentId.BROWSER, reply.agent)
        assertNull(reply.command)
        assertNull(reply.localTask)
        assertEquals(AgentId.BROWSER, AgentEngine.reply("افتح موقع وابحث عن الطقس").agent)
    }

    @Test
    fun autoRoutesMultiStepTasksToAutomationAgent() {
        val reply = AgentEngine.reply("نفذ المهمة على عدة خطوات")
        assertEquals(AgentId.AUTOMATION, reply.agent)
        assertNull(reply.command)
        assertNull(reply.localTask)
    }

    @Test
    fun explicitAgentSelectionWins() {
        val reply = AgentEngine.reply("مرحبا", AgentId.PLANNER)
        assertEquals(AgentId.PLANNER, reply.agent)
    }

    @Test
    fun deviceRouterOnlyProducesAllowlistedTypedActions() {
        val expected = mapOf(
            "افتح الواي فاي" to NovaAction.OPEN_SYSTEM_PAGE,
            "افتح البلوتوث" to NovaAction.OPEN_SYSTEM_PAGE,
            "افتح الكاميرا" to NovaAction.OPEN_SYSTEM_PAGE,
            "افتح الإعدادات" to NovaAction.OPEN_SYSTEM_PAGE
        )
        expected.forEach { (request, action) ->
            assertEquals("request=$request", action, AgentEngine.reply(request).command?.action)
        }
        assertNull(AgentEngine.reply("حول المال إلى شخص").command)
    }

    @Test
    fun unknownQuestionsAreNotPretendedToBeAnsweredByAnLlm() {
        val reply = AgentEngine.reply("سؤال ما عندوش skill")
        assertEquals(AgentId.GENERAL, reply.agent)
        assertTrue(reply.text.contains("نموذج لغوي توليدي"))
        assertNull(reply.command)
    }

    @Test
    fun deviceAgentRoutesExpandedCommandsAsTypedCommands() {
        assertCommand("افتح تطبيق YouTube", NovaAction.OPEN_APP, "label", "youtube")
        assertCommand("اضغط على تسجيل الدخول", NovaAction.ACCESSIBILITY_TAP, "text", "تسجيل الدخول")
        assertCommand("اضغط على فتح القائمة", NovaAction.ACCESSIBILITY_TAP, "text", "فتح القائمة")
        assertCommand("اكتب في الحقل مرحبا", NovaAction.ACCESSIBILITY_TYPE, "text", "مرحبا")
        assertCommand("مرر للأسفل", NovaAction.ACCESSIBILITY_SCROLL_FORWARD)
        assertCommand("افتح الإشعارات", NovaAction.GLOBAL_NOTIFICATIONS)
        assertCommand("افتح الإعدادات السريعة", NovaAction.GLOBAL_QUICK_SETTINGS)
        assertCommand("افتح لوحة الاختصارات", NovaAction.GLOBAL_QUICK_SETTINGS)
        assertCommand("افتح إعدادات الهاتف", NovaAction.OPEN_SYSTEM_PAGE)
        assertCommand("رجعني للشاشة الرئيسية", NovaAction.GLOBAL_HOME)
        assertCommand("سير للرئيسية", NovaAction.GLOBAL_HOME)
        assertCommand("كليكي على تسجيل الدخول", NovaAction.ACCESSIBILITY_TAP, "text", "تسجيل الدخول")
        assertCommand("نقر على فتح القائمة", NovaAction.ACCESSIBILITY_TAP, "text", "فتح القائمة")
    }

    @Test
    fun spokenAppLaunchPhrasesRouteToOpenAppCommands() {
        assertCommand("افتح يوتيوب", NovaAction.OPEN_APP, "label", "يوتيوب")
        assertCommand("شغل واتساب", NovaAction.OPEN_APP, "label", "واتساب")
        assertCommand("سير ليوتيوب", NovaAction.OPEN_APP, "label", "يوتيوب")
        assertCommand("مشي لكروم", NovaAction.OPEN_APP, "label", "كروم")
    }

    @Test
    fun genericInstalledAppLaunchSupportsDarijaEnterCommands() {
        assertCommand("دخل ليوتيوب", NovaAction.OPEN_APP, "label", "يوتيوب")
        assertCommand("دخل للتطبيق Instagram", NovaAction.OPEN_APP, "label", "instagram")
        assertCommand("دخل لتطبيق Netflix", NovaAction.OPEN_APP, "label", "netflix")
    }

    @Test
    fun specificQuickSettingsCommandWinsOverGenericSettingsKeyword() {
        val requests = listOf(
            "افتح الإعدادات السريعة",
            "افتح لوحة الاختصارات",
            "الاختصارات السريعة"
        )
        requests.forEach { request ->
            assertEquals(request, NovaAction.GLOBAL_QUICK_SETTINGS, AgentEngine.reply(request).command?.action)
        }
        assertEquals(NovaAction.OPEN_SYSTEM_PAGE, AgentEngine.reply("افتح الإعدادات").command?.action)
    }

    @Test
    fun godotEditorLaunchRequestsBecomeOpenAppCommands() {
        val requests = listOf("دخل للتطبيق غودوت", "افتح غودوت", "شغل Godot", "open godot")
        requests.forEach { request ->
            assertCommand(request, NovaAction.OPEN_APP, "label", "godot")
        }
    }

    @Test
    fun horrorGameCreationRequestsProduceLocalGodotTaskNotDeviceCommand() {
        val requests = listOf("قاد لعبة رعب", "صايب ليا لعبة رعب", "أنشئ لعبة ثلاثية الأبعاد")
        requests.forEach { request ->
            val reply = AgentEngine.reply(request)
            assertEquals(AgentId.DEVELOPER, reply.agent)
            assertEquals("godot:create_horror_game", reply.localTask)
            assertNull(reply.command)
        }
    }

    @Test
    fun deviceActionsRemainExplicitAndTyped() {
        val expected = mapOf(
            "افتح Wi-Fi" to NovaAction.OPEN_SYSTEM_PAGE,
            "افتح Bluetooth" to NovaAction.OPEN_SYSTEM_PAGE,
            "افتح البلوتوث" to NovaAction.OPEN_SYSTEM_PAGE,
            "افتح الكاميرا" to NovaAction.OPEN_SYSTEM_PAGE,
            "افتح الإشعارات" to NovaAction.GLOBAL_NOTIFICATIONS,
            "رجع للخلف" to NovaAction.GLOBAL_BACK,
            "اذهب للشاشة الرئيسية" to NovaAction.GLOBAL_HOME,
            "سير للرئيسية" to NovaAction.GLOBAL_HOME,
            "مشي للرئيسية" to NovaAction.GLOBAL_HOME
        )
        expected.forEach { (request, action) ->
            assertEquals("request=$request", action, AgentEngine.reply(request).command?.action)
        }
    }

    @Test
    fun replyContractExposesTypedCommandAndLocalTaskWithoutLegacyActionField() {
        val deviceReply = AgentEngine.reply("افتح تطبيق يوتيوب")
        val command: NovaCommand? = deviceReply.command
        val deviceLocalTask: String? = deviceReply.localTask
        assertNotNull(command)
        assertNull(deviceLocalTask)

        val taskReply = AgentEngine.reply("صايب ليا لعبة رعب")
        val taskCommand: NovaCommand? = taskReply.command
        val localTask: String? = taskReply.localTask
        assertNull(taskCommand)
        assertEquals("godot:create_horror_game", localTask)
    }
}
