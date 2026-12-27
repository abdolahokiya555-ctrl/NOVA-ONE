package com.novaone.agent

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Real on-device language-model runtime.
 * The model is downloaded once to app-specific storage and inference runs locally.
 * A single executor owns Engine and Conversation for their complete lifecycle.
 */
class LocalLlmRuntime(context: Context) {
    companion object {
        const val MODEL_SIZE_LABEL = "584 MB"
        private const val MIN_MODEL_BYTES = 500L * 1024L * 1024L
        private const val MODEL_URL =
            "https://huggingface.co/On-device/Gemma3-1B-IT-litert-lm/resolve/main/gemma3-1b-it-int4.litertlm?download=true"
        private const val MODEL_NAME = "gemma3-1b-it-int4.litertlm"
    }

    private val appContext = context.applicationContext
    private val modelDirectory = File(
        appContext.getExternalFilesDir(null) ?: appContext.filesDir,
        "models"
    )
    private val modelFile = File(modelDirectory, MODEL_NAME)
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "NOVA-LiteRT-Inference").apply { priority = Thread.NORM_PRIORITY }
    }
    private val inferenceDispatcher = executor.asCoroutineDispatcher()

    @Volatile private var engine: Engine? = null
    @Volatile private var conversation: Conversation? = null

    fun isModelInstalled(): Boolean = modelFile.isFile && modelFile.length() >= MIN_MODEL_BYTES
    fun isReady(): Boolean = engine != null && conversation != null

    suspend fun downloadModel(onProgress: (Int) -> Unit) = withContext(Dispatchers.IO) {
        if (isModelInstalled()) {
            onProgress(100)
            return@withContext
        }
        modelDirectory.mkdirs()
        val partial = File(modelDirectory, "$MODEL_NAME.part")
        partial.delete()

        val connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "NOVA-ONE-Android")
        }

        try {
            connection.connect()
            val status = connection.responseCode
            check(status in 200..299) { "تعذر تنزيل النموذج (HTTP $status)." }
            val expectedBytes = connection.contentLengthLong
            connection.inputStream.use { input ->
                FileOutputStream(partial).use { output ->
                    val buffer = ByteArray(1024 * 1024)
                    var downloaded = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        downloaded += count
                        if (expectedBytes > 0L) {
                            onProgress(((downloaded * 100L) / expectedBytes).toInt().coerceIn(0, 99))
                        }
                    }
                    output.fd.sync()
                }
            }

            val actualBytes = partial.length()
            check(actualBytes >= MIN_MODEL_BYTES) {
                "الملف ناقص أو غير صالح: الحجم المحمّل ${actualBytes / (1024 * 1024)} MB."
            }
            if (expectedBytes > 0L) {
                check(actualBytes == expectedBytes) { "اكتمل التنزيل بحجم غير متطابق. أعد المحاولة." }
            }
            if (modelFile.exists()) modelFile.delete()
            check(partial.renameTo(modelFile)) { "تعذر حفظ ملف النموذج في تخزين التطبيق." }
            onProgress(100)
        } catch (error: Throwable) {
            partial.delete()
            throw error
        } finally {
            connection.disconnect()
        }
    }

    suspend fun initialize() = withContext(inferenceDispatcher) {
        if (isReady()) return@withContext
        check(isModelInstalled()) { "حمّل نموذج الذكاء الاصطناعي أولاً." }

        val candidate = Engine(
            EngineConfig(
                modelPath = modelFile.absolutePath,
                backend = Backend.CPU(),
                cacheDir = appContext.cacheDir.absolutePath
            )
        )
        var initialized = false
        try {
            candidate.initialize()
            initialized = true
            val session = candidate.createConversation(
                ConversationConfig(
                    systemInstruction = Contents.of(
                        "أنت NOVA-ONE، مساعد ذكي مفيد ودقيق. أجب بلغة المستخدم، وافهم العربية والدارجة المغربية. " +
                            "إذا لم تعرف معلومة فقل ذلك بوضوح. لا تدّع تنفيذ إجراءات في الهاتف؛ التطبيق هو الذي ينفذ الأوامر المصرح بها."
                    ),
                    samplerConfig = SamplerConfig(topK = 40, topP = 0.9, temperature = 0.7),
                    maxOutputToken = 512
                )
            )
            engine = candidate
            conversation = session
        } catch (error: Throwable) {
            if (initialized) runCatching { candidate.close() }
            throw error
        }
    }

    suspend fun reply(userMessage: String, agent: AgentId): String = withContext(inferenceDispatcher) {
        val activeConversation = checkNotNull(conversation) { "نموذج الذكاء الاصطناعي غير مفعّل." }
        val role = when (agent) {
            AgentId.DEVELOPER -> "أنت وكيل البرمجة. اشرح الحلول التقنية واكتب أمثلة قابلة للفهم."
            AgentId.STUDY -> "أنت وكيل التعلم. اشرح بالتدرج وبأمثلة بسيطة."
            AgentId.PLANNER -> "أنت وكيل التخطيط. حول الطلب إلى خطوات عملية قابلة للتنفيذ."
            AgentId.WRITER -> "أنت وكيل الكتابة. أنشئ نصوصاً سليمة حسب غرض المستخدم."
            AgentId.GENERAL, AgentId.AUTO, AgentId.DEVICE -> "أنت المساعد العام."
        }
        val prompt = "$role\nرسالة المستخدم: $userMessage"
        val answer = StringBuilder()
        activeConversation.sendMessageAsync(prompt).collect { message ->
            answer.append(message.toString())
        }
        answer.toString().trim().ifBlank { "ما قدرتش نولد جواب لهاد الطلب. جرب صياغة أخرى." }
    }


    /**
     * Ask the on-device model for a constrained device plan in an isolated
     * conversation. The result is untrusted and must be validated before review.
     */
    suspend fun proposeDevicePlan(userMessage: String): String = withContext(inferenceDispatcher) {
        require(userMessage.isNotBlank() && userMessage.length <= 6000)
        val activeEngine = checkNotNull(engine) { "نموذج الذكاء الاصطناعي غير مفعّل." }
        val planner = activeEngine.createConversation(
            ConversationConfig(
                systemInstruction = Contents.of(
                    "You are an Android task planner. Return ONLY one JSON object, no markdown. " +
                    "Schema: {\\"title\\":string,\\"steps\\":[{\\"action\\":string,\\"target\\":string?,\\"text\\":string?}]}. " +
                    "Allowed actions only: open_app(target app label), click_text(target exact visible label), " +
                    "type_text(text literal), wait_for_text(target exact visible text), expect_text(target exact visible text), " +
                    "wait, scroll_forward, open_wifi_settings, open_bluetooth_settings, open_settings. " +
                    "Use 1 to 12 steps. The first step must open_app or one settings action. " +
                    "Never invent app names: use the user's named app. Never invent screen labels; use only labels stated by the user. " +
                    "Do not send, publish, call, buy, pay, delete, submit, confirm, or change account/security settings. " +
                    "Do not include password entry. If the request cannot be represented safely, return {\\"title\\":\\"غير مدعوم\\",\\"steps\\":[]}."
                ),
                samplerConfig = SamplerConfig(topK = 20, topP = 0.8, temperature = 0.1),
                maxOutputToken = 768
            )
        )
        try {
            val answer = StringBuilder()
            planner.sendMessageAsync(
                "حوّل طلب المستخدم إلى خطة Android JSON حسب القواعد فقط. الطلب: " + userMessage
            ).collect { chunk -> answer.append(chunk.toString()) }
            answer.toString().trim()
        } finally {
            runCatching { planner.close() }
        }
    }

    fun close() {
        runCatching {
            executor.execute {
                runCatching { conversation?.close() }
                conversation = null
                runCatching { engine?.close() }
                engine = null
                executor.shutdown()
            }
        }
    }
}
