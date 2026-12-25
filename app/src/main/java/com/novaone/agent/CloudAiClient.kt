package com.novaone.agent

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Gemini REST client. The API key is read from the Android Keystore-backed vault.
 * Requests are sent only after the user submits a message or activates voice capture.
 */
class CloudAiClient(private val context: Context) {
    companion object {
        private const val MODEL = "gemini-2.5-flash"
        private const val ENDPOINT =
            "https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent"
    }

    fun isConfigured(): Boolean = ApiKeyVault(context).hasKey()

    fun saveApiKey(value: String) = ApiKeyVault(context).save(value.trim())

    fun clearApiKey() = ApiKeyVault(context).clear()

    fun reply(prompt: String, agent: AgentId, history: List<ChatEntry> = emptyList()): String {
        val key = ApiKeyVault(context).read()
            ?: throw IllegalStateException("خاصك تدخل Gemini API key من إعدادات NOVA أولاً.")

        val role = when (agent) {
            AgentId.DEVELOPER -> "أنت وكيل برمجة دقيق. اشرح الحلول واكتب كوداً قابلاً للاختبار."
            AgentId.STUDY -> "أنت وكيل تعلم. اشرح بالتدرج وبأمثلة بسيطة."
            AgentId.PLANNER -> "أنت وكيل تخطيط. قدم خطوات عملية واقعية."
            AgentId.WRITER -> "أنت وكيل كتابة. أنشئ نصوصاً مناسبة لغرض المستخدم."
            AgentId.DEVICE -> "أنت وكيل الهاتف. لا تدّع تنفيذ إجراء لم ينفذه التطبيق فعلاً."
            AgentId.AUTO, AgentId.GENERAL -> "أنت NOVA، مساعد عربي يفهم الدارجة المغربية."
        }

        val conversation = JSONArray()
        history.takeLast(8).forEach { entry ->
            if (entry.message.isNotBlank()) {
                conversation.put(JSONObject().apply {
                    put("role", if (entry.speaker == "أنت") "user" else "model")
                    put("parts", JSONArray().put(JSONObject().put("text", entry.message)))
                })
            }
        }
        // Avoid duplicating the current message if it was already persisted.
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
                put("maxOutputTokens", 900)
            })
        }

        val connection = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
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
            if (status !in 200..299) {
                val message = runCatching {
                    JSONObject(response).optJSONObject("error")?.optString("message")
                }.getOrNull().orEmpty()
                throw IllegalStateException("Gemini API رفض الطلب (HTTP $status): " +
                    message.ifBlank { "تحقق من المفتاح والحصة والاتصال." })
            }
            val root = JSONObject(response)
            val candidates = root.optJSONArray("candidates")
                ?: throw IllegalStateException("الرد من Gemini ما فيهش candidates.")
            val parts = candidates.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                ?: throw IllegalStateException("Gemini رجع جواباً فارغاً.")
            val result = buildString {
                for (i in 0 until parts.length()) {
                    append(parts.optJSONObject(i)?.optString("text").orEmpty())
                }
            }.trim()
            return result.ifBlank { throw IllegalStateException("Gemini رجع جواباً فارغاً.") }
        } finally {
            connection.disconnect()
        }
    }
}
