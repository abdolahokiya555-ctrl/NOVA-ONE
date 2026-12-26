package com.novaone.agent

import org.json.JSONObject

data class DevicePlanInterpretation(
    val actions: List<String>,
    val clarification: String? = null
)

/**
 * Converts structured model output into the small, reviewed Android action vocabulary.
 * Unknown actions, malformed output, oversized plans, and partial plans are rejected.
 */
object StructuredDevicePlanParser {
    fun parse(json: String, request: String = "Model interpreted device request"): DevicePlanInterpretation {
        return runCatching {
            val root = JSONObject(json)
            if (!root.optBoolean("understood", false)) {
                return DevicePlanInterpretation(
                    emptyList(),
                    root.optString("clarification").takeIf { it.isNotBlank() }
                        ?: "ما فهمتش الهدف بدقة. وضّح التطبيق أو الإجراء المطلوب."
                )
            }

            val items = root.optJSONArray("actions")
                ?: return DevicePlanInterpretation(emptyList(), "النموذج لم يرجع خطوات قابلة للتنفيذ.")
            if (items.length() !in 1..10) {
                return DevicePlanInterpretation(emptyList(), "عدد الخطوات خارج الحد المسموح.")
            }

            val actions = mutableListOf<String>()
            for (index in 0 until items.length()) {
                val item = items.optJSONObject(index)
                    ?: return DevicePlanInterpretation(emptyList(), "بنية إحدى الخطوات غير صالحة.")
                val kind = item.optString("kind").trim().lowercase()
                val value = item.optString("value").trim()
                val mapped = when (kind) {
                    "open_app" -> {
                        if (value.isBlank() || value.length > 40) return DevicePlanInterpretation(
                            emptyList(), "اسم التطبيق غير واضح."
                        )
                        val command = AndroidActionRouter.route("open $value")
                            ?: return DevicePlanInterpretation(emptyList(), "تعذر تحديد التطبيق المطلوب.")
                        if (!command.startsWith("app:") && !command.startsWith("app_search:") &&
                            !command.startsWith("settings:")
                        ) return DevicePlanInterpretation(emptyList(), "نوع فتح التطبيق غير مدعوم.")
                        listOf(command)
                    }
                    "click" -> {
                        if (value.isBlank() || value.length > 80) return DevicePlanInterpretation(
                            emptyList(), "اسم العنصر المراد الضغط عليه غير صالح."
                        )
                        listOf("a11y:click:$value")
                    }
                    "type" -> {
                        if (value.isBlank() || value.length > 500) return DevicePlanInterpretation(
                            emptyList(), "النص المراد كتابته فارغ أو طويل أكثر من اللازم."
                        )
                        listOf("a11y:type:$value")
                    }
                    "search_youtube" -> {
                        if (value.isBlank() || value.length > 500) return DevicePlanInterpretation(
                            emptyList(), "عبارة البحث غير صالحة."
                        )
                        listOf("app:youtube", "a11y:click:Search|بحث", "a11y:type:$value", "a11y:ime_enter")
                    }
                    "scroll_down" -> listOf("a11y:scroll:forward")
                    "scroll_up" -> listOf("a11y:scroll:backward")
                    "swipe_up" -> listOf("a11y:swipe:up")
                    "swipe_down" -> listOf("a11y:swipe:down")
                    "swipe_left" -> listOf("a11y:swipe:left")
                    "swipe_right" -> listOf("a11y:swipe:right")
                    "back" -> listOf("a11y:back")
                    else -> return DevicePlanInterpretation(emptyList(), "النموذج اقترح إجراءً غير مدعوم.")
                }
                actions += mapped
                if (actions.size > 10) return DevicePlanInterpretation(
                    emptyList(), "الخطة أطول من الحد الآمن المسموح."
                )
            }

            val validated = DeviceTaskPlanFactory.create(
                planId = "model_validation",
                request = request.take(2_000).ifBlank { "Model interpreted device request" },
                actions = actions
            ) ?: return DevicePlanInterpretation(
                emptyList(), "الخطة لم تجتز فحص السلامة أو التحقق من الخطوات."
            )
            DevicePlanInterpretation(validated.steps.map { step ->
                when (step.action) {
                    DeviceAction.LAUNCH_APP -> step.argument
                    DeviceAction.CLICK_LABEL -> "a11y:click:${step.argument}"
                    DeviceAction.SET_FOCUSED_TEXT -> "a11y:type:${step.argument}"
                    DeviceAction.PRESS_IME_ACTION -> "a11y:ime_enter"
                    DeviceAction.SCROLL_FORWARD -> "a11y:scroll:forward"
                    DeviceAction.SCROLL_BACKWARD -> "a11y:scroll:backward"
                    DeviceAction.SWIPE -> "a11y:swipe:${step.argument}"
                    DeviceAction.GO_BACK -> "a11y:back"
                    else -> return DevicePlanInterpretation(emptyList(), "الخطة تحتوي إجراء غير مدعوم.")
                }
            })
        }.getOrElse {
            DevicePlanInterpretation(emptyList(), "تعذر قراءة الخطة المنظمة من النموذج.")
        }
    }
}
