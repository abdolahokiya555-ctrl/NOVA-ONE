package com.novaone.agent

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * Direct Gemini Interactions REST client for a personally configured AI Studio key.
 * The key is sent only in the x-goog-api-key header and is never added to the URL.
 * With store=false, complete conversation steps are retained locally and resent.
 */
class GeminiInteractionsClient(context: Context) {
    companion object {
        private const val ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/interactions"
        private const val API_REVISION = "2026-05-20"
        private const val MAX_CONTEXT_TURNS = 10
    }

    private val appContext = context.applicationContext
    private val generationMutex = Mutex()

    suspend fun generate(
        apiKey: String,
        model: String,
        agent: AgentId,
        userMessage: String
    ): String = withContext(Dispatchers.IO) {
        generationMutex.withLock {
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

            val history = ConversationMemory.loadGeminiSteps(appContext, agent).toMutableList()
            trimHistory(history)
            // Interactions API stateless input requires typed text content parts.
            history.add(
                JSONObject()
                    .put("type", "user_input")
                    .put("content", JSONArray().put(
                        JSONObject().put("type", "text").put("text", prompt)
                    ))
            )

            val requestHistory = JSONArray().apply {
                history.forEach { put(JSONObject(it.toString())) }
            }
            val requestBody = JSONObject()
                .put("model", model)
                .put("input", requestHistory)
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

                val response = JSONObject(responseText)
                val answer = extractText(response).ifBlank {
                    throw IllegalStateException("وصل رد من Gemini بلا نص قابل للعرض.")
                }

                val responseSteps = response.optJSONArray("steps")
                if (responseSteps != null && responseSteps.length() > 0) {
                    for (index in 0 until responseSteps.length()) {
                        responseSteps.optJSONObject(index)?.let {
                            history.add(JSONObject(it.toString()))
                        }
                    }
                } else {
                    // Preserve the assistant turn even if the API only returns output_text.
                    history.add(
                        JSONObject()
                            .put("type", "model_output")
                            .put("content", JSONArray().put(
                                JSONObject().put("type", "text").put("text", answer)
                            ))
                    )
                }

                trimHistory(history)
                ConversationMemory.saveGeminiSteps(appContext, agent, history)
                answer
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun trimHistory(history: MutableList<JSONObject>) {
        while (history.count { it.optString("type") == "user_input" } > MAX_CONTEXT_TURNS) {
            val nextTurn = (1 until history.size).firstOrNull {
                history[it].optString("type") == "user_input"
            } ?: break
            repeat(nextTurn) { history.removeAt(0) }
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
