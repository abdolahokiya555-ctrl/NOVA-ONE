package com.novaone.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiProviderIntegrationTest {
    @Test
    fun catalogueContainsSeparateOpenSkyProviderFamilies() {
        val expected = setOf(
            "on_device", "openai", "api", "google", "gemini",
            "gemini_chat", "openrouter", "routerlive", "deepseek", "vercel",
            "trustedrouter", "ollama", "studio", "minicpm", "custom"
        )
        assertTrue(AiProvider.selectableProviders().map { it.id }.containsAll(expected))
    }

    @Test
    fun realtimeProvidersDoNotShareTheChatCompletionsProtocol() {
        assertEquals(RealtimeTransport.OPENAI, AiProvider.OPENAI_REALTIME.realtime)
        assertEquals(RealtimeTransport.GEMINI, AiProvider.GEMINI.realtime)
        assertEquals(RealtimeTransport.OPENROUTER, AiProvider.OPENROUTER_REALTIME.realtime)
        assertEquals(RealtimeTransport.MINICPM, AiProvider.MINICPM.realtime)
        assertFalse(AiProvider.OPENAI.isLive)
        assertFalse(AiProvider.GEMINI_CHAT.isLive)
        assertFalse(AiProvider.OPENROUTER.isLive)
    }

    @Test
    fun textProtocolsAreExplicitAndDifferent() {
        assertEquals("responses", AiProvider.OPENAI.protocol)
        assertEquals("chat", AiProvider.GOOGLE.protocol)
        assertEquals("gemini", AiProvider.GEMINI_CHAT.protocol)
        assertEquals("chat", AiProvider.TRUSTEDROUTER.protocol)
        assertEquals("ollama", AiProvider.OLLAMA.protocol)
        assertEquals("studio", AiProvider.STUDIO.protocol)
        assertEquals("minicpm", AiProvider.MINICPM.protocol)
    }

    @Test
    fun legacyProviderIdsResolveAndCredentialsHaveDistinctFamilies() {
        assertEquals(AiProvider.OPENROUTER_REALTIME, AiProvider.fromId("routerlive"))
        assertEquals(AiProvider.GEMINI, AiProvider.fromId("gemini"))
        assertNotEquals(AiProvider.OPENAI.id, AiProvider.DEEPSEEK.id)
        assertNotEquals(AiProvider.OPENROUTER.id, AiProvider.TRUSTEDROUTER.id)
    }

    @Test
    fun codexOauthIsNotAdvertisedAsAnApiKeyProvider() {
        assertFalse(AiProvider.CHATGPT_CODEX.selectable)
        assertFalse(AiProvider.selectableProviders().contains(AiProvider.CHATGPT_CODEX))
    }

    @Test
    fun allSelectableProviderIdsAreUnique() {
        val ids = AiProvider.selectableProviders().map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }
}
