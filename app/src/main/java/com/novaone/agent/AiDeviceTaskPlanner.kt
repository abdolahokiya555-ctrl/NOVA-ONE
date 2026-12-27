package com.novaone.agent

import android.content.Context
import org.json.JSONObject

sealed class NextDeviceDecision {
    data class Next(val step: DeviceTaskStep, val reason: String) : NextDeviceDecision()
    data class NeedsUser(val message: String) : NextDeviceDecision()
    object Done : NextDeviceDecision()
}

/**
 * Validates untrusted local-model proposals before they can reach the UI review
 * or the closed-loop executor. The model never supplies package IDs,
 * coordinates, shell commands or raw intents.
 */
object AiDeviceTaskPlanner {
    private val blockedClickTargets = listOf(
        "send", "submit", "publish", "post", "buy", "purchase", "pay", "delete",
        "confirm", "call", "transfer", "login", "log in", "sign in", "authorize",
        "permission", "allow", "accept", "agree",
        "إرسال", "ارسال", "نشر", "شراء", "دفع", "حذف", "تأكيد", "تاكيد",
        "اتصال", "تحويل", "موافقة", "موافق", "السماح", "قبول", "تسجيل الدخول"
    )

    fun isLikelyDeviceTask(message: String): Boolean {
        val q = message.trim().lowercase()
        if (q.isBlank()) return false
        return listOf(
            "افتح ", "فتح ", "شغل ", "شغّل ", "سير ل", "دخل ل", "قلب ف",
            "ابحث ف", "ابحث في", "ابحث عن", "اضغط", "انقر", "كليكي", "مرر",
            "open ", "launch ", "start ", "tap ", "click ", "search in ",
            "search for ", "go to ", "navigate to ", "scroll "
        ).any(q::startsWith)
    }

    fun parse(context: Context, raw: String): DeviceTaskPlan? {
        val root = extractJson(raw) ?: return null
        val array = root.optJSONArray("steps") ?: return null
        if (array.length() !in 1..12) return null

        val steps = mutableListOf<DeviceTaskStep>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: return null
            val action = item.optString("action").trim().lowercase()
            val target = item.optString("target").trim()
            val value = item.optString("text")
            val step = when (action) {
                "open_app" -> {
                    if (target.isBlank() || target.length > 100) return null
                    val matches = InstalledAppCatalog.find(context, target)
                    if (matches.size != 1) return null
                    DeviceTaskStep.LaunchApp(matches.single().packageName, matches.single().label)
                }
                "click_text" -> {
                    if (!isAllowedClickTarget(target)) return null
                    DeviceTaskStep.ClickText(target)
                }
                "type_text" -> {
                    if (value.isBlank() || value.length > 4000) return null
                    if (steps.lastOrNull() !is DeviceTaskStep.ClickText) return null
                    DeviceTaskStep.TypeText(value)
                }
                "wait_for_text" -> {
                    if (target.isBlank() || target.length > 160) return null
                    DeviceTaskStep.WaitForText(target)
                }
                "expect_text" -> {
                    if (target.isBlank() || target.length > 160) return null
                    DeviceTaskStep.ExpectText(target)
                }
                "wait" -> DeviceTaskStep.WaitBriefly
                "scroll_forward" -> DeviceTaskStep.ScrollForward
                "open_wifi_settings" -> DeviceTaskStep.OpenWifiSettings
                "open_bluetooth_settings" -> DeviceTaskStep.OpenBluetoothSettings
                "open_settings" -> DeviceTaskStep.OpenSystemSettings
                else -> return null
            }
            steps += step
        }

        when (steps.first()) {
            is DeviceTaskStep.LaunchApp,
            DeviceTaskStep.OpenWifiSettings,
            DeviceTaskStep.OpenBluetoothSettings,
            DeviceTaskStep.OpenSystemSettings -> Unit
            else -> return null
        }
        val title = root.optString("title").trim().take(120).ifBlank { "خطة تنفيذ على الهاتف" }
        return runCatching { DeviceTaskPlan(title, steps) }.getOrNull()
    }

    /**
     * Parses exactly one proposed action from the agent's next planning turn.
     * Clicks must point to an exact label observed on the current screen.
     * Typed text must be present in the user's original request.
     */
    fun parseNextDecision(
        raw: String,
        observation: ScreenObservation,
        userGoal: String,
        previousStep: DeviceTaskStep?
    ): NextDeviceDecision {
        val root = extractJson(raw)
            ?: return NextDeviceDecision.NeedsUser("تعذر فهم قرار الوكيل. توقفت المهمة بلا تنفيذ إضافي.")
        val status = root.optString("status", "continue").trim().lowercase()
        val reason = root.optString("reason").trim().take(240)

        if (status in listOf("done", "complete", "completed")) return NextDeviceDecision.Done
        if (status in listOf("needs_user", "ask_user", "blocked")) {
            return NextDeviceDecision.NeedsUser(reason.ifBlank { "المهمة تحتاج تدخلاً منك." })
        }
        if (status != "continue") {
            return NextDeviceDecision.NeedsUser("حالة القرار غير معروفة؛ أوقفت التنفيذ.")
        }

        val action = root.optString("action").trim().lowercase()
        val target = root.optString("target").trim()
        val value = root.optString("text").trim()
        val step = when (action) {
            "click_text" -> {
                if (!isAllowedClickTarget(target)) {
                    return NextDeviceDecision.NeedsUser("الضغط المقترح فارغ أو حساس، لذلك رُفض.")
                }
                if (!observation.containsExactText(target)) {
                    return NextDeviceDecision.NeedsUser("الزر أو النص «$target» غير ظاهر بالضبط في الشاشة الحالية.")
                }
                DeviceTaskStep.ClickText(target)
            }
            "type_text" -> {
                if (previousStep !is DeviceTaskStep.ClickText) {
                    return NextDeviceDecision.NeedsUser("رفضت الكتابة لأن الوكيل لم يحدد حقلاً ظاهراً مباشرة قبلها.")
                }
                if (value.isBlank() || value.length > 4000 ||
                    !containsNormalized(userGoal, value)) {
                    return NextDeviceDecision.NeedsUser("رفضت كتابة نص لم يذكره المستخدم حرفياً في الطلب الأصلي.")
                }
                DeviceTaskStep.TypeText(value)
            }
            "wait_for_text" -> {
                if (target.isBlank() || target.length > 160) {
                    return NextDeviceDecision.NeedsUser("النص المطلوب انتظاره غير صالح.")
                }
                DeviceTaskStep.WaitForText(target)
            }
            "expect_text" -> {
                if (target.isBlank() || target.length > 160) {
                    return NextDeviceDecision.NeedsUser("النص المطلوب التحقق منه غير صالح.")
                }
                DeviceTaskStep.ExpectText(target)
            }
            "scroll_forward" -> DeviceTaskStep.ScrollForward
            "wait" -> DeviceTaskStep.WaitBriefly
            else -> return NextDeviceDecision.NeedsUser("الإجراء المقترح غير مدعوم أو غير آمن: $action")
        }
        return NextDeviceDecision.Next(step, reason)
    }

    private fun isAllowedClickTarget(target: String): Boolean {
        if (target.isBlank() || target.length > 160) return false
        val normalized = target.lowercase()
        return blockedClickTargets.none(normalized::contains)
    }

    private fun containsNormalized(haystack: String, needle: String): Boolean {
        fun normalize(value: String) = value.trim().replace(Regex("\\s+"), " ").lowercase()
        return normalize(needle).isNotEmpty() && normalize(haystack).contains(normalize(needle))
    }

    private fun extractJson(raw: String): JSONObject? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching { JSONObject(raw.substring(start, end + 1)) }.getOrNull()
    }
}
