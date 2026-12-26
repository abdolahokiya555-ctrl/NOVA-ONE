package com.novaone.agent

/**
 * Low-friction default: routine navigation and data entry run without repeated
 * prompts. Destructive, financial, publishing, sharing, and send actions require
 * one explicit approval before the plan starts.
 */
object DeviceActionRiskPolicy {
    private val sensitiveLabels = listOf(
        "delete", "remove", "erase", "clear data", "factory reset",
        "buy", "purchase", "pay", "payment", "checkout", "transfer",
        "send", "submit", "publish", "post", "share", "confirm",
        "unsubscribe", "حذف", "مسح", "إزالة", "ازالة", "شراء", "اشتر",
        "دفع", "ادفع", "إرسال", "ارسال", "أرسل", "ارسل", "نشر",
        "شارك", "مشاركة", "تحويل", "تأكيد", "تاكيد", "موافق",
        "اشتراك", "إلغاء الاشتراك", "الغاء الاشتراك", "إعادة ضبط المصنع"
    )

    fun requiresConfirmation(action: DeviceAction, argument: String): Boolean {
        if (action != DeviceAction.CLICK_LABEL) return false
        val normalized = argument.lowercase()
            .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
            .replace(Regex("\\s+"), " ").trim()
        return sensitiveLabels.any { label ->
            val token = label.lowercase()
                .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
            Regex("(^|[^\\p{L}\\p{N}])" + Regex.escape(token) + "([^\\p{L}\\p{N}]|$)")
                .containsMatchIn(normalized)
        }
    }
}

/**
 * Converts only explicit allow-listed router actions into a sequential task plan.
 * Unsupported actions reject the whole plan; partial execution is never returned.
 */
object DeviceTaskPlanFactory {

    fun create(
        planId: String,
        request: String,
        actions: List<String>
    ): TaskPlan? {
        if (planId.isBlank() || request.isBlank() || actions.isEmpty() || actions.size > 30) {
            return null
        }

        val steps = mutableListOf<TaskStep>()
        actions.forEachIndexed { index, rawAction ->
            val action = rawAction.trim()
            val parsed = action.split(':', limit = 3)
            val argument = parsed.getOrNull(2).orEmpty()
            val type: DeviceAction
            val value: String
            val confirmation: Boolean

            when {
                action.startsWith("a11y:click:") -> {
                    type = DeviceAction.CLICK_LABEL
                    value = argument
                    confirmation = DeviceActionRiskPolicy.requiresConfirmation(type, value)
                }
                action.startsWith("a11y:type:") -> {
                    type = DeviceAction.SET_FOCUSED_TEXT
                    value = argument
                    confirmation = false
                }
                action == "a11y:scroll:forward" -> {
                    type = DeviceAction.SCROLL_FORWARD
                    value = ""
                    confirmation = false
                }
                action == "a11y:scroll:backward" -> {
                    type = DeviceAction.SCROLL_BACKWARD
                    value = ""
                    confirmation = false
                }
                action.startsWith("a11y:swipe:") -> {
                    type = DeviceAction.SWIPE
                    value = argument
                    confirmation = false
                }
                action == "a11y:back" -> {
                    type = DeviceAction.GO_BACK
                    value = ""
                    confirmation = false
                }
                action == "a11y:ime_enter" -> {
                    type = DeviceAction.PRESS_IME_ACTION
                    value = ""
                    confirmation = false
                }
                action.startsWith("app:") ||
                    action.startsWith("app_search:") ||
                    action.startsWith("settings:") -> {
                    type = DeviceAction.LAUNCH_APP
                    value = action
                    confirmation = false
                }
                else -> return null
            }

            steps += TaskStep(
                id = "step_${index + 1}",
                title = when (type) {
                    DeviceAction.LAUNCH_APP -> when (value) {
                        "app:youtube" -> "فتح YouTube"
                        "app:whatsapp" -> "فتح WhatsApp"
                        "app:instagram" -> "فتح Instagram"
                        "app:tiktok" -> "فتح TikTok"
                        "app:telegram" -> "فتح Telegram"
                        "app:chrome" -> "فتح Chrome"
                        else -> "فتح التطبيق أو الإعدادات"
                    }
                    DeviceAction.CLICK_LABEL -> "الضغط على «$value»"
                    DeviceAction.SET_FOCUSED_TEXT -> "كتابة النص في الخانة النشيطة"
                    DeviceAction.PRESS_IME_ACTION -> "تنفيذ البحث"
                    DeviceAction.SCROLL_FORWARD -> "التمرير للأسفل"
                    DeviceAction.SCROLL_BACKWARD -> "التمرير للأعلى"
                    DeviceAction.SWIPE -> "السحب $value"
                    DeviceAction.GO_BACK -> "الرجوع للشاشة السابقة"
                    DeviceAction.INSPECT_WINDOW -> "فحص الشاشة"
                    DeviceAction.WAIT_FOR_STATE -> "انتظار ظهور النتيجة"
                },
                action = type,
                argument = value,
                dependsOn = if (index == 0) emptyList() else listOf("step_$index"),
                successCondition = "Android state verified after action",
                timeoutMs = 15_000L,
                retryLimit = 0,
                requiresConfirmation = confirmation
            )
        }

        val plan = TaskPlan(planId, request, steps)
        return plan.takeIf { TaskPlanValidator.validate(it).isEmpty() }
    }
}
