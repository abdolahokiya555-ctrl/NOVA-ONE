package com.novaone.agent

import com.novaone.agent.executor.NovaCommand
import com.novaone.agent.executor.NovaCommandFactory
import java.util.UUID

enum class AgentId(val title: String, val subtitle: String) {
    AUTO("NOVA Auto", "اختيار الوكيل المناسب"),
    DEVICE("وكيل الهاتف", "الإعدادات والأوامر المحلية"),
    DEVELOPER("وكيل البرمجة", "الكود والتطوير"),
    STUDY("وكيل التعلم", "الشرح والمراجعة"),
    PLANNER("وكيل التخطيط", "المشاريع وتنظيم المهام"),
    WRITER("وكيل الكتابة", "الرسائل والطلبات والنصوص"),
    GENERAL("المساعد العام", "المحادثة والمساعدة"),
    BROWSER("وكيل الويب", "تصفح المواقع والبحث عبر السيرفر"),
    AUTOMATION("وكيل المهام", "تنفيذ المهام متعددة الخطوات")
}

data class AgentReply(
    val agent: AgentId,
    val text: String,
    val command: NovaCommand? = null,
    val localTask: String? = null
)

/**
 * Offline skill router. It deliberately does not pretend to be a generative AI.
 * Replace the reply provider behind this boundary when a tested on-device LLM
 * is added. No user message is sent to a server.
 */
object AgentEngine {
    fun allAgents(): List<AgentId> = AgentId.values().toList()

    fun reply(message: String, selected: AgentId = AgentId.AUTO): AgentReply {
        val q = normalize(message)
        val agent = if (selected == AgentId.AUTO) detectAgent(q) else selected

        return when (agent) {
            AgentId.DEVICE -> deviceReply(q)
            AgentId.DEVELOPER -> developerReply(q)
            AgentId.STUDY -> studyReply(q)
            AgentId.PLANNER -> plannerReply(q)
            AgentId.WRITER -> writerReply(q)
            AgentId.AUTO, AgentId.GENERAL -> generalReply(q)
            AgentId.BROWSER -> AgentReply(AgentId.BROWSER, "غادي نرسل مهمة الويب لمحرك التصفح السحابي إذا كان مربوطاً.")
            AgentId.AUTOMATION -> AgentReply(AgentId.AUTOMATION, "غادي نرسل المهمة متعددة الخطوات لمحرك التنفيذ السحابي إذا كان مربوطاً.")
        }
    }

    private fun normalize(value: String): String = value.lowercase()
        .replace('أ', 'ا')
        .replace('إ', 'ا')
        .replace('آ', 'ا')
        .replace(Regex("[\\u064B-\\u065F\\u0670\\u0640]"), "")
        .replace(Regex("[،؛,.!?؟]+"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun hasAny(q: String, terms: List<String>): Boolean = terms.any(q::contains)

    private fun detectAgent(q: String): AgentId = when {
        hasAny(q, listOf("دخل للتطبيق غودوت", "دخل لغودوت", "فتح غودوت", "شغل غودوت", "افتح غودوت", "open godot", "launch godot")) -> AgentId.DEVICE
        hasAny(q, listOf("واي فاي", "wifi", "wi-fi", "بلوتوث", "bluetooth", "اضغط", "انقر", "نقر على", "كليك على", "كليكي على", "ضغط على",
            "اعدادات الهاتف", "اعدادات", "الكاميرا", "camera", "افتح الكاميرا",
            "افتح الواي فاي", "افتح البلوتوث", "رجع", "للخلف", "back", "home",
            "الشاشة الرئيسية", "للشاشة الرئيسية", "الرئيسية", "رجعني", "سير للرئيسية", "مشي للرئيسية", "الاشعارات", "الاعدادات السريعة", "لوحة الاختصارات",
            "الاختصارات السريعة", "quick settings", "quick_settings", "settings",
            "مرر للاعلى", "مرر للاسفل", "سكرول", "ضغط على", "انقر على", "افتح تطبيق", "شغل تطبيق", "دخل للتطبيق", "دخل لتطبيق", "دخل لانستغرام", "دخل لتيكتوك", "افتح يوتيوب", "افتح واتساب", "افتح تيليجرام", "افتح كروم", "شغل يوتيوب", "سير ليوتيوب", "مشي ليوتيوب", "كتب في", "اكتب في", "التطبيقات المفتوحة", "قائمة التطبيقات", "قفل الهاتف", "قفل الشاشة", "قائمة الطاقة")) || (q.startsWith("افتح ") && !hasAny(q, listOf("موقع", "website", "صفحة ويب", "الرابط", "bluetooth", "بلوتوث"))) || q.startsWith("شغل ") || q.startsWith("سير ل") || q.startsWith("مشي ل") || q.startsWith("دخل ل") -> AgentId.DEVICE
        hasAny(q, listOf("تصفح", "المتصفح", "موقع", "مواقع", "website", "browser", "browse", "افتح موقع", "ابحث في الانترنت")) -> AgentId.BROWSER
        hasAny(q, listOf("نفذ المهمة", "نفذ المهام", "نفذ ليا", "أتمتة", "automation", "خطوات تلقائية", "دير هاد المهمة")) -> AgentId.AUTOMATION
        hasAny(q, listOf("كود", "code", "برمج", "python", "html", "kotlin",
            "godot", "خطا برمجي", "تصحيح الكود", "compile", "build.gradle",
            "قاد لعبة", "صايب لعبة", "صنع لعبة", "بني لعبة", "انشئ لعبة", "لعبة رعب", "لعبة ثلاثية الابعاد", "create a game")) -> AgentId.DEVELOPER
        hasAny(q, listOf("شرح", "فسر", "درس", "تعلم", "رياضيات", "احسب",
            "شنو هو", "ما معنى", "عرف لي")) -> AgentId.STUDY
        hasAny(q, listOf("خطة", "مشروع", "نظم", "مراحل", "مهام", "جدول عمل",
            "كيفاش نبدا مشروع")) -> AgentId.PLANNER
        hasAny(q, listOf("اكتب", "كتب ليا", "رسالة", "طلب عمل", "سيرة ذاتية",
            "تقرير", "فقرة", "موضوع انشاء", "email", "courriel")) -> AgentId.WRITER
        else -> AgentId.GENERAL
    }

    private fun deviceReply(q: String): AgentReply {
        val tapTarget = when {
            q.contains("اضغط على ") -> q.substringAfter("اضغط على ").trim()
            q.contains("انقر على ") -> q.substringAfter("انقر على ").trim()
            q.contains("ضغط على ") -> q.substringAfter("ضغط على ").trim()
            q.startsWith("اضغط ") -> q.removePrefix("اضغط ").removePrefix("على ").trim()
            q.startsWith("انقر ") -> q.removePrefix("انقر ").removePrefix("على ").trim()
            q.startsWith("نقر ") -> q.removePrefix("نقر ").removePrefix("على ").trim()
            q.startsWith("كليك ") -> q.removePrefix("كليك ").removePrefix("على ").trim()
            q.startsWith("كليكي ") -> q.removePrefix("كليكي ").removePrefix("على ").trim()
            else -> ""
        }
        val launchTarget = when {
            q.contains("افتح تطبيق ") -> q.substringAfter("افتح تطبيق ").trim()
            q.contains("شغل تطبيق ") -> q.substringAfter("شغل تطبيق ").trim()
            q.startsWith("دخل للتطبيق ") -> q.removePrefix("دخل للتطبيق ").trim()
            q.startsWith("دخل لتطبيق ") -> q.removePrefix("دخل لتطبيق ").trim()
            q.startsWith("دخل ل") -> q.removePrefix("دخل ل").trim()
            q.startsWith("افتح ") && !hasAny(q, listOf("اعدادات", "واي فاي", "wifi", "wi-fi", "بلوتوث", "bluetooth", "الكاميرا", "camera", "الاشعارات", "notifications", "الرئيسية", "الاختصارات السريعة", "لوحة الاختصارات", "quick settings", "quick_settings")) -> q.removePrefix("افتح ").trim()
            q.startsWith("شغل ") && !hasAny(q, listOf("الكاميرا", "camera", "الاعدادات", "واي فاي", "wifi", "wi-fi", "بلوتوث", "الاشعارات", "الرئيسية")) -> q.removePrefix("شغل ").trim()
            q.startsWith("سير ل") && !hasAny(q, listOf("الرئيسية", "لرئيسية", "الاعدادات", "واي فاي", "wifi", "بلوتوث")) -> q.removePrefix("سير ل").trim()
            q.startsWith("مشي ل") && !hasAny(q, listOf("الرئيسية", "لرئيسية", "الاعدادات", "واي فاي", "wifi", "بلوتوث")) -> q.removePrefix("مشي ل").trim()
            else -> ""
        }
        val typeText = when {
            q.contains("اكتب في الحقل ") -> q.substringAfter("اكتب في الحقل ").trim()
            q.contains("كتب في الحقل ") -> q.substringAfter("كتب في الحقل ").trim()
            q.contains("كتب في ") -> q.substringAfter("كتب في ").trim()
            q.contains("اكتب ") -> q.substringAfter("اكتب ").trim()
            else -> ""
        }
        val action = when {
            hasAny(q, listOf("غودوت", "godot")) && hasAny(q, listOf("دخل", "افتح", "فتح", "شغل", "open", "launch")) -> "launch:godot"
            launchTarget.isNotBlank() -> "launch:$launchTarget"
            typeText.isNotBlank() -> "type:$typeText"
            tapTarget.isNotBlank() -> "tap:$tapTarget"
            hasAny(q, listOf("واي فاي", "wifi", "wi-fi")) -> "wifi"
            hasAny(q, listOf("بلوتوث", "bluetooth")) -> "bluetooth"
            hasAny(q, listOf("الكاميرا", "camera")) -> "camera"
            // Specific quick-settings phrases must precede the generic settings keyword.
            hasAny(q, listOf("الاعدادات السريعة", "لوحة الاختصارات", "الاختصارات السريعة")) -> "quick_settings"
            hasAny(q, listOf("اعدادات", "settings")) -> "settings"
            hasAny(q, listOf("رجعني للرئيسية", "رجعني للشاشة الرئيسية", "سير للرئيسية", "مشي للرئيسية", "اذهب للرئيسية", "الشاشة الرئيسية", "للشاشة الرئيسية", "الرئيسية", "home")) -> "home"
            hasAny(q, listOf("رجع", "للخلف", "back")) -> "back"
            hasAny(q, listOf("الاشعارات", "افتح الاشعارات")) -> "notifications"
            hasAny(q, listOf("مرر للاعلى", "سكرول للاعلى", "scroll up")) -> "scroll_up"
            hasAny(q, listOf("مرر للاسفل", "سكرول للاسفل", "scroll down")) -> "scroll_down"
            hasAny(q, listOf("التطبيقات المفتوحة", "قائمة التطبيقات")) -> "recents"
            hasAny(q, listOf("قفل الهاتف", "قفل الشاشة")) -> "lock_screen"
            hasAny(q, listOf("قائمة الطاقة", "قائمة التشغيل")) -> "power_dialog"
            else -> null
        }
        val response = when {
            action?.startsWith("launch:") == true -> "غادي نقلب على التطبيق بالاسم ونفتحو بعد التأكيد."
            action?.startsWith("type:") == true -> "غادي نكتب النص فالحقل النشيط فقط، بعد التأكيد."
            action?.startsWith("tap:") == true -> "غادي نحاول نضغط على العنصر اللي سميتي بعد التأكيد."
            action == "wifi" -> "غادي نفتح إعدادات Wi-Fi. اختيار الشبكة وتغيير الاتصال كيبقا بيدك."
            action == "bluetooth" -> "غادي نفتح إعدادات Bluetooth. التغيير كيبقى بيدك."
            action == "camera" -> "غادي نفتح تطبيق الكاميرا بلا تصوير تلقائي."
            action == "settings" -> "غادي نفتح إعدادات الهاتف."
            action == "back" -> "غادي نرجع للشاشة السابقة."
            action == "home" -> "غادي نرجع للشاشة الرئيسية."
            action == "notifications" -> "غادي نفتح الإشعارات."
            action == "quick_settings" -> "غادي نفتح الإعدادات السريعة."
            action == "scroll_up" -> "غادي نمرر الشاشة للأعلى."
            action == "scroll_down" -> "غادي نمرر الشاشة للأسفل."
            action == "recents" -> "غادي نعرض التطبيقات المفتوحة مؤخراً."
            action == "lock_screen" -> "غادي نقفل الشاشة بعد التأكيد."
            action == "power_dialog" -> "غادي نعرض قائمة الطاقة فقط."
            else -> "أنا وكيل الهاتف. نقدر نفتح التطبيقات بالاسم، وننفذ الرجوع والرئيسية والتطبيقات المفتوحة والإشعارات والإعدادات السريعة والتمرير والضغط على عنصر ظاهر والكتابة فالحقل النشيط بعد تفعيل إمكانية الوصول. الأوامر كتحتاج تأكيدك."
        }
        val command = action?.let { NovaCommandFactory.fromDeviceActionSpec(UUID.randomUUID().toString(), it) }
        return AgentReply(AgentId.DEVICE, response, command)
    }

    private fun developerReply(q: String): AgentReply {
        if (hasAny(q, listOf("قاد لعبة", "صايب لعبة", "صنع لعبة", "بني لعبة", "أنشئ لعبة", "انشئ لعبة", "لعبة رعب", "لعبة ثلاثية الابعاد", "godot project", "create a game"))) {
            return AgentReply(
                AgentId.DEVELOPER,
                "غادي نبني مشروع Godot 4 ثلاثي الأبعاد قابل للاستيراد والتشغيل، فيه عالم وممرات وإضاءة ومصباح ومفاتيح وظل كيتبع اللاعب وهدف للهروب. غادي نصدره ZIP فـ Downloads.",
                null,
                "godot:create_horror_game"
            )
        }
        val answer = when {
            q.contains("python") -> "Python لغة برمجة عامة. مثال:\n\nname = \"NOVA\"\nprint(name)\n\nالمتغير name كيخزن النص، وprint كتعرضو. نقدر نشرح ليك الشروط والحلقات والدوال خطوة بخطوة."
            q.contains("html") -> "HTML كتحدد بنية صفحة الويب. مثال:\n\n<h1>مرحبا</h1>\n<p>هذه فقرة.</p>\n\nCSS للتصميم وJavaScript للتفاعل."
            q.contains("godot") -> "فـ Godot، كل Scene كتجمع Nodes، وكل Node عندها دور. GDScript كتضيف السلوك. نبداو بمشهد رئيسي، نضيفو Node2D أو Node3D، ومن بعد سكربت ونختبرو التشغيل."
            q.contains("kotlin") -> "Kotlin هي اللغة المستعملة فـ NOVA-ONE. مثال:\n\nval name = \"NOVA\"\nprintln(name)\n\nval للمتغير الثابت وvar للمتغير القابل للتغيير."
            hasAny(q, listOf("خطا", "error", "bug", "مشكل فالكود", "ماكيخدمش")) -> "صيفط ليا رسالة الخطأ كاملة والملف أو المقطع المرتبط بها. غادي نحدد السبب ونقترح إصلاحاً، وما غاديش نخمن من غير الأدلة."
            else -> "وكيل البرمجة حاضر لمساعدتك فـ Python وHTML وKotlin وGodot. نقدر نفسر الكود ونراجع الأخطاء. توليد مشاريع كبيرة بشكل مستقل مازال محتاج دمج نموذج لغوي محلي حقيقي."
        }
        return AgentReply(AgentId.DEVELOPER, answer)
    }

    private fun studyReply(q: String): AgentReply {
        val answer = when {
            hasAny(q, listOf("رياضيات", "احسب", "عملية حسابية")) -> "كتب العملية الحسابية كاملة. غادي نقسم الحل لمراحل ونوضح علاش استعملنا كل خطوة، ماشي غير نعطيك النتيجة."
            hasAny(q, listOf("شنو هو", "ما معنى", "عرف لي")) -> "نشرح ليك المفهوم بهاد الترتيب: تعريف بسيط، مثال من الواقع، ثم خلاصة قصيرة. كتب اسم المفهوم أو الموضوع."
            hasAny(q, listOf("درس", "تعلم", "راجع", "مراجعة")) -> "نقسمو الدرس لأجزاء صغيرة: الفكرة الأساسية، مثال تطبيقي، تمرين قصير، ثم التصحيح. كتب عنوان الدرس والمستوى الدراسي."
            else -> "أنا وكيل التعلم. نقدر نعاونك فالشرح والتبسيط والمراجعة. عطيني السؤال أو عنوان الدرس."
        }
        return AgentReply(AgentId.STUDY, answer)
    }

    private fun plannerReply(q: String): AgentReply {
        val answer = "غادي ننظم المشروع على مراحل واضحة:\n\n1. تحديد الهدف والنتيجة المطلوبة.\n2. جمع المتطلبات والقيود.\n3. تصميم البنية والواجهات.\n4. التنفيذ على أجزاء صغيرة.\n5. الاختبار وإصلاح الأخطاء.\n6. تجهيز إصدار قابل للاستعمال.\n\nكتب وصف المشروع والموارد المتاحة باش نخصص الخطة."
        return AgentReply(AgentId.PLANNER, answer)
    }

    private fun writerReply(q: String): AgentReply {
        val answer = when {
            q.contains("طلب عمل") -> "نموذج طلب عمل:\n\nإلى السيد/السيدة [المسؤول]\nالموضوع: طلب عمل\n\nيشرفني أن أتقدم إليكم بطلبي هذا قصد الاستفادة من فرصة عمل داخل مؤسستكم. أؤكد استعدادي للتعلم وتحمل المسؤولية والالتزام بمتطلبات العمل.\n\nوتفضلوا بقبول فائق الاحترام.\nالاسم: [اسمك]\nالهاتف: [رقم التواصل]"
            hasAny(q, listOf("سيرة ذاتية", "cv")) -> "نقدر نجهز ليك CV منظم فيه: المعلومات المهنية، الهدف، التكوين، المهارات، التجارب والتداريب. عطيني المعطيات اللي بغيتي تدخل، وما ترسلش كلمات السر أو معلومات حساسة."
            else -> "أنا وكيل الكتابة. نقدر نصيغ رسائل، طلبات إدارية، تقارير، فقرات وسير ذاتية. عطيني الموضوع، الجهة اللي غادي تقرا النص، واللغة المطلوبة."
        }
        return AgentReply(AgentId.WRITER, answer)
    }

    private fun generalReply(q: String): AgentReply {
        val answer = when {
            hasAny(q, listOf("مرحبا", "السلام", "سلام")) -> "مرحبا بك فـ NOVA-ONE. اختار وكيلاً من الشريط أو خلي Auto يختار حسب رسالتك."
            hasAny(q, listOf("اسمك", "شكون نتا")) -> "أنا NOVA-ONE، مساعد أندرويد فيه توجيه لوكلاء ومهارات محلية وأوامر محدودة."
            q.contains("شكرا") -> "مرحبا. هدفي نعطيك جواب واضح ونبين ليك الحدود ديال الإمكانيات."
            else -> "وصلاتني رسالتك. نقدر نوجّه الطلب لوكيل الهاتف أو البرمجة أو التعلم أو التخطيط أو الكتابة. ملاحظة: هاد النسخة كتستعمل مهارات محلية مبرمجة، ومازال ما فيهاش نموذج لغوي توليدي؛ لذلك ما غاديش ندّعي أنها كتفهم أي سؤال بحال ChatGPT."
        }
        return AgentReply(AgentId.GENERAL, answer)
    }
}
