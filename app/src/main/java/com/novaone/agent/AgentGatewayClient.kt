package com.novaone.agent

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Client for a self-hosted LangGraph Server.
 * Browser Use, Playwright and OpenHands are server-side tools attached to the
 * configured assistant; this Android client only submits tasks and reads results.
 */
class AgentGatewayClient(private val context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("nova_agent_gateway", Context.MODE_PRIVATE)
    private val tokenVault = AgentGatewayTokenVault(context)

    fun baseUrl(): String = prefs.getString("base_url", "").orEmpty().trim().trimEnd('/')
    fun assistantId(): String = prefs.getString("assistant_id", "agent").orEmpty().ifBlank { "agent" }
    fun isConfigured(): Boolean = baseUrl().startsWith("https://") && tokenVault.hasToken()

    fun saveSettings(url: String, assistant: String, token: String) {
        val normalized = url.trim().trimEnd('/')
        require(normalized.startsWith("https://")) { "استعمل عنوان HTTPS آمن للسيرفر." }
        require(normalized.length <= 240 && normalized.none { it.isWhitespace() }) { "عنوان السيرفر غير صالح." }
        require(assistant.matches(Regex("[A-Za-z0-9_.-]{1,80}"))) { "معرّف الوكيل غير صالح." }
        if (token.isNotBlank()) tokenVault.save(token.trim())
        require(tokenVault.hasToken()) { "خاص رمز مصادقة السيرفر." }
        if (baseUrl() != normalized || assistantId() != assistant) prefs.edit().remove("thread_id").apply()
        prefs.edit().putString("base_url", normalized).putString("assistant_id", assistant).apply()
    }

    fun clearSettings() {
        prefs.edit().clear().apply()
        tokenVault.clear()
    }

    fun testConnection(): String {
        val response = request("GET", "${baseUrl()}/ok", null)
        val root = runCatching { JSONObject(response) }.getOrNull()
        return root?.optString("status")?.takeIf { it.isNotBlank() } ?: "connected"
    }

    fun runTask(task: String): String {
        require(isConfigured()) { "ربط سيرفر المهام غير مكتمل." }
        require(task.isNotBlank() && task.length <= 12000) { "المهمة فارغة أو طويلة بزاف." }
        val threadId = prefs.getString("thread_id", null) ?: createThread()
        val body = JSONObject().apply {
            put("assistant_id", assistantId())
            put("input", JSONObject().put("messages", JSONArray().put(JSONObject()
                .put("role", "user").put("content", task))))
            put("stream_mode", JSONArray().put("values"))
        }
        val response = JSONObject(request("POST", "${baseUrl()}/threads/$threadId/runs/wait", body))
        val answer = extractAnswer(response)
        if (answer.isBlank()) throw IllegalStateException("السيرفر خدم الطلب ولكن ما رجعش نتيجة مقروءة.")
        return answer
    }

    private fun createThread(): String {
        val response = JSONObject(request("POST", "${baseUrl()}/threads", JSONObject()))
        val id = response.optString("thread_id")
        require(id.isNotBlank()) { "السيرفر ما رجعش thread_id صالح." }
        prefs.edit().putString("thread_id", id).apply()
        return id
    }

    private fun extractAnswer(root: JSONObject): String {
        for (key in listOf("answer", "result", "output", "response")) {
            val value = root.opt(key)
            if (value is String && value.isNotBlank()) return value
        }
        val messages = root.optJSONArray("messages")
            ?: root.optJSONObject("output")?.optJSONArray("messages")
        if (messages != null) {
            for (i in messages.length() - 1 downTo 0) {
                val message = messages.optJSONObject(i) ?: continue
                val role = message.optString("type", message.optString("role"))
                if (role.isNotBlank() && role !in listOf("ai", "assistant")) continue
                val content = message.opt("content")
                if (content is String && content.isNotBlank()) return content
                if (content is JSONArray) {
                    val chunks = buildList {
                        for (j in 0 until content.length()) {
                            val part = content.optJSONObject(j)
                            if (part != null) add(part.optString("text"))
                        }
                    }.filter { it.isNotBlank() }
                    if (chunks.isNotEmpty()) return chunks.joinToString("\n")
                }
            }
        }
        return ""
    }

    private fun request(method: String, endpoint: String, body: JSONObject?): String {
        val token = tokenVault.readToken() ?: throw IllegalStateException("رمز مصادقة السيرفر غير موجود.")
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15000
            readTimeout = 180000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/json")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val detail = runCatching { JSONObject(response).optString("detail") }.getOrNull().orEmpty()
                throw IllegalStateException("سيرفر المهام رجع HTTP $code. " + detail.ifBlank { "تحقق من عنوان السيرفر ورمز المصادقة وإعدادات LangGraph." })
            }
            return response
        } finally {
            connection.disconnect()
        }
    }
}
