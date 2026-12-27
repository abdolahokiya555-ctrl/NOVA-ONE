package com.novaone.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AndroidCommandRouterTest {
    @Test
    fun parsesEnglishOpenAppCommands() {
        assertEquals("YouTube", AndroidCommandRouter.parseOpenApp("open YouTube")?.appName)
        assertEquals("Godot", AndroidCommandRouter.parseOpenApp("launch Godot")?.appName)
    }

    @Test
    fun parsesDarijaAndArabicOpenCommands() {
        assertEquals("يوتيوب", AndroidCommandRouter.parseOpenApp("افتح يوتيوب")?.appName)
        assertEquals("الكاميرا", AndroidCommandRouter.parseOpenApp("شغل الكاميرا")?.appName)
    }

    @Test
    fun rejectsUnboundedOrNonLaunchCommands() {
        assertNull(AndroidCommandRouter.parseOpenApp("search for cats"))
        assertNull(AndroidCommandRouter.parseOpenApp("open " + "x".repeat(81)))
        assertNull(AndroidCommandRouter.parseOpenApp("open"))
    }
}
