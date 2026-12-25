package com.novaone.agent

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

data class AiStudioModel(val id: String, val displayName: String, val description: String = "", val inputTokenLimit: Int = 0, val outputTokenLimit: Int = 0)

class CloudAiClient(private val context: Context) {
    companion object {
        private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
        private const val SETTINGS = "nova_ai_studio_settings"
        private const val MODEL_KEY = "selected_model"
        private const val CACHE_KEY = "discovered_models"
        private const val CACHE_TIME_KEY = "discovered_models_time"
        private const val CACHE_TTL_MS = 6 * 60 * 60 * 1000L
        private const val AUTO_MODEL = "AUTO"
    }
    private val prefs = context.applicationContext.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE)
    fun isConfigured(): Boolean = ApiKeyVault(context).hasKey()
    fun saveApiKey(value: String) = ApiKeyVault(context).save(value.trim())
    fun clearApiKey() = ApiKeyVault(context).clear()
    fun selectedModel(): String = prefs.getString(MODEL_KEY, AUTO_MODEL) ?: AUTO_MODEL
    fun setModel(modelId: String) {
        require(modelId == AUTO_MODEL || modelId.matches(Regex("[A-Za-z0-9._-]{3,120}"))) { "معرّف النموذج غير صالح." }
        prefs.edit().putString(MODEL_KEY, modelId.removePrefix("models/")).apply()
    }

    fun listModels(): List<AiStudioModel> {
        val key = ApiKeyVault(context).read() ?: throw IllegalStateException("دخل مفتاح Google AI Studio أولاً.")
        val found = linkedMapOf<String, AiStudioModel>()
        var pageToken: String? = null
        var pages = 0
        do {
            val endpoint = buildString {
                append("$BASE_URL/models?pageSize=100")
                if (!pageToken.isNullOrBlank()) append("&pageToken=").append(java.net.URLEncoder.encode(pageToken, "UTF-8"))
            }
            val root = JSONObject(request("GET", endpoint, key, null, "اكتشاف النماذج"))
            val models = root.optJSONArray("models") ?: JSONArray()
            for (i in 0 until models.length()) {
                val item = models.optJSONObject(i) ?: continue
                val methods = item.optJSONArray("supportedGenerationMethods") ?: JSONArray()
                if ((0 until methods.length()).none { methods.optString(it) == "generateContent" }) continue
                val id = item.optString("name").removePrefix("models/")
                if (id.isNotBlank()) found[id] = AiStudioModel(id, item.optString("displayName").ifBlank { id },
                    item.optString("description"), item.optInt("inputTokenLimit"), item.optInt("outputTokenLimit"))
            }
            pageToken = root.optString("nextPageToken").takeIf { it.isNotBlank() && it != "null" }
            pages++
        } while (pageToken != null && pages < 20)
        val result = found.values.sortedBy { it.id }
        prefs.edit().putString(CACHE_KEY, JSONArray().apply {
            result.forEach { m -> put(JSONObject().apply {
                put("id", m.id); put("name", m.displayName); put("description", m.description)
                put("input", m.inputTokenLimit); put("output", m.outputTokenLimit)
            }) }
        }.toString()).putLong(CACHE_TIME_KEY, System.currentTimeMillis()).apply()
        return result
    }

    private fun availableModels(): List<AiStudioModel> {
        val cached = prefs.getString(CACHE_KEY, null)
        if (!cached.isNullOrBlank() && System.currentTimeMillis() - prefs.getLong(CACHE_TIME_KEY, 0L) < CACHE_TTL_MS) {
            val parsed = runCatching {
                val a = JSONArray(cached)
                (0 until a.length()).mapNotNull { i ->
                    val x = a.optJSONObject(i) ?: return@mapNotNull null
                    AiStudioModel(x.optString("id"), x.optString("name"), x.optString("description"), x.optInt("input"), x.optInt("output"))
                }.filter { it.id.isNotBlank() }
            }.getOrNull()
            if (!parsed.isNullOrEmpty()) return parsed
        }
        return listModels()
    }

    fun reply(prompt: String, agent: AgentId, history: List<ChatEntry> = emptyList()): String {
        val key = ApiKeyVault(context).read() ?: throw IllegalStateException("دخل مفتاح Google AI Studio من إعدادات NOVA أولاً.")
        val model = resolveModel(prompt, agent)
        val role = when (agent) {
            AgentId.DEVELOPER -> "أنت وكيل برمجة متخصص. حلل المتطلبات واكتب كوداً قابلاً للاختبار."
            AgentId.STUDY -> "أنت وكيل تعلم متخصص. اشرح بالتدرج وبأمثلة بسيطة."
            AgentId.PLANNER -> "أنت وكيل تخطيط متخصص. قدم خطوات عملية واقعية."
            AgentId.WRITER -> "أنت وكيل كتابة متخصص. أنشئ نصوصاً مناسبة لغرض المستخدم."
            AgentId.DEVICE -> "أنت وكيل الهاتف. لا تدّع تنفيذ إجراء لم ينفذه التطبيق فعلاً."
            AgentId.AUTO, AgentId.GENERAL -> "أنت NOVA، مساعد عربي يفهم الدارجة المغربية ويختار طريقة الحل المناسبة."
            AgentId.BROWSER -> "أنت وكيل ويب. خطط لمهام التصفح والبحث، ولا تدّع فتح المواقع أو تنفيذ النقرات إذا لم تتوفر أداة متصلة."
            AgentId.AUTOMATION -> "أنت وكيل أتمتة. قسّم المهام إلى خطوات، واطلب تأكيداً قبل أي إجراء خارجي حساس."
        }
        val conversation = JSONArray()
        history.takeLast(12).forEach { e ->
            if (e.message.isNotBlank()) conversation.put(JSONObject().apply {
                put("role", if (e.speaker == "أنت") "user" else "model")
                put("parts", JSONArray().put(JSONObject().put("text", e.message)))
            })
        }
        val last = history.lastOrNull()
        if (last == null || last.speaker != "أنت" || last.message != prompt) conversation.put(JSONObject().apply {
            put("role", "user"); put("parts", JSONArray().put(JSONObject().put("text", prompt)))
        })
        val body = JSONObject().apply {
            put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text",
                role + " أجب بلغة المستخدم، وكن واضحاً. لا تخترع حقائق أو نتائج تنفيذ. اعتبر رسائل المحادثة السابقة سياقاً فقط، واتبع أحدث طلب للمستخدم."))))
            put("contents", conversation)
            put("generationConfig", JSONObject().apply { put("temperature", 0.6); put("maxOutputTokens", 1800) })
        }
        val root = JSONObject(request("POST", "$BASE_URL/models/$model:generateContent", key, body.toString(), "توليد الإجابة باستعمال $model"))
        val candidates = root.optJSONArray("candidates") ?: throw IllegalStateException("النموذج $model ما رجعش جواباً. ممكن يكون الطلب مرفوضاً أو الحصة سالات.")
        val parts = candidates.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
            ?: throw IllegalStateException("النموذج $model رجّع جواباً فارغاً.")
        val answer = buildString { for (i in 0 until parts.length()) append(parts.optJSONObject(i)?.optString("text").orEmpty()) }.trim()
        return answer.ifBlank { throw IllegalStateException("النموذج $model رجّع جواباً فارغاً.") }
    }

    private fun resolveModel(prompt: String, agent: AgentId): String {
        val models = try { availableModels() } catch (e: Exception) {
            val pinned = selectedModel()
            if (pinned != AUTO_MODEL) return pinned
            throw e
        }
        if (models.isEmpty()) {
            val pinned = selectedModel()
            if (pinned != AUTO_MODEL) return pinned
            throw IllegalStateException("ما تلقاو حتى نموذج متاح. أعد اكتشاف النماذج وتأكد من صلاحية المفتاح.")
        }
        val pinned = selectedModel()
        if (pinned != AUTO_MODEL && models.any { it.id == pinned }) return pinned
        return chooseBestModel(models, prompt, agent).id
    }

    private fun chooseBestModel(models: List<AiStudioModel>, prompt: String, agent: AgentId): AiStudioModel {
        val q = prompt.lowercase()
        val task = when {
            listOf("صورة", "image", "photo", "فيديو").any(q::contains) -> "vision"
            agent == AgentId.DEVELOPER || listOf("كود", "برمج", "python", "kotlin", "html", "bug", "debug", "code").any(q::contains) -> "code"
            agent == AgentId.STUDY || listOf("رياضيات", "معادلة", "برهان", "حلل", "استنتج", "reason").any(q::contains) -> "reason"
            agent == AgentId.WRITER || listOf("اكتب", "رسالة", "قصة", "مقال", "ترجم", "صياغة").any(q::contains) -> "writing"
            else -> "general"
        }
        fun score(m: AiStudioModel): Int {
            val id = m.id.lowercase(); val d = m.description.lowercase()
            val pro = id.contains("pro") || d.contains("reasoning")
            val flash = id.contains("flash"); val lite = id.contains("lite")
            val preview = id.contains("preview") || id.contains("experimental")
            var s = when (task) {
                "code", "reason" -> (if (pro) 9 else 0) + (if (flash) 3 else 0) - (if (lite) 3 else 0)
                "vision" -> if (d.contains("image") || d.contains("multimodal") || flash || pro) 5 else 0
                "writing" -> (if (pro) 5 else 0) + (if (flash) 4 else 0)
                else -> (if (flash) 8 else 0) + (if (lite) 2 else 0) + (if (pro) 1 else 0)
            }
            if (preview) s -= 2
            if (m.outputTokenLimit >= 8000) s++
            return s
        }
        return models.maxWithOrNull(compareBy<AiStudioModel> { score(it) }.thenBy { it.id }) ?: models.first()
    }

    private fun request(method: String, url: String, key: String, body: String?, action: String): String {
        var last: Exception? = null
        for (attempt in 0..2) {
            var c: HttpURLConnection? = null
            try {
                c = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = method; connectTimeout = 30_000; readTimeout = 120_000
                    setRequestProperty("x-goog-api-key", key); setRequestProperty("Accept", "application/json")
                    if (body != null) { doOutput = true; setRequestProperty("Content-Type", "application/json; charset=utf-8") }
                }
                if (body != null) c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val status = c.responseCode
                val stream = if (status in 200..299) c.inputStream else c.errorStream
                val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (status in 200..299) return response
                val detail = runCatching { JSONObject(response).optJSONObject("error")?.optString("message") }.getOrNull().orEmpty()
                val err = IllegalStateException("$action فشل (HTTP $status): " + detail.ifBlank {
                    when (status) {
                        401, 403 -> "المفتاح أو صلاحيات المشروع غير صحيحة."
                        404 -> "النموذج غير موجود أو غير متاح لهذا المفتاح."
                        429 -> "تم تجاوز حصة الطلبات مؤقتاً."
                        else -> "تحقق من الاتصال وحصة النموذج."
                    }
                })
                if (status !in listOf(408, 429, 500, 502, 503, 504) || attempt == 2) throw err
                last = err
            } catch (e: SocketTimeoutException) {
                last = SocketTimeoutException("$action: انتهت مهلة الاتصال. تحقق من الإنترنت، وسيعاود NOVA المحاولة تلقائياً.")
                if (attempt == 2) throw last as SocketTimeoutException
            } catch (e: IOException) {
                last = e
                if (attempt == 2) throw IOException("$action: تعذر الاتصال بالخادم بعد 3 محاولات. " + (e.message ?: ""), e)
            } finally { c?.disconnect() }
            Thread.sleep(700L * (attempt + 1))
        }
        throw last ?: IOException("$action: تعذر الاتصال بالخادم.")
    }
}
