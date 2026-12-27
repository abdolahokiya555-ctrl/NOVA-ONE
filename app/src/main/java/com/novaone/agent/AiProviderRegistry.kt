package com.novaone.agent

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class RealtimeTransport { NONE, OPENAI, GEMINI, OPENROUTER, MINICPM }

/** Native mapping of OpenSky 0.9.18's provider families and their protocols. */
enum class AiProvider(
    val id: String,
    val label: String,
    val baseUrl: String,
    val defaultModel: String,
    val needsKey: Boolean,
    val protocol: String,
    val realtime: RealtimeTransport = RealtimeTransport.NONE
) {
    ON_DEVICE("on_device", "النموذج المحلي • InternVL", "", "", false, "local"),
    OPENAI("openai", "OpenAI • Responses API", "https://api.openai.com/v1", "gpt-6.1-terra", true, "responses"),
    OPENAI_REALTIME("api", "OpenAI Realtime • PCM/WebSocket", "https://api.openai.com/v1", "gpt-realtime-2.1", true, "live_openai", RealtimeTransport.OPENAI),
    GOOGLE("google", "Google • OpenAI-compatible", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-4-neon", true, "chat"),
    GEMINI("gemini", "Google Gemini Live • PCM/WebSocket", "https://generativelanguage.googleapis.com/v1beta", "gemini-4-live", true, "live_gemini", RealtimeTransport.GEMINI),
    GEMINI_CHAT("gemini_chat", "Google Gemini • generateContent", "https://generativelanguage.googleapis.com/v1beta", "gemini-2.5-flash", true, "gemini"),
    OPENROUTER("openrouter", "OpenRouter • Chat Completions", "https://openrouter.ai/api/v1", "openai/gpt-6.1-terra", true, "chat"),
    OPENROUTER_REALTIME("routerlive", "OpenRouter Realtime • PCM/WebSocket", "https://openrouter.ai/api/v1", "google/gemini-3.8-live", true, "live_openrouter", RealtimeTransport.OPENROUTER),
    DEEPSEEK("deepseek", "DeepSeek • Chat Completions", "https://api.deepseek.com/v1", "deepseek-flash", true, "chat"),
    VERCEL("vercel", "Vercel AI Gateway", "https://ai-gateway.vercel.sh/v1", "openai/gpt-6.1-terra", true, "chat"),
    TRUSTEDROUTER("trustedrouter", "TrustedRouter", "https://api.trustedrouter.com/v1", "anthropic/claude-haiku-5.5", true, "chat"),
    OLLAMA("ollama", "Ollama • خادم محلي", "http://127.0.0.1:11434", "qwen3-vl:2b-instruct", false, "ollama"),
    STUDIO("studio", "MonstarX Studio • محلي", "http://127.0.0.1:8080/v1", "", false, "studio"),
    MINICPM("minicpm", "MiniCPM-o • PCM + شاشة محلي", "http://127.0.0.1:9060", "MiniCPM-o 4.5", false, "minicpm", RealtimeTransport.MINICPM),
    CUSTOM("custom", "خادم OpenAI-compatible مخصص", "", "", false, "chat"),
    CHATGPT_CODEX("chatgpt", "ChatGPT / Codex • OAuth غير منقول", "", "", false, "unsupported");

    val selectable: Boolean get() = this != CHATGPT_CODEX
    val isLive: Boolean get() = realtime != RealtimeTransport.NONE
    /** Exact environment-variable names used by OpenSky 0.9.18. These are names, not credentials. */
    val keyEnvironment: String get() = when (this) {
        OPENAI, OPENAI_REALTIME -> "OPENAI_API_KEY"
        GOOGLE, GEMINI, GEMINI_CHAT -> "GEMINI_API_KEY"
        VERCEL -> "AI_GATEWAY_API_KEY"
        DEEPSEEK -> "DEEPSEEK_API_KEY"
        OPENROUTER, OPENROUTER_REALTIME -> "OPENROUTER_API_KEY"
        TRUSTEDROUTER -> "TRUSTEDROUTER_API_KEY"
        CUSTOM -> "OPENSKY_CUSTOM_API_KEY"
        else -> ""
    }
    companion object {
        fun fromId(id: String): AiProvider = entries.firstOrNull { it.id == id } ?: ON_DEVICE
        fun selectableProviders(): List<AiProvider> = entries.filter { it.selectable }
    }
}

data class AiProviderSettings(
    val provider: AiProvider = AiProvider.ON_DEVICE,
    val baseUrl: String = "",
    val model: String = "",
    val apiKey: String = ""
)

object AiProviderConfigStore {
    // Keep the v1 preference namespace and Keystore alias so previously saved keys remain decryptable.
    private const val PREFS = "nova_ai_provider"
    private const val ALIAS = "nova_provider_key_v1"

    fun load(context: Context, requestedProvider: AiProvider? = null): AiProviderSettings {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val storedProvider = AiProvider.fromId(p.getString("provider", AiProvider.ON_DEVICE.id).orEmpty())
        val provider = requestedProvider ?: storedProvider
        val slot = credentialSlot(provider)
        val legacyProvider = credentialFamily(storedProvider)
        val encrypted = p.getString(slot, "").orEmpty().ifBlank {
            if (legacyProvider == credentialFamily(provider)) p.getString("secret", "").orEmpty() else ""
        }
        val secret = if (encrypted.isBlank()) "" else runCatching { decrypt(encrypted) }.getOrDefault("")
        val sameLegacyProfile = storedProvider == provider
        return AiProviderSettings(
            provider,
            p.getString("base_url_${provider.id}", "").orEmpty().ifBlank {
                if (sameLegacyProfile) p.getString("base_url", provider.baseUrl).orEmpty() else provider.baseUrl
            },
            p.getString("model_${provider.id}", "").orEmpty().ifBlank {
                if (sameLegacyProfile) p.getString("model", provider.defaultModel).orEmpty() else provider.defaultModel
            },
            secret
        )
    }

    fun save(context: Context, settings: AiProviderSettings) {
        val provider = settings.provider
        require(provider.selectable) { "تسجيل الدخول إلى ChatGPT/Codex عبر OAuth لم يُنقل بعد." }
        require(provider == AiProvider.ON_DEVICE || settings.model.isNotBlank()) { "اسم النموذج مطلوب." }
        if (provider == AiProvider.OLLAMA) require(isLocalModelName(settings.model)) { "اختر نموذج Ollama محلياً." }
        val base = (settings.baseUrl.ifBlank { provider.baseUrl }).trim().trimEnd('/')
        if (provider != AiProvider.ON_DEVICE) validateUrl(base)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val slot = credentialSlot(provider)
        val oldProvider = AiProvider.fromId(prefs.getString("provider", AiProvider.ON_DEVICE.id).orEmpty())
        val legacy = if (credentialFamily(oldProvider) == credentialFamily(provider)) {
            prefs.getString("secret", "").orEmpty()
        } else ""
        val oldSecret = prefs.getString(slot, "").orEmpty().ifBlank { legacy }
        val key = settings.apiKey.trim()
        require(!provider.needsKey || key.isNotBlank() || oldSecret.isNotBlank()) { "مفتاح API مطلوب لهذا المزوّد." }
        val secret = when {
            key.isNotBlank() -> encrypt(key)
            provider == AiProvider.ON_DEVICE -> ""
            else -> oldSecret
        }
        prefs.edit()
            .putString("provider", provider.id)
            .putString("base_url", base)
            .putString("model", settings.model.trim())
            .putString("base_url_${provider.id}", base)
            .putString("model_${provider.id}", settings.model.trim())
            .putString(slot, secret)
            .putString("secret", secret)
            .apply()
    }

    private fun credentialFamily(provider: AiProvider): String = when (provider) {
        AiProvider.OPENAI_REALTIME -> AiProvider.OPENAI.id
        AiProvider.OPENROUTER_REALTIME -> AiProvider.OPENROUTER.id
        AiProvider.GEMINI, AiProvider.GEMINI_CHAT -> AiProvider.GOOGLE.id
        else -> provider.id
    }

    private fun credentialSlot(provider: AiProvider): String = "secret_" + credentialFamily(provider)

    private fun isLocalModelName(value: String): Boolean =
        value.length in 1..160 && value.matches(Regex("[\\w][\\w.:/-]*")) &&
            !Regex("(?:^|[-:/.])cloud(?:$|[:/.-])", RegexOption.IGNORE_CASE).containsMatchIn(value)

    private fun isPrivateHost(hostValue: String): Boolean {
        val host = hostValue.lowercase()
        return host == "localhost" || host.endsWith(".local") || host == "127.0.0.1" ||
            host == "::1" || host == "10.0.2.2" || host.startsWith("10.") ||
            host.startsWith("192.168.") || host.startsWith("169.254.") ||
            Regex("^172\\.(1[6-9]|2[0-9]|3[01])\\..+").matches(host)
    }

    private fun validateUrl(value: String) {
        val uri = runCatching { URI(value) }.getOrNull() ?: throw IllegalArgumentException("عنوان الخدمة غير صالح.")
        val host = uri.host?.lowercase().orEmpty()
        val secure = uri.scheme == "https"
        require((secure || (uri.scheme == "http" && isPrivateHost(host))) &&
            host.isNotBlank() && uri.userInfo == null && value.length <= 500) {
            "استعمل HTTPS، أو عنوان شبكة محلية خاصة. لا ترسل مفاتيحك عبر HTTP عام."
        }
        require(uri.query == null && uri.fragment == null) { "عنوان الخدمة لا يجب أن يحتوي query أو fragment." }
    }

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        return Base64.encodeToString(cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }

    private fun decrypt(value: String): String {
        val bytes = Base64.decode(value, Base64.NO_WRAP)
        require(bytes.size > 12) { "مفتاح المزوّد المخزن تالف." }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        return cipher.doFinal(bytes.copyOfRange(12, bytes.size)).toString(Charsets.UTF_8)
    }
}

object AiProviderClient {
    suspend fun reply(context: Context, message: String): String = withContext(Dispatchers.IO) {
        require(message.isNotBlank()) { "الرسالة فارغة." }
        val settings = AiProviderConfigStore.load(context)
        val provider = settings.provider
        require(provider != AiProvider.ON_DEVICE) { "النموذج المحلي محدد." }
        require(provider.selectable) { "تسجيل الدخول إلى ChatGPT/Codex عبر OAuth ليس جزءاً من منفذ Android الحالي." }
        require(!provider.isLive && provider.protocol != "minicpm") {
            "هذا الاتصال مخصص للبث الصوتي المباشر. استعمل زر LIVE بدل إرسال رسالة نصية."
        }
        val model = settings.model.ifBlank { provider.defaultModel }
        require(model.isNotBlank()) { "اختر نموذجاً من كتالوج المزوّد." }
        val root = settings.baseUrl.ifBlank { provider.baseUrl }.trimEnd('/')
        val body = when (provider.protocol) {
            "responses" -> JSONObject().put("model", model).put("store", false)
                .put("input", JSONArray().put(JSONObject().put("role", "user")
                    .put("content", JSONArray().put(JSONObject().put("type", "input_text").put("text", message)))))
            "gemini" -> JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", message)))))
            "ollama" -> JSONObject().put("model", model).put("stream", false)
                .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", message)))
            else -> JSONObject().put("model", model).put("stream", false)
                .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", message)))
        }
        val endpoint = when (provider.protocol) {
            "responses" -> "$root/responses"
            "gemini" -> "$root/models/" + encodePath(model) + ":generateContent"
            "ollama" -> "$root/api/chat"
            else -> if (root.endsWith("/chat/completions")) root else "$root/chat/completions"
        }
        val result = requestJson(endpoint, settings, body, 90000)
        val answer = when (provider.protocol) {
            "responses" -> result.optString("output_text").ifBlank { collectResponseOutput(result) }
            "gemini" -> result.optJSONArray("candidates")?.optJSONObject(0)
                ?.optJSONObject("content")?.optJSONArray("parts")?.let(::collectTextParts).orEmpty()
            "ollama" -> result.optJSONObject("message")?.optString("content").orEmpty()
            else -> result.optJSONArray("choices")?.optJSONObject(0)
                ?.optJSONObject("message")?.optString("content").orEmpty()
        }
        answer.trim().ifBlank { "المزوّد رجّع جواباً فارغاً." }
    }

    suspend fun discoverModels(context: Context, settings: AiProviderSettings): List<String> = withContext(Dispatchers.IO) {
        val provider = settings.provider
        require(provider.selectable) { "تسجيل الدخول إلى ChatGPT/Codex عبر OAuth غير متاح في هذا المنفذ." }
        if (provider == AiProvider.ON_DEVICE) return@withContext listOf("InternVL3_5-1B • محلي")
        val effectiveSettings = if (settings.apiKey.isBlank()) {
            settings.copy(apiKey = AiProviderConfigStore.load(context, provider).apiKey)
        } else settings
        val root = settings.baseUrl.ifBlank { provider.baseUrl }.trimEnd('/')
        val endpoint = when {
            provider == AiProvider.MINICPM -> "$root/health"
            provider == AiProvider.OLLAMA -> "$root/api/tags"
            provider == AiProvider.GEMINI || provider == AiProvider.GEMINI_CHAT -> "$root/models"
            else -> if (root.endsWith("/models")) root else "$root/models"
        }
        val json = requestJson(endpoint, effectiveSettings, null, 8000)
        when {
            provider == AiProvider.GEMINI || provider == AiProvider.GEMINI_CHAT -> {
                val wantedMethod = if (provider == AiProvider.GEMINI) "bidiGenerateContent" else "generateContent"
                val arr = json.optJSONArray("models") ?: JSONArray()
                (0 until arr.length()).mapNotNull { i ->
                    val item = arr.optJSONObject(i) ?: return@mapNotNull null
                    val methods = item.optJSONArray("supportedGenerationMethods") ?: JSONArray()
                    if ((0 until methods.length()).none { methods.optString(it).equals(wantedMethod, ignoreCase = true) }) null
                    else item.optString("name").removePrefix("models/").takeIf(::validModelId)
                }.distinct().sorted().ifEmpty {
                    if (provider == AiProvider.GEMINI) listOf("gemini-4-live", "gemini-3.8-live") else emptyList()
                }
            }
            provider == AiProvider.OLLAMA -> {
                val arr = json.optJSONArray("models") ?: JSONArray()
                val localNames = (0 until arr.length()).mapNotNull { i ->
                    val item = arr.optJSONObject(i) ?: return@mapNotNull null
                    val name = item.optString("name")
                    if (item.has("remote_host") || item.has("remote_model")) null else name.takeIf(::isLocalModelName)
                }.distinct().sorted()
                // OpenSky's local agent needs image understanding, not merely a model tag.
                localNames.filter { modelId ->
                    runCatching {
                        val info = requestJson("$root/api/show", effectiveSettings, JSONObject().put("model", modelId), 8000)
                        !info.has("remote_host") && !info.has("remote_model") &&
                            hasValue(info.optJSONArray("capabilities"), "vision")
                    }.getOrDefault(false)
                }
            }
            provider == AiProvider.STUDIO -> {
                val arr = json.optJSONArray("data") ?: JSONArray()
                (0 until arr.length()).mapNotNull { i ->
                    val item = arr.optJSONObject(i) ?: return@mapNotNull null
                    val id = item.optString("id")
                    if (item.optString("owned_by") != "monstarx-studio" ||
                        item.optJSONObject("capabilities")?.optBoolean("vision") == false) null
                    else id.takeIf(::validStudioModelId)
                }.distinct()
            }
            provider == AiProvider.MINICPM -> {
                require(json.optString("status") == "ok" && json.optString("engine") == "comni" &&
                    json.optBoolean("opensky_local")) { "خادم MiniCPM المحلي غير جاهز أو لا يدعم Live." }
                listOf(provider.defaultModel)
            }
            provider == AiProvider.OPENAI_REALTIME -> {
                val arr = json.optJSONArray("data") ?: JSONArray()
                (0 until arr.length()).mapNotNull { i ->
                    val id = arr.optJSONObject(i)?.optString("id").orEmpty()
                    id.takeIf { it.startsWith("gpt-realtime") && validModelId(it) }
                }.distinct().sorted()
            }
            provider == AiProvider.OPENROUTER_REALTIME -> {
                val arr = json.optJSONArray("data") ?: JSONArray()
                (0 until arr.length()).mapNotNull { i ->
                    val item = arr.optJSONObject(i) ?: return@mapNotNull null
                    val input = item.optJSONObject("architecture")?.optJSONArray("input_modalities") ?: JSONArray()
                    val output = item.optJSONObject("architecture")?.optJSONArray("output_modalities") ?: JSONArray()
                    val hasAudioIn = (0 until input.length()).any { input.optString(it) == "audio" }
                    val hasAudioOut = (0 until output.length()).any { output.optString(it) == "audio" }
                    val id = item.optString("id")
                    id.takeIf { hasAudioIn && hasAudioOut && validModelId(it) && !it.endsWith(":batch") }
                }.distinct().sorted()
            }
            else -> {
                val arr = json.optJSONArray("data") ?: JSONArray()
                (0 until arr.length()).mapNotNull { i ->
                    val item = arr.optJSONObject(i) ?: return@mapNotNull null
                    val id = item.optString("id")
                    if (!validModelId(id)) return@mapNotNull null
                    val allowed = when (provider) {
                        AiProvider.VERCEL -> {
                            val modalities = item.optJSONObject("modalities")
                            val supported = item.optJSONArray("supported_parameters")
                            val tags = item.optJSONArray("tags")
                            item.optString("type") == "language" &&
                                hasValue(modalities?.optJSONArray("input"), "image") &&
                                hasValue(modalities?.optJSONArray("output"), "text") &&
                                (if (supported == null) hasValue(tags, "tool-use") else hasValue(supported, "tools")) &&
                                !id.endsWith(":batch") && !id.endsWith("-batch")
                        }
                        AiProvider.OPENROUTER, AiProvider.TRUSTEDROUTER -> {
                            val architecture = item.optJSONObject("architecture")
                            val supported = item.optJSONArray("supported_parameters")
                            hasValue(architecture?.optJSONArray("input_modalities"), "image") &&
                                hasValue(architecture?.optJSONArray("output_modalities"), "text") &&
                                hasValue(supported, "tools") &&
                                !id.endsWith(":batch") && !id.endsWith("-batch")
                        }
                        else -> true
                    }
                    id.takeIf { allowed }
                }.distinct().sorted()
            }
        }
    }

    private fun requestJson(endpoint: String, settings: AiProviderSettings, body: JSONObject?, timeout: Int): JSONObject {
        val uri = URI(endpoint)
        require(uri.scheme == "https" || (uri.scheme == "http" && isPrivateHost(uri.host.orEmpty()))) {
            "تم رفض اتصال غير مشفر بخادم غير محلي."
        }
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = minOf(timeout, 15000)
            readTimeout = timeout
            requestMethod = if (body == null) "GET" else "POST"
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", "application/json")
            if (settings.apiKey.isNotBlank()) {
                if (settings.provider.protocol == "gemini" || settings.provider.protocol == "live_gemini") setRequestProperty("x-goog-api-key", settings.apiKey)
                else setRequestProperty("Authorization", "Bearer " + settings.apiKey)
            }
            if (settings.provider == AiProvider.OPENROUTER || settings.provider == AiProvider.OPENROUTER_REALTIME) {
                setRequestProperty("HTTP-Referer", "https://github.com/abdolahokiya555-ctrl/NOVA-ONE")
                setRequestProperty("X-Title", "NOVA-ONE Android")
            }
            if (body != null) doOutput = true
        }
        return try {
            if (body != null) connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText().take(65536) }.orEmpty()
            check(code in 200..299) {
                "فشل الاتصال بالمزوّد (HTTP " + code + "). تحقق من المفتاح والنموذج والحصة وعنوان الخادم."
            }
            JSONObject(raw)
        } finally {
            connection.disconnect()
        }
    }

    private fun collectResponseOutput(json: JSONObject): String {
        val output = json.optJSONArray("output") ?: return ""
        val result = StringBuilder()
        for (i in 0 until output.length()) {
            val parts = output.optJSONObject(i)?.optJSONArray("content") ?: continue
            result.append(collectTextParts(parts))
        }
        return result.toString()
    }

    private fun collectTextParts(parts: JSONArray): String {
        val result = StringBuilder()
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            val type = part.optString("type")
            if (part.has("text") && (type.isBlank() || type in listOf("text", "output_text"))) {
                result.append(part.optString("text"))
            }
        }
        return result.toString()
    }

    private fun hasValue(array: JSONArray?, expected: String): Boolean =
        array != null && (0 until array.length()).any { array.optString(it) == expected }

    private fun validModelId(value: String): Boolean =
        value.length in 1..256 && value.matches(Regex("[~a-zA-Z0-9._:/+@-]+"))

    private fun validStudioModelId(value: String): Boolean =
        value.length in 1..160 && value.matches(Regex("[\\p{L}\\p{N}][\\p{L}\\p{N} ._+:()/-]*"))

    private fun isLocalModelName(value: String): Boolean =
        value.length in 1..160 && value.matches(Regex("[\\w][\\w.:/-]*")) &&
            !Regex("(?:^|[-:/.])cloud(?:$|[:/.-])", RegexOption.IGNORE_CASE).containsMatchIn(value)

    private fun encodePath(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun isPrivateHost(hostValue: String): Boolean {
        val host = hostValue.lowercase()
        return host == "localhost" || host.endsWith(".local") || host == "127.0.0.1" ||
            host == "::1" || host == "10.0.2.2" || host.startsWith("10.") ||
            host.startsWith("192.168.") || host.startsWith("169.254.") ||
            Regex("^172\\.(1[6-9]|2[0-9]|3[01])\\..+").matches(host)
    }
}
