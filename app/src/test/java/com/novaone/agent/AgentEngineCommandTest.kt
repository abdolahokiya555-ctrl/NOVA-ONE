package com.novaone.agent

import com.novaone.agent.executor.NovaAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class AgentEngineCommandTest {
    @Test
    fun deviceReplyExposesTypedCommandInsteadOfActionString() {
        val reply = AgentEngine.reply("افتح تطبيق يوتيوب")
        assertNotNull(reply.command)
        assertEquals(NovaAction.OPEN_APP, reply.command?.action)
        assertEquals("يوتيوب", reply.command?.params?.get("label"))
    }

    @Test
    fun settingsRequestsBecomeTypedSystemPageCommands() {
        val reply = AgentEngine.reply("افتح الواي فاي")
        assertNotNull(reply.command)
        assertEquals(NovaAction.OPEN_SYSTEM_PAGE, reply.command?.action)
    }

    @Test
    fun nonDeviceRepliesDoNotCreateDeviceCommands() {
        val reply = AgentEngine.reply("اشرح لي معنى البرمجة")
        assertEquals(null, reply.command)
    }
}
