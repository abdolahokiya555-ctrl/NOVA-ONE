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

    @Test fun routesExplicitCrossAppAccessibilityCommands() {
        assertEquals("a11y:click:تسجيل الدخول", AndroidActionRouter.route("اضغط على تسجيل الدخول"))
        assertEquals("a11y:click:تسجيل الدخول", AndroidActionRouter.route("انقر على تسجيل الدخول"))
        assertEquals("a11y:type:مرحبا بك", AndroidActionRouter.route("اكتب في الحقل: مرحبا بك"))
        assertEquals("a11y:scroll:forward", AndroidActionRouter.route("مرر لتحت"))
        assertEquals("a11y:scroll:forward", AndroidActionRouter.route("مرر للأسفل"))
        assertEquals("a11y:scroll:backward", AndroidActionRouter.route("مرر لفوق"))
        assertEquals("a11y:scroll:backward", AndroidActionRouter.route("مرر للأعلى"))
        assertEquals("a11y:swipe:left", AndroidActionRouter.route("اسحب لليسار"))
        assertEquals("a11y:back", AndroidActionRouter.route("رجع للخلف"))
    }

    @Test fun doesNotInferActionsFromNonCommandsOrUnknownApps() {
        assertNull(AndroidActionRouter.route("شنو هو يوتيوب؟"))
        assertEquals("app_search:غير معروف", AndroidActionRouter.route("افتح تطبيق غير معروف"))
        assertEquals("app_search:free fire", AndroidActionRouter.route("افتح Free Fire"))
        assertNull(AndroidActionRouter.route("صيفط رسالة لفلان"))
        assertNull(AndroidActionRouter.route("اتصل بفلان"))
    }
}
