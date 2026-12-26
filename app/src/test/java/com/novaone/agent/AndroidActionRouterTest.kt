package com.novaone.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test fun identifiesUnparsedDeviceCommandsForModelPlanning() {
        assertTrue(AndroidActionRouter.looksLikeDeviceCommand("افتح يوتيوب وابحث عن دروس Kotlin"))
        assertTrue(AndroidActionRouter.looksLikeDeviceCommand("please open Chrome and search for weather"))
        assertTrue(!AndroidActionRouter.looksLikeDeviceCommand("شنو هو يوتيوب؟"))
    }

    @Test fun handlesQuotedTargetsContainingApostrophes() {
        assertEquals(
            "a11y:click:I'm ready",
            AndroidActionRouter.route("click \"I'm ready\"")
        )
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

    @Test fun routesChainedCommandsInOrderAndPreservesTypedText() {
        assertEquals(
            listOf("app:youtube", "a11y:click:Search", "a11y:type:My Video 2026"),
            AndroidActionRouter.routeSequence(
                "افتح يوتيوب ثم اضغط على Search ثم اكتب في الحقل: My Video 2026"
            )
        )
    }

    @Test fun rejectsPartiallyRecognizedCommandChain() {
        assertEquals(
            emptyList<String>(),
            AndroidActionRouter.routeSequence("افتح يوتيوب ثم افعل شيئاً غير معروف")
        )
    }

    @Test fun keepsSingleCommandCompatibility() {
        assertEquals(
            listOf("settings:wifi"),
            AndroidActionRouter.routeSequence("افتح إعدادات الواي فاي")
        )
    }

    @Test fun deviceAgentReturnsExecutableActionIdentifiers() {
        assertEquals("settings:wifi", AgentEngine.reply("wifi", AgentId.DEVICE).action)
        assertEquals("settings:bluetooth", AgentEngine.reply("bluetooth", AgentId.DEVICE).action)
        assertEquals("app:camera", AgentEngine.reply("camera", AgentId.DEVICE).action)
        assertEquals("settings:main", AgentEngine.reply("settings", AgentId.DEVICE).action)
    }

    @Test fun preservesCapitalizationAndPunctuationInTypedText() {
        assertEquals(
            "a11y:type:Hello NOVA-ONE, I'm ready!",
            AndroidActionRouter.route("اكتب في الحقل: Hello NOVA-ONE, I'm ready!")
        )
    }

    @Test fun parsesYouTubeSearchAsOpenClickTypeAndSubmit() {
        assertEquals(
            listOf(
                "app:youtube",
                "a11y:click:Search|بحث",
                "a11y:type:مراجعة برمجة Kotlin",
                "a11y:ime_enter"
            ),
            AndroidActionRouter.routeSequence("افتح يوتيوب وابحث عن مراجعة برمجة Kotlin")
        )
        assertEquals(
            listOf(
                "app:youtube",
                "a11y:click:Search|بحث",
                "a11y:type:Android accessibility",
                "a11y:ime_enter"
            ),
            AndroidActionRouter.routeSequence("open YouTube and search for Android accessibility")
        )
    }

    @Test fun understandsYouTubeSearchWhenTheAppIsNamedAtTheEnd() {
        assertEquals(
            listOf("app:youtube", "a11y:click:Search|بحث", "a11y:type:weather Morocco", "a11y:ime_enter"),
            AndroidActionRouter.routeSequence("قلب ليا على weather Morocco ف يوتيوب")
        )
        assertEquals(
            listOf("app:youtube", "a11y:click:Search|بحث", "a11y:type:beginner Kotlin", "a11y:ime_enter"),
            AndroidActionRouter.routeSequence("search for beginner Kotlin on YouTube")
        )
    }

    @Test fun doesNotSplitWordsInsideTypedTextAsCommandSeparators() {
        assertEquals(
            listOf("a11y:type:cats and dogs then birds"),
            AndroidActionRouter.routeSequence("type: cats and dogs then birds")
        )
    }

    @Test fun routesEnglishChainedUiActions() {
        assertEquals(
            listOf("app:youtube", "a11y:click:Search", "a11y:type:Hello NOVA"),
            AndroidActionRouter.routeSequence("open YouTube then click Search then type: Hello NOVA")
        )
    }

    @Test fun routineTapPlansDoNotRequireConfirmation() {
        val plan = DeviceTaskPlanFactory.create(
            planId = "unsafe_retry",
            request = "Tap once",
            actions = listOf("a11y:click:Continue")
        ) ?: throw AssertionError("Expected a valid no-retry plan")
        assertEquals(0, plan.steps.single().retryLimit)
        assertTrue(!plan.steps.single().requiresConfirmation)
    }

    @Test fun devicePlanFactoryCreatesOrderedDependenciesAndRejectsPartialPlans() {
        val plan = DeviceTaskPlanFactory.create(
            planId = "ordered_device",
            request = "Open YouTube then click Search",
            actions = listOf("app:youtube", "a11y:click:Search")
        ) ?: throw AssertionError("Expected the command plan to be valid")
        assertEquals(emptyList<String>(), plan.steps[0].dependsOn)
        assertEquals(listOf("step_1"), plan.steps[1].dependsOn)
        assertTrue(!plan.steps[1].requiresConfirmation)
        assertNull(DeviceTaskPlanFactory.create(
            planId = "partial",
            request = "Partially understood",
            actions = listOf("app:youtube", "unknown:action")
        ))
    }
}
