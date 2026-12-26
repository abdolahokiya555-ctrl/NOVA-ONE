package com.novaone.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AndroidActionRouterTest {
    @Test fun routesCommonAppsInArabicAndEnglish() {
        assertEquals("app:youtube", AndroidActionRouter.route("افتح يوتيوب"))
        assertEquals("app:whatsapp", AndroidActionRouter.route("open WhatsApp"))
        assertEquals("app:instagram", AndroidActionRouter.route("شغل انستغرام"))
        assertEquals("app:tiktok", AndroidActionRouter.route("افتح تيك توك"))
        assertEquals("app:telegram", AndroidActionRouter.route("فتح تيليغرام"))
        assertEquals("app:chrome", AndroidActionRouter.route("افتح كروم"))
    }

    @Test fun routesSettingsPanels() {
        assertEquals("settings:wifi", AndroidActionRouter.route("افتح إعدادات الواي فاي"))
        assertEquals("settings:bluetooth", AndroidActionRouter.route("افتح البلوتوث"))
        assertEquals("settings:sound", AndroidActionRouter.route("افتح إعدادات الصوت"))
        assertEquals("settings:display", AndroidActionRouter.route("افتح إعدادات الشاشة"))
        assertEquals("settings:main", AndroidActionRouter.route("افتح الإعدادات"))
    }

    @Test fun doesNotInferActionsFromNonCommandsOrUnknownApps() {
        assertNull(AndroidActionRouter.route("شنو هو يوتيوب؟"))
        assertEquals("app_search:تطبيق غير معروف", AndroidActionRouter.route("افتح تطبيق غير معروف"))
        assertEquals("app_search:free fire", AndroidActionRouter.route("افتح Free Fire"))
        assertNull(AndroidActionRouter.route("صيفط رسالة لفلان"))
        assertNull(AndroidActionRouter.route("اتصل بفلان"))
    }
}
