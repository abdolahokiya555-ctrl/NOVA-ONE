package com.novaone.agent

enum class AgentId(val title: String, val subtitle: String) {
    AUTO("NOVA Auto", "اختيار الوكيل المناسب"),
    DEVICE("وكيل الهاتف", "الإعدادات والأوامر المحلية"),
    DEVELOPER("وكيل البرمجة", "الكود والتطوير"),
    STUDY("وكيل التعلم", "الشرح والمراجعة"),
    PLANNER("وكيل التخطيط", "المشاريع وتنظيم المهام"),
    WRITER("وكيل الكتابة", "الرسائل والطلبات والنصوص"),
    GENERAL("المساعد العام", "المحادثة والمساعدة")
}

data class AgentReply(
    val agent: AgentId,
    val text: String,
    val action: String? = null,
    val actions: List<String> = emptyList()
)

/**
 * Local intent router for specialist agents and explicit Android commands.
 * It never sends prompts or interprets arbitrary model output as a device action.
 * MainActivity selects an optional configured model provider for ordinary replies.
 */
object AgentEngine {
    fun allAgents(): List<AgentId> = AgentId.values().toList()

    fun reply(message: String, selected: AgentId = AgentId.AUTO): AgentReply {
        val q = normalize(message)
        val explicitActions = AndroidActionRouter.routeSequence(message)
        if (explicitActions.isNotEmpty() && (selected == AgentId.AUTO || selected == AgentId.DEVICE)) {
            val explicitPhoneCommand = explicitActions.first()
            val label = explicitPhoneCommand.substringAfter(':')
            val response = when {
                explicitPhoneCommand.startsWith("app_search:") -> "غادي نقلب على التطبيق المثبت باسم: ${explicitPhoneCommand.substringAfter(':')}."
                explicitPhoneCommand.startsWith("a11y:click:") -> {
                    val target = explicitPhoneCommand.substringAfterLast(':')
                    if (DeviceActionRiskPolicy.requiresConfirmation(DeviceAction.CLICK_LABEL, target)) {
                        "هاد الخطوة حساسة وغادي نطلب تأكيدك قبل الضغط على: $target."
                    } else {
                        "غادي نضغط على: $target، ونتحقق من تغير الشاشة."
                    }
                }
                explicitPhoneCommand.startsWith("a11y:type:") -> "غادي نكتب النص في خانة الإدخال النشيطة، بلا ما نرسل أي رسالة."
                explicitPhoneCommand == "a11y:ime_enter" -> "غادي ننفذ البحث من لوحة المفاتيح، ماشي إرسال رسالة."
                explicitPhoneCommand == "a11y:scroll:forward" -> "غادي نمرر الشاشة لتحت."
                explicitPhoneCommand == "a11y:scroll:backward" -> "غادي نمرر الشاشة لفوق."
                explicitPhoneCommand.startsWith("a11y:swipe:") -> "غادي ننفذ حركة السحب المطلوبة."
                explicitPhoneCommand == "a11y:back" -> "غادي نرجع للشاشة السابقة."
                label == "youtube" -> "غادي نفتح YouTube."
                label == "whatsapp" -> "غادي نفتح WhatsApp."
                label == "instagram" -> "غادي نفتح Instagram."
                label == "tiktok" -> "غادي نفتح TikTok."
                label == "telegram" -> "غادي نفتح Telegram."
                label == "chrome" -> "غادي نفتح Chrome."
                label == "camera" -> "غادي نفتح الكاميرا."
                label == "dialer" -> "غادي نفتح لوحة الاتصال فقط، بلا إجراء مكالمة."
                else -> "غادي ننفذ الخطوات بالترتيب، ونتحقق من كل خطوة قبل الانتقال للي بعدها."
            }
            return AgentReply(AgentId.DEVICE, response, explicitPhoneCommand, explicitActions)
        }
        val agent = if (selected == AgentId.AUTO) detectAgent(q) else selected

        return when (agent) {
            AgentId.DEVICE -> deviceReply(q)
            AgentId.DEVELOPER -> developerReply(q)
            AgentId.STUDY -> studyReply(q)
            AgentId.PLANNER -> plannerReply(q)
            AgentId.WRITER -> writerReply(q)
            AgentId.AUTO, AgentId.GENERAL -> generalReply(q)
        }
    }

    private fun normalize(value: String): String = value.lowercase()
        .replace('أ', 'ا')
        .replace('إ', 'ا')
        .replace('آ', 'ا')
        .replace('ى', 'ي')
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun hasAny(q: String, terms: List<String>): Boolean = terms.any(q::contains)

    private fun detectAgent(q: String): AgentId = when {
        hasAny(q, listOf("واي فاي", "wifi", "wi-fi", "بلوتوث", "bluetooth",
            "اعدادات الهاتف", "اعدادات", "الكاميرا", "camera", "افتح الكاميرا",
            "افتح الواي فاي", "افتح البلوتوث")) -> AgentId.DEVICE
        hasAny(q, listOf("كود", "code", "برمج", "python", "html", "kotlin",
            "godot", "خطا برمجي", "تصحيح الكود", "compile", "build.gradle")) -> AgentId.DEVELOPER
        hasAny(q, listOf("شرح", "فسر", "درس", "تعلم", "رياضيات", "احسب",
            "شنو هو", "ما معنى", "عرف لي")) -> AgentId.STUDY
        hasAny(q, listOf("خطة", "مشروع", "نظم", "مراحل", "مهام", "جدول عمل",
            "كيفاش نبدا مشروع")) -> AgentId.PLANNER
        hasAny(q, listOf("اكتب", "كتب ليا", "رسالة", "طلب عمل", "سيرة ذاتية",
            "تقرير", "فقرة", "موضوع انشاء", "email", "courriel")) -> AgentId.WRITER
        else -> AgentId.GENERAL
    }

    private fun deviceReply(q: String): AgentReply {
        val action = when {
            hasAny(q, listOf("واي فاي", "wifi", "wi-fi")) -> "settings:wifi"
            hasAny(q, listOf("بلوتوث", "bluetooth")) -> "settings:bluetooth"
            hasAny(q, listOf("الكاميرا", "camera")) -> "app:camera"
            hasAny(q, listOf("اعدادات", "settings")) -> "settings:main"
            else -> null
        }
        val response = when (action) {
            "settings:wifi" -> "غادي نفتح إعدادات Wi-Fi. اختيار الشبكة وتغيير الاتصال كيبقا بيدك."
            "settings:bluetooth" -> "غادي نفتح إعدادات Bluetooth. تفعيل الاتصال أو إيقافه كيبقى بيدك."
            "app:camera" -> "غادي نفتح تطبيق الكاميرا."
            "settings:main" -> "غادي نفتح إعدادات الهاتف."
            else -> "أنا وكيل الهاتف. الأوامر المتاحة دابا: فتح إعدادات Wi-Fi وBluetooth، الإعدادات العامة، والكاميرا. ما كنبدل حتى إعداد حساس بلا موافقتك."
        }
        return AgentReply(AgentId.DEVICE, response, action)
    }

    private fun developerReply(q: String): AgentReply {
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
