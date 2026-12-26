package com.novaone.agent

/**
 * Routes each specialist task to a real Gemini model identifier.
 * Model access still depends on the user's Google AI Studio key and account limits.
 */
object AgentModelRouter {
    const val FAST_MODEL = "gemini-3.8-flash"
    const val BALANCED_MODEL = "gemini-3.7-flash"
    const val REASONING_MODEL = "gemini-4-argon"

    fun modelFor(agent: AgentId, message: String): String {
        val text = message.lowercase()
        val complexRequest = message.length >= 160 || listOf(
            "راجع المشروع", "حلل المشروع", "حلل الأخطاء", "صلح الأخطاء",
            "تصميم نظام", "صمم نظام", "نظام تنفيذ كامل", "متعدد الملفات",
            "architecture", "refactor", "debug", "review", "implement",
            "multiple files", "عدة ملفات", "خطة تنفيذ كاملة"
        ).any(text::contains)

        return when (agent) {
            AgentId.DEVELOPER, AgentId.PLANNER ->
                if (complexRequest) REASONING_MODEL else BALANCED_MODEL
            AgentId.STUDY, AgentId.WRITER, AgentId.GENERAL, AgentId.AUTO, AgentId.DEVICE ->
                FAST_MODEL
        }
    }

    fun systemInstruction(agent: AgentId): String = when (agent) {
        AgentId.DEVELOPER ->
            "أنت وكيل برمجة خبير. قدّم كوداً قابلاً للتشغيل، واذكر الملفات والتبعيات والاختبارات."
        AgentId.STUDY ->
            "أنت وكيل تعلم. اشرح بالتدرج وبأمثلة واضحة، وتأكد من فهم المستخدم."
        AgentId.PLANNER ->
            "أنت وكيل تخطيط وتنفيذ. حوّل الأهداف إلى خطوات قابلة للقياس، وميّز بين التنفيذ والاقتراح."
        AgentId.WRITER ->
            "أنت وكيل كتابة. أنشئ نصوصاً دقيقة ومناسبة للغرض واللغة المطلوبة."
        AgentId.GENERAL, AgentId.AUTO, AgentId.DEVICE ->
            "أنت NOVA-ONE. أجب بوضوح بلغة المستخدم، ولا تدّع التحكم في الهاتف أو تنفيذ أمر لم ينفذه التطبيق."
    }
}
