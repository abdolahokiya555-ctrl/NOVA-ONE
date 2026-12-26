package com.novaone.agent

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * Direct Gemini Interactions REST client for a personally configured AI Studio key.
 * The key is sent only in the x-goog-api-key header and is never added to the URL.
 */
class GeminiInteractionsClient {
    companion object {
        private const val ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/interactions"
        private const val API_REVISION = "2026-05-20"
    }

    suspend fun generate(
        apiKey: String,
        model: String,
        agent: AgentId,
        userMessage: String
    ): String = withContext(Dispatchers.IO) {
        require(apiKey.length in 20..256) { "مفتاح Google AI Studio غير صالح." }
        require(model in setOf(
            AgentModelRouter.FAST_MODEL,
            AgentModelRouter.BALANCED_MODEL,
            AgentModelRouter.REASONING_MODEL
        )) { "معرّف النموذج غير مسموح به." }
        require(userMessage.isNotBlank()) { "الرسالة فارغة." }

        val prompt = buildString {
            append(AgentModelRouter.systemInstruction(agent))
            append("\n\n")
            append("قواعد NOVA-ONE: لا تدّع تنفيذ أوامر الهاتف؛ أوامر الهاتف ينفذها التطبيق فقط بعد موافقة المستخدم. ")
            append("إذا احتجت معلومة حديثة أو غير مؤكدة، صرّح بذلك. أجب بلغة المستخدم.\n\n")
            append("طلب المستخدم:\n")
            append(userMessage)
        }
        val requestBody = JSONObject()
            .put("model", model)
            .put("input", prompt)
            .put("store", false)
            .toString()
            .toByteArray(StandardCharsets.UTF_8)

        val connection = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 90_000
            doOutput = true
            instanceFollowRedirects = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("x-goog-api-key", apiKey)
            setRequestProperty("Api-Revision", API_REVISION)
            setRequestProperty("User-Agent", "NOVA-ONE-Android")
        }

        try {
            connection.outputStream.use { it.write(requestBody) }
            val status = connection.responseCode
            val responseText = (if (status in 200..299) connection.inputStream
                else connection.errorStream)?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }
                .orEmpty()

            if (status !in 200..299) {
                val detail = runCatching {
                    JSONObject(responseText).optJSONObject("error")?.optString("message")
                }.getOrNull().orEmpty()
                throw IllegalStateException(
                    when (status) {
                        400, 401, 403 -> "رفض Google الطلب أو المفتاح. راجع صلاحية المفتاح وحدود الحساب."
                        404 -> "النموذج غير متاح لهذا المفتاح أو لهذا الحساب."
                        429 -> "وصل الحساب إلى حد الطلبات الحالي. جرّب لاحقاً أو راجع حدود الاستخدام."
                        else -> "خطأ من Gemini API (HTTP $status). " + detail.take(240)
                    }
                )
            }

            extractText(JSONObject(responseText)).ifBlank {
                throw IllegalStateException("وصل رد من Gemini بلا نص قابل للعرض.")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun extractText(response: JSONObject): String {
        response.optString("output_text").takeIf { it.isNotBlank() }?.let { return it }
        val result = StringBuilder()
        val steps: JSONArray = response.optJSONArray("steps") ?: JSONArray()
        for (index in 0 until steps.length()) {
            val step = steps.optJSONObject(index) ?: continue
            if (step.optString("type") != "model_output") continue
            val content = step.optJSONArray("content") ?: continue
            for (partIndex in 0 until content.length()) {
                val part = content.optJSONObject(partIndex) ?: continue
                if (part.optString("type") == "text") {
                    val text = part.optString("text")
                    if (text.isNotBlank()) {
                        if (result.isNotEmpty()) result.append('\n')
                        result.append(text)
                    }
                }
            }
        }
        return result.toString().trim()
    }
}
