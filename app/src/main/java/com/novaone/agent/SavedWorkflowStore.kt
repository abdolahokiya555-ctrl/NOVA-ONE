package com.novaone.agent

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private val Context.novaWorkflowStore by preferencesDataStore(name = "nova_saved_workflows")

data class SavedDeviceWorkflow(
    val id: String,
    val name: String,
    val createdAtMillis: Long,
    val userGoal: String,
    val plan: DeviceTaskPlan
)

/** Explicitly saved Android workflows stored only in app-private DataStore. */
object SavedWorkflowStore {
    private val WORKFLOWS = stringPreferencesKey("saved_workflows")
    private const val MAX_WORKFLOWS = 25

    suspend fun load(context: Context): List<SavedDeviceWorkflow> {
        val prefs = context.novaWorkflowStore.data.first()
        return decode(prefs[WORKFLOWS].orEmpty())
    }

    suspend fun save(context: Context, name: String, userGoal: String, plan: DeviceTaskPlan): SavedDeviceWorkflow {
        val cleanName = name.trim().replace(Regex("\\s+"), " ").take(60)
        require(cleanName.isNotBlank()) { "اسم سير العمل مطلوب." }
        require(userGoal.isNotBlank() && userGoal.length <= 6000)
        require(plan.steps.size in 1..12)
        require(isValidFirstStep(plan.steps.first())) { "خاص سير العمل يبدأ بفتح تطبيق أو صفحة إعدادات." }
        require(plan.steps.none { it is DeviceTaskStep.ClickText && isSensitiveLabel(it.exactText) }) {
            "لا يمكن حفظ سير عمل يضغط على إجراء حساس."
        }

        val workflow = SavedDeviceWorkflow(UUID.randomUUID().toString(), cleanName,
            System.currentTimeMillis(), userGoal, plan)
        context.novaWorkflowStore.edit { prefs ->
            val existing = decode(prefs[WORKFLOWS].orEmpty())
                .filterNot { it.name.equals(cleanName, ignoreCase = true) }
            prefs[WORKFLOWS] = encode((existing + workflow).takeLast(MAX_WORKFLOWS))
        }
        return workflow
    }

    suspend fun delete(context: Context, id: String): Boolean {
        var removed = false
        context.novaWorkflowStore.edit { prefs ->
            val old = decode(prefs[WORKFLOWS].orEmpty())
            val next = old.filterNot { it.id == id }
            removed = next.size != old.size
            prefs[WORKFLOWS] = encode(next)
        }
        return removed
    }

    internal fun encode(workflows: List<SavedDeviceWorkflow>): String {
        val array = JSONArray()
        workflows.takeLast(MAX_WORKFLOWS).forEach { workflow ->
            val steps = JSONArray()
            workflow.plan.steps.forEach { step ->
                steps.put(JSONObject().apply {
                    when (step) {
                        is DeviceTaskStep.LaunchApp -> {
                            put("action", "open_app")
                            put("package", step.packageName)
                            put("label", step.label)
                        }
                        is DeviceTaskStep.ClickText -> {
                            put("action", "click_text")
                            put("target", step.exactText)
                        }
                        is DeviceTaskStep.TypeText -> {
                            put("action", "type_text")
                            put("text", step.text)
                        }
                        is DeviceTaskStep.WaitForText -> {
                            put("action", "wait_for_text")
                            put("target", step.exactText)
                        }
                        is DeviceTaskStep.ExpectText -> {
                            put("action", "expect_text")
                            put("target", step.exactText)
                        }
                        DeviceTaskStep.WaitBriefly -> put("action", "wait")
                        DeviceTaskStep.ScrollForward -> put("action", "scroll_forward")
                        DeviceTaskStep.OpenWifiSettings -> put("action", "open_wifi_settings")
                        DeviceTaskStep.OpenBluetoothSettings -> put("action", "open_bluetooth_settings")
                        DeviceTaskStep.OpenSystemSettings -> put("action", "open_settings")
                    }
                })
            }
            array.put(JSONObject().apply {
                put("id", workflow.id)
                put("name", workflow.name)
                put("createdAt", workflow.createdAtMillis)
                put("userGoal", workflow.userGoal)
                put("title", workflow.plan.title)
                put("steps", steps)
            })
        }
        return array.toString()
    }

    internal fun decode(raw: String): List<SavedDeviceWorkflow> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val storedSteps = item.optJSONArray("steps") ?: return@mapNotNull null
                if (storedSteps.length() !in 1..12) return@mapNotNull null
                val steps = mutableListOf<DeviceTaskStep>()
                for (i in 0 until storedSteps.length()) {
                    val itemStep = storedSteps.optJSONObject(i) ?: return@mapNotNull null
                    val action = itemStep.optString("action")
                    val target = itemStep.optString("target")
                    val decoded = when (action) {
                        "open_app" -> {
                            val pkg = itemStep.optString("package")
                            val label = itemStep.optString("label")
                            if (pkg.isBlank() || label.isBlank()) return@mapNotNull null
                            DeviceTaskStep.LaunchApp(pkg, label)
                        }
                        "click_text" -> {
                            if (target.isBlank() || isSensitiveLabel(target)) return@mapNotNull null
                            DeviceTaskStep.ClickText(target)
                        }
                        "type_text" -> {
                            val value = itemStep.optString("text")
                            if (value.isBlank() || value.length > 4000) return@mapNotNull null
                            DeviceTaskStep.TypeText(value)
                        }
                        "wait_for_text" -> {
                            if (target.isBlank()) return@mapNotNull null
                            DeviceTaskStep.WaitForText(target)
                        }
                        "expect_text" -> {
                            if (target.isBlank()) return@mapNotNull null
                            DeviceTaskStep.ExpectText(target)
                        }
                        "wait" -> DeviceTaskStep.WaitBriefly
                        "scroll_forward" -> DeviceTaskStep.ScrollForward
                        "open_wifi_settings" -> DeviceTaskStep.OpenWifiSettings
                        "open_bluetooth_settings" -> DeviceTaskStep.OpenBluetoothSettings
                        "open_settings" -> DeviceTaskStep.OpenSystemSettings
                        else -> return@mapNotNull null
                    }
                    steps += decoded
                }
                val plan = runCatching {
                    DeviceTaskPlan(item.optString("title").ifBlank { "سير عمل محفوظ" }, steps)
                }.getOrNull() ?: return@mapNotNull null
                if (!isValidFirstStep(plan.steps.first())) return@mapNotNull null
                val id = item.optString("id")
                val name = item.optString("name").trim()
                val goal = item.optString("userGoal")
                if (id.isBlank() || name.isBlank() || goal.isBlank()) return@mapNotNull null
                SavedDeviceWorkflow(id, name, item.optLong("createdAt"), goal, plan)
            }.takeLast(MAX_WORKFLOWS).sortedByDescending { it.createdAtMillis }
        }.getOrDefault(emptyList())
    }

    private fun isValidFirstStep(step: DeviceTaskStep): Boolean =
        step is DeviceTaskStep.LaunchApp ||
            step == DeviceTaskStep.OpenWifiSettings ||
            step == DeviceTaskStep.OpenBluetoothSettings ||
            step == DeviceTaskStep.OpenSystemSettings

    private fun isSensitiveLabel(label: String): Boolean {
        val q = label.lowercase()
        val blocked = listOf(
            "send", "submit", "publish", "post", "buy", "purchase", "pay", "delete",
            "confirm", "call", "transfer", "login", "sign in", "allow", "accept", "agree",
            "إرسال", "ارسال", "نشر", "شراء", "دفع", "حذف", "تأكيد", "تاكيد", "اتصال",
            "تحويل", "السماح", "قبول", "موافقة", "موافق", "تسجيل الدخول"
        )
        return blocked.any(q::contains)
    }
}
