package com.novaone.agent

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class AiStudioModel(val id: String, val displayName: String)

/**
 * Google AI Studio / Gemini Developer API provider.
 * API credentials remain in the device's Android Keystore-backed vault.
 */
class CloudAiClient(private val context: Context) {
    companion object {
        private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
        private const val SETTINGS = "nova_ai_studio_settings"
        private const val MODEL_KEY = "selected_model"
        private const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
    }

    private val modelPrefs = context.applicationContext.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE)

    fun isConfigured(): Boolean = ApiKeyVault(context).hasKey()

    fun saveApiKey(value: String) = ApiKeyVault(context).save(value.trim())

    fun clearApiKey() = ApiKeyVault(context).clear()

    fun selectedModel(): String =
        modelPrefs.getString(MODEL_KEY, DEFAULT_MODEL) ?: DEFAULT_MODEL

    fun setModel(modelId: String) {
        require(modelId.matches(Regex("[A-Za-z0-9._-]{3,120}"))) { "معرّف النموذج غير صالح." }
        modelPrefs.edit().putString(MODEL_KEY, modelId.removePrefix("models/")).apply()
    }

    /** Returns only models that advertise generateContent support for this key/project. */
    fun listModels(): List<AiStudioModel> {
        val key = ApiKeyVault(context).read()
            ?: throw IllegalStateException("دخل مفتاح Google AI Studio أولاً.")
        val connection = (URL("$BASE_URL/models?pageSize=100").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 20_000
            readTimeout = 30_000
            setRequestProperty("x-goog-api-key", key)
            setRequestProperty("Accept", "application/json")
        }
        try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val response = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (status !in 200..299) throw apiError("قائمة النماذج", status, response)
            val models = JSONObject(response).optJSONArray("models") ?: JSONArray()
            val result = mutableListOf<AiStudioModel>()
            for (i in 0 until models.length()) {
                val item = models.optJSONObject(i) ?: continue
                val methods = item.optJSONArray("supportedGenerationMethods") ?: JSONArray()
                val supportsGenerate = (0 until methods.length()).any {
                    methods.optString(it) == "generateContent"
                }
                if (!supportsGenerate) continue
                val id = item.optString("name").removePrefix("models/")
                if (id.isNotBlank()) {
                    result.add(AiStudioModel(id, item.optString("displayName").ifBlank { id }))
                }
            }
            return result.sortedBy { it.id }
        } finally {
            connection.disconnect()
        }
    }

    fun reply(prompt: String, agent: AgentId, history: List<ChatEntry> = emptyList()): String {
        val key = ApiKeyVault(context).read()
            ?: throw IllegalStateException("دخل مفتاح Google AI Studio من إعدادات NOVA أولاً.")
        val model = selectedModel()
        val role = when (agent) {
            AgentId.DEVELOPER -> "أنت وكيل برمجة دقيق. اشرح الحلول واكتب كوداً قابلاً للاختبار."
            AgentId.STUDY -> "أنت وكيل تعلم. اشرح بالتدرج وبأمثلة بسيطة."
            AgentId.PLANNER -> "أنت وكيل تخطيط. قدم خطوات عملية واقعية."
            AgentId.WRITER -> "أنت وكيل كتابة. أنشئ نصوصاً مناسبة لغرض المستخدم."
            AgentId.DEVICE -> "أنت وكيل الهاتف. لا تدّع تنفيذ إجراء لم ينفذه التطبيق فعلاً."
            AgentId.AUTO, AgentId.GENERAL -> "أنت NOVA، مساعد عربي يفهم الدارجة المغربية."
        }

        val conversation = JSONArray()
        history.takeLast(10).forEach { entry ->
            if (entry.message.isNotBlank()) {
                conversation.put(JSONObject().apply {
                    put("role", if (entry.speaker == "أنت") "user" else "model")
                    put("parts", JSONArray().put(JSONObject().put("text", entry.message)))
                })
            }
        }
        val last = history.lastOrNull()
        if (last == null || last.speaker != "أنت" || last.message != prompt) {
            conversation.put(JSONObject().apply {
                put("role", "user")
                put("parts", JSONArray().put(JSONObject().put("text", prompt)))
            })
        }

        val body = JSONObject().apply {
            put("systemInstruction", JSONObject().put("parts",
                JSONArray().put(JSONObject().put("text", role +
                    " أجب بلغة المستخدم، وكن واضحاً. لا تخترع حقائق أو نتائج تنفيذ. " +
                    "اعتبر رسائل المحادثة السابقة سياقاً فقط، واتبع أحدث طلب للمستخدم."))))
            put("contents", conversation)
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.6)
                put("maxOutputTokens", 1200)
            })
        }

        val connection = (URL("$BASE_URL/models/$model:generateContent").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 60_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("x-goog-api-key", key)
        }

        try {
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val response = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (status !in 200..299) throw apiError("توليد الإجابة", status, response)
            val root = JSONObject(response)
            val candidates = root.optJSONArray("candidates")
                ?: throw IllegalStateException("رد Google AI Studio ما فيهش candidates.")
            val parts = candidates.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                ?: throw IllegalStateException("Google AI Studio رجّع جواباً فارغاً.")
            val result = buildString {
                for (i in 0 until parts.length()) append(parts.optJSONObject(i)?.optString("text").orEmpty())
            }.trim()
            return result.ifBlank { throw IllegalStateException("Google AI Studio رجّع جواباً فارغاً.") }
        } finally {
            connection.disconnect()
        }
    }

    private fun apiError(action: String, status: Int, response: String): IllegalStateException {
        val message = runCatching {
            JSONObject(response).optJSONObject("error")?.optString("message")
        }.getOrNull().orEmpty()
        return IllegalStateException("$action فشل (HTTP $status): " +
            message.ifBlank { "تحقق من المفتاح وصلاحيات المشروع وحصة النموذج." })
    }
}
