package com.novaone.agent

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoSearchPanelTest {
    @Test
    fun extractsDarijaVideoSearchCommands() {
        assertEquals("تعلم Godot", VideoSearchPanel.extractQuery("بحث فيديو تعلم Godot"))
        assertEquals("وثائقيات الفضاء", VideoSearchPanel.extractQuery("قلب ليا على فيديو وثائقيات الفضاء"))
        assertEquals("Dune", VideoSearchPanel.extractQuery("ابحث عن فيلم Dune"))
        assertEquals("مقاطع مضحكة", VideoSearchPanel.extractQuery("وريني فيديوهات مقاطع مضحكة"))
    }

    @Test
    fun routesWebImageAndNewsSearchModes() {
        assertEquals("web", VideoSearchPanel.extractMode("بحث ويب: Kotlin"))
        assertEquals("images", VideoSearchPanel.extractMode("بحث صور: Godot"))
        assertEquals("news", VideoSearchPanel.extractMode("بحث أخبار: المغرب"))
        assertEquals("Kotlin", VideoSearchPanel.extractQuery("بحث ويب: Kotlin"))
    }

    @Test
    fun ignoresOrdinaryChatMessages() {
        assertEquals(null, VideoSearchPanel.extractQuery("السلام عليكم"))
        assertEquals(null, VideoSearchPanel.extractQuery("شرح ليا شنو هو Godot"))
    }
}
