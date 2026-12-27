package com.novaone.agent

import android.content.Context
import org.json.JSONObject

/**
 * Validates an untrusted local-model proposal before it can reach the UI review.
 * The model never supplies package IDs, coordinates, shell commands or raw intents.
 */
object AiDeviceTaskPlanner {
    private val blockedClickTargets = listOf(
        "send", "submit", "publish", "post", "buy", "purchase", "pay", "delete",
        "confirm", "call", "transfer", "إرسال", "ارسال", "نشر", "شراء", "دفع",
        "حذف", "تأكيد", "تاكيد", "اتصال", "تحويل", "موافقة", "موافق"
    )

    fun isLikelyDeviceTask(message: String): Boolean {
        val q = message.trim().lowercase()
        if (q.isBlank()) return false
        return listOf(
            "افتح ", "فتح ", "شغل ", "شغّل ", "سير ل", "دخل ل", "قلب ف",
            "ابحث في", "ابحث عن", "اضغط", "انقر", "كليكي", "مرر",
            "open ", "launch ", "start ", "tap ", "click ", "search in ",
            "search for ", "go to ", "navigate to ", "scroll "
        ).any(q::startsWith)
    }

    fun parse(context: Context, raw: String): DeviceTaskPlan? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val root = runCatching { JSONObject(raw.substring(start, end + 1)) }.getOrNull() ?: return null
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
                    if (target.isBlank() || target.length > 160) return null
                    val normalized = target.lowercase()
                    if (blockedClickTargets.any(normalized::contains)) return null
                    DeviceTaskStep.ClickText(target)
                }
                "type_text" -> {
                    if (value.isBlank() || value.length > 4000) return null
                    // Typing is allowed only after the reviewed plan explicitly
                    // selects a visible field in the current app.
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

        // A plan must establish its app or settings context before interacting.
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
}
