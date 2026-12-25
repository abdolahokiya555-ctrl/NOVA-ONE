package com.novaone.agent

enum class AgentId(val title: String, val subtitle: String) {
    AUTO("NOVA Auto", "اختيار الوكيل المناسب"),
    DEVICE("وكيل الهاتف", "الإعدادات والأوامر المحلية"),
    DEVELOPER("وكيل البرمجة", "الكود والتطوير"),
    STUDY("وكيل التعلم", "الشرح والتبسيط"),
    PLANNER("وكيل التخطيط", "المشاريع وتنظيم المهام"),
    GENERAL("المساعد العام", "المحادثة والمساعدة")
}

data class AgentReply(
    val agent: AgentId,
    val text: String,
    val action: String? = null
)

/**
 * Local agent router. This version runs entirely on-device and uses deterministic
 * skills; it is not a generative language model. A real local LLM can be plugged
 * into this boundary later without changing the UI.
 */
object AgentEngine {
    fun allAgents(): List<AgentId> = AgentId.values().toList()

    fun reply(message: String, selected: AgentId = AgentId.AUTO): AgentReply {
        val q = message.lowercase()
        val agent = if (selected == AgentId.AUTO) detectAgent(q) else selected

        if (agent == AgentId.DEVICE) return deviceReply(q)
        if (agent == AgentId.DEVELOPER) return developerReply(q)
        if (agent == AgentId.STUDY) return studyReply(q)
        if (agent == AgentId.PLANNER) return plannerReply(q)
        return generalReply(q)
    }

    private fun detectAgent(q: String): AgentId = when {
        listOf("واي فاي", "wifi", "wi-fi", "بلوتوث", "bluetooth", "الإعدادات", "settings", "الكاميرا", "camera", "افتح").any { q.contains(it) } -> AgentId.DEVICE
        listOf("كود", "code", "برمج", "python", "html", "kotlin", "godot", "خطأ برمجي").any { q.contains(it) } -> AgentId.DEVELOPER
        listOf("شرح", "فسر", "درس", "تعلم", "رياضيات", "احسب", "شنو هو").any { q.contains(it) } -> AgentId.STUDY
        listOf("خطة", "مشروع", "نظم", "برمج ليا", "مراحل", "مهام").any { q.contains(it) } -> AgentId.PLANNER
        else -> AgentId.GENERAL
    }

    private fun deviceReply(q: String): AgentReply {
        val action = when {
            q.contains("واي فاي") || q.contains("wifi") || q.contains("wi-fi") -> "wifi"
            q.contains("بلوتوث") || q.contains("bluetooth") -> "bluetooth"
            q.contains("الكاميرا") || q.contains("camera") -> "camera"
            q.contains("الإعدادات") || q.contains("settings") -> "settings"
            else -> null
        }
        val response = when (action) {
            "wifi" -> "غادي نفتح إعدادات Wi-Fi. اختيار الشبكة وتغيير الاتصال كيبقا بيدك."
            "bluetooth" -> "غادي نفتح إعدادات Bluetooth. فعّل أو عطّل الاتصال من إعدادات أندرويد."
            "camera" -> "غادي نحاول نفتح تطبيق الكاميرا."
            "settings" -> "غادي نفتح إعدادات الهاتف."
            else -> "أنا وكيل الهاتف. الأوامر المتاحة حالياً: فتح Wi-Fi، Bluetooth، الإعدادات، والكاميرا. التحكم الحساس كيتطلب موافقتك."
        }
        return AgentReply(AgentId.DEVICE, response, action)
    }

    private fun developerReply(q: String): AgentReply {
        val answer = when {
            q.contains("python") -> "Python لغة برمجة سهلة نسبياً. كتستعمل المتغيرات لتخزين القيم، والشروط لاتخاذ القرار، والحلقات لتكرار الأوامر. مثال بسيط: print(\"Salam NOVA\")"
            q.contains("html") -> "HTML كتحدد بنية صفحة الويب. كتستعمل عناصر بحال <h1> للعنوان و <p> للفقرة و <button> للزر. التنسيق كيتدار غالباً بـ CSS والسلوك بـ JavaScript."
            q.contains("godot") -> "فـ Godot، المشهد Scene كيجمع Nodes، والسكربت GDScript كيعطيها السلوك. البداية العملية: Scene رئيسية، Node2D أو Node3D، ثم سكربت صغير وتجربة التشغيل."
            q.contains("kotlin") -> "Kotlin هي اللغة المستعملة فهاد التطبيق. مثال: val name = \"NOVA\" ثم println(name). المتغير val ثابت و var قابل للتغيير."
            else -> "وكيل البرمجة حاضر. نقدر نشرح مفاهيم Python وHTML وKotlin وGodot ونعاونك تفهم الأخطاء. مولّد الكود المتقدم وربط نموذج لغوي مازال ما مدمجينش فهاد الإصدار."
        }
        return AgentReply(AgentId.DEVELOPER, answer)
    }

    private fun studyReply(q: String): AgentReply {
        val answer = when {
            q.contains("رياضيات") || q.contains("احسب") -> "وكيل التعلم يقدر يشرح الحساب خطوة بخطوة. كتب العملية كاملة، وغادي نبيّن طريقة الحل والنتيجة بلا ما نقفز على المراحل."
            q.contains("شنو هو") -> "نقدر نفسّر المفهوم بطريقة مبسطة: تعريف قصير، مثال من الواقع، ثم خلاصة. كتب ليا اسم الموضوع اللي بغيتي تفهم."
            q.contains("درس") || q.contains("تعلم") -> "باش تتعلم مزيان، نقسمو الموضوع لأجزاء صغيرة: الفكرة الأساسية، مثال تطبيقي، تمرين قصير، ثم تصحيح. عطيني عنوان الدرس."
            else -> "أنا وكيل التعلم. نقدر نعاونك فالشرح والتبسيط والمراجعة. كتب السؤال أو الدرس اللي بغيتي."
        }
        return AgentReply(AgentId.STUDY, answer)
    }

    private fun plannerReply(q: String): AgentReply {
        val answer = "وكيل التخطيط خدام محلياً. أي مشروع نقسموه إلى: 1) الهدف والمتطلبات، 2) التصميم، 3) التنفيذ على مراحل، 4) الاختبار وإصلاح الأخطاء، 5) إصدار قابل للاستعمال. عطيني وصف المشروع باش نبني ليك خطة دقيقة."
        return AgentReply(AgentId.PLANNER, answer)
    }

    private fun generalReply(q: String): AgentReply {
        val answer = when {
            q.contains("مرحبا") || q.contains("السلام") || q == "سلام" -> "مرحبا! أنا NOVA-ONE. اختار وكيلاً من الشريط أو خلّي Auto يختار حسب رسالتك."
            q.contains("اسمك") || q.contains("شكون نتا") -> "أنا NOVA-ONE، مساعد محلي فيه نظام توجيه للوكلاء وأوامر هاتف محدودة."
            q.contains("شكرا") -> "مرحبا، الخدمة ديالي نعاونك بمعلومات واضحة بلا ما نخترع أجوبة."
            else -> "وصلاتني رسالتك. المحرك الحالي كيوجّه الطلبات لوكلاء متخصصين محلياً، ولكن مازال ما فيهش نموذج لغوي توليدي. نقدر نخدم الأوامر والمهارات المبرمجة، وما غاديش نخترع جواب على سؤال ما عنديش عليه معرفة."
        }
        return AgentReply(AgentId.GENERAL, answer)
    }
}
