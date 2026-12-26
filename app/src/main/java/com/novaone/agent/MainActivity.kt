package com.novaone.agent

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.os.Environment
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    companion object {
        const val EXTRA_PENDING_COMMAND = "com.novaone.agent.extra.PENDING_COMMAND"
    }

    private lateinit var transcript: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var agentStatus: TextView
    private lateinit var agentStrip: LinearLayout
    private lateinit var aiStatus: TextView
    private lateinit var engineStatus: TextView
    private lateinit var aiButton: Button
    private val localAi by lazy { LocalLlmRuntime(applicationContext) }
    private val geminiCredentials by lazy { GeminiCredentialStore(applicationContext) }
    private val huggingFaceCredentials by lazy { HuggingFaceCredentialStore(applicationContext) }
    private val geminiClient by lazy { GeminiInteractionsClient(applicationContext) }
    private lateinit var geminiButton: Button
    private lateinit var huggingFaceButton: Button
    private lateinit var driveButton: Button
    private val driveStorage by lazy { DriveStorageClient() }
    private val drivePreferences by lazy {
        getSharedPreferences("nova_drive_connection", MODE_PRIVATE)
    }
    private val driveAuthorizationRequestCode = 4203
    private var avatarView: NovaAvatarView? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val speechRequest = 4102
    private var restoringHistory = false
    private var selectedAgent = AgentId.AUTO
    private val activityScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val messageQueueMutex = Mutex()
    private val taskCoordinator = ExecutionCoordinator()
    private val taskExecutor by lazy { TaskPlanExecutor(taskCoordinator, AndroidTaskActionRuntime(this)) }

    private val navy = 0xFF101827.toInt()
    private val panel = 0xFF182438.toInt()
    private val accent = 0xFF65D6C4.toInt()
    private val muted = 0xFF9BAAC0.toInt()
    private val white = 0xFFF4F7FB.toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        buildInterface()
        updateAiControls()
        activityScope.launch {
            val saved = ConversationMemory.load(this@MainActivity)
            if (saved.isEmpty()) {
                addMessage("NOVA", "مرحبا بك فـ NOVA-ONE. اختار وكيلاً أو خلّي Auto يوجّه رسالتك. تقدر تحمل وتفعّل نموذج الذكاء الاصطناعي المحلي من البطاقة اللي فوق.")
            } else {
                restoringHistory = true
                saved.forEach { entry -> addMessage(entry.speaker, entry.message) }
                restoringHistory = false
            }
            consumePendingCommand(intent)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumePendingCommand(intent)
    }

    private fun consumePendingCommand(incoming: Intent?) {
        val command = incoming?.getStringExtra(EXTRA_PENDING_COMMAND)?.trim()
        incoming?.removeExtra(EXTRA_PENDING_COMMAND)
        if (!command.isNullOrBlank() && ::input.isInitialized) {
            input.setText(command)
            sendMessage()
        }
    }

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(12))
            setBackgroundColor(navy)
        }

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brand.addView(TextView(this).apply {
            text = "NOVA-ONE"
            textSize = 25f
            setTextColor(white)
            typeface = Typeface.DEFAULT_BOLD
        })
        brand.addView(TextView(this).apply {
            text = "مساعدك الذكي • إصدار تجريبي"
            textSize = 12f
            setTextColor(muted)
        })
        val clear = Button(this).apply {
            text = "مسح"
            textSize = 12f
            setTextColor(white)
            background = rounded(0xFF29384D.toInt(), 14)
            setOnClickListener { confirmClearHistory() }
        }
        top.addView(brand, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(clear)

        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(11), dp(14), dp(11))
            background = rounded(panel, 18)
        }
        engineStatus = TextView(this).apply {
            text = "●  NOVA-ONE • المحرك الأساسي جاهز"
            textSize = 14f
            setTextColor(white)
            typeface = Typeface.DEFAULT_BOLD
        }
        statusCard.addView(engineStatus)
        statusCard.addView(TextView(this).apply {
            text = "الرد الذكي يحتاج نموذجاً محلياً مفعّلاً أو مفتاح Google AI Studio صالحاً."
            textSize = 11f
            setTextColor(muted)
        })
        aiStatus = TextView(this).apply {
            text = "النموذج غير مثبت • الحجم التقريبي 584 MB"
            textSize = 11f
            setTextColor(muted)
            setPadding(0, dp(7), 0, dp(3))
        }
        aiButton = Button(this).apply {
            text = "تحميل نموذج الذكاء الاصطناعي (584 MB)"
            textSize = 12f
            setTextColor(navy)
            typeface = Typeface.DEFAULT_BOLD
            background = rounded(accent, 14)
            setOnClickListener { prepareLocalAi() }
        }
        huggingFaceButton = Button(this).apply {
            text = "إدارة رمز تنزيل Gemma"
            textSize = 11f
            setTextColor(white)
            background = rounded(0xFF29384D.toInt(), 14)
            setOnClickListener { manageHuggingFaceToken() }
        }
        geminiButton = Button(this).apply {
            text = "ربط Google AI Studio"
            textSize = 12f
            setTextColor(navy)
            typeface = Typeface.DEFAULT_BOLD
            background = rounded(accent, 14)
            setOnClickListener { showGeminiSetupDialog() }
        }
        driveButton = Button(this).apply {
            text = if (drivePreferences.getString("folder_id", null).isNullOrBlank())
                "ربط Google Drive للتخزين" else "إعادة الاتصال بـ Google Drive"
            textSize = 12f
            setTextColor(navy)
            typeface = Typeface.DEFAULT_BOLD
            background = rounded(accent, 14)
            setOnClickListener { connectGoogleDrive() }
        }
        val accessibilityButton = Button(this).apply {
            text = "تفعيل التحكم داخل التطبيقات"
            textSize = 12f
            setTextColor(white)
            background = rounded(0xFF29384D.toInt(), 14)
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("صلاحية التحكم")
                    .setMessage("فعّل خدمة NOVA-ONE من قائمة خدمات إمكانية الوصول في Android. بعد التفعيل تقدر تستخدم الضغط على العناصر، السحب، التمرير والكتابة في الحقل النشيط. كل ضغطة أو كتابة كتطلب تأكيدك.")
                    .setNegativeButton("إلغاء", null)
                    .setPositiveButton("فتح الإعدادات") { _, _ ->
                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }
                    .show()
            }
        }
        statusCard.addView(aiStatus)
        statusCard.addView(aiButton)
        statusCard.addView(huggingFaceButton)
        statusCard.addView(geminiButton)
        statusCard.addView(driveButton)
        statusCard.addView(accessibilityButton)

        val agentsTitle = TextView(this).apply {
            text = "الوكلاء المتخصصون"
            textSize = 14f
            setTextColor(white)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(2, dp(13), 2, dp(6))
        }
        agentStrip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val agentScroller = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(agentStrip)
        }
        AgentEngine.allAgents().forEach { agent ->
            val chip = TextView(this).apply {
                text = when (agent) {
                    AgentId.AUTO -> "✦ Auto"
                    AgentId.DEVICE -> "الهاتف"
                    AgentId.DEVELOPER -> "البرمجة"
                    AgentId.STUDY -> "التعلم"
                    AgentId.PLANNER -> "التخطيط"
                    AgentId.WRITER -> "الكتابة"
                    AgentId.GENERAL -> "عام"
                }
                textSize = 12f
                gravity = Gravity.CENTER
                setTextColor(if (agent == selectedAgent) navy else white)
                setPadding(dp(13), dp(9), dp(13), dp(9))
                background = rounded(if (agent == selectedAgent) accent else panel, 30)
                setOnClickListener {
                    selectedAgent = agent
                    refreshAgentChips()
                    agentStatus.text = "${agent.title} • ${agent.subtitle}"
                }
                tag = agent.name
            }
            val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            params.marginEnd = dp(7)
            agentStrip.addView(chip, params)
        }

        agentStatus = TextView(this).apply {
            text = "Auto • الاختيار التلقائي للوكيل"
            textSize = 11f
            setTextColor(muted)
            setPadding(3, dp(7), 3, dp(4))
        }

        scroll = ScrollView(this).apply { isFillViewport = true; clipToPadding = false }
        transcript = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(10))
        }
        scroll.addView(transcript, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        val composerCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(9), dp(8), dp(9), dp(7))
            background = rounded(panel, 20)
        }
        val composer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        input = EditText(this).apply {
            hint = "كتب رسالتك هنا..."
            textSize = 15f
            setTextColor(white)
            setHintTextColor(muted)
            setSingleLine(true)
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            textDirection = View.TEXT_DIRECTION_RTL
            imeOptions = EditorInfo.IME_ACTION_SEND
            background = rounded(0xFF223149.toInt(), 14)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND) { sendMessage(); true } else false
            }
        }
        val mic = Button(this).apply {
            text = "🎙"
            textSize = 17f
            setTextColor(white)
            background = rounded(0xFF29384D.toInt(), 14)
            contentDescription = "التحدث مع NOVA"
            setOnClickListener { startVoiceRecognition() }
        }
        val send = Button(this).apply {
            text = "إرسال"
            textSize = 13f
            setTextColor(navy)
            typeface = Typeface.DEFAULT_BOLD
            background = rounded(accent, 14)
            setOnClickListener { sendMessage() }
        }
        composer.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        composer.addView(mic, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = dp(6) })
        composer.addView(send, LinearLayout.LayoutParams(dp(68), dp(48)).apply { marginStart = dp(6) })
        composerCard.addView(composer)
        composerCard.addView(TextView(this).apply {
            text = "المحادثات كتتحفظ محلياً على الهاتف."
            textSize = 10f
            setTextColor(muted)
            setPadding(dp(5), dp(5), 0, 0)
        })

        root.addView(top)

        val avatarCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(5))
            background = rounded(0xFF15243A.toInt(), 18)
        }
        avatarCard.addView(TextView(this).apply {
            text = "NOVA • رفيقك الافتراضي"
            textSize = 12f
            setTextColor(accent)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        })
        avatarView = NovaAvatarView(this)
        avatarCard.addView(avatarView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(198)
        ))
        avatarCard.addView(TextView(this).apply {
            text = "كيستمع، كيتفاعل وكيعبّر بالحركة أثناء الكلام"
            textSize = 10f
            setTextColor(muted)
            gravity = Gravity.CENTER
        })
        root.addView(avatarCard, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(9) })

        root.addView(statusCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(13) })
        root.addView(agentsTitle)
        root.addView(agentScroller)
        root.addView(agentStatus)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(composerCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(7) })
        setContentView(root)
    }

    private fun refreshAgentChips() {
        for (i in 0 until agentStrip.childCount) {
            val chip = agentStrip.getChildAt(i) as? TextView ?: continue
            val agent = runCatching { AgentId.valueOf(chip.tag as String) }.getOrNull() ?: continue
            chip.setTextColor(if (agent == selectedAgent) navy else white)
            chip.background = rounded(if (agent == selectedAgent) accent else panel, 30)
        }
    }

    private fun sendMessage() {
        val message = input.text.toString().trim()
        if (message.isEmpty()) return
        input.setText("")
        addMessage("أنت", message)
        val q = message.lowercase(Locale.ROOT)
        val isLocalUtility = q.contains("الوقت") || q.contains("شحال فالساعة") ||
            q.contains("time") || q.contains("التاريخ") ||
            (q.contains("نهار") && q.contains("اليوم")) || q.contains("date")
        val reply = when {
            q.contains("الوقت") || q.contains("شحال فالساعة") || q.contains("time") ->
                AgentReply(AgentId.GENERAL, "الوقت دابا هو " + SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()))
            q.contains("التاريخ") || (q.contains("نهار") && q.contains("اليوم")) || q.contains("date") ->
                AgentReply(AgentId.GENERAL, "تاريخ اليوم هو " + SimpleDateFormat("EEEE، d MMMM yyyy", Locale("ar")).format(Date()))
            else -> AgentEngine.reply(message, selectedAgent)
        }

        val routedActions = reply.actions.ifEmpty { listOfNotNull(reply.action) }
        val isDevicePlanningRequest = routedActions.isEmpty() &&
            (selectedAgent == AgentId.AUTO || selectedAgent == AgentId.DEVICE) &&
            AndroidActionRouter.looksLikeDeviceCommand(message)
        val displayAgent = if (isDevicePlanningRequest) AgentId.DEVICE else reply.agent

        activityScope.launch {
            messageQueueMutex.withLock {
            val canUseModel = !isLocalUtility && reply.action == null &&
                (reply.agent != AgentId.DEVICE || isDevicePlanningRequest)
            val geminiKey = if (canUseModel) geminiCredentials.readApiKey() else null
            val useGemini = !geminiKey.isNullOrBlank()
            val useLocalModel = canUseModel && !useGemini && !isDevicePlanningRequest && localAi.isReady()
            agentStatus.text = when {
                useGemini && isDevicePlanningRequest ->
                    "Google AI Studio • تخطيط أمر الهاتف"
                useGemini -> "Google AI Studio • ${AgentModelRouter.modelFor(displayAgent, message)}"
                useLocalModel -> "NOVA AI • كيعالج الطلب محلياً..."
                isDevicePlanningRequest -> "وكيل الهاتف • خاص ربط نموذج Gemini لتفسير هاد الصيغة"
                else -> "${displayAgent.title} • ${displayAgent.subtitle}"
            }

            var modelPlannedActions = emptyList<String>()
            val answer = when {
                useGemini && isDevicePlanningRequest -> {
                    runCatching {
                        geminiClient.planDeviceActions(
                            apiKey = geminiKey!!,
                            model = AgentModelRouter.modelFor(AgentId.DEVICE, message),
                            userMessage = message
                        )
                    }.fold(
                        onSuccess = { interpretation ->
                            modelPlannedActions = interpretation.actions
                            if (interpretation.actions.isNotEmpty()) {
                                "فهمت الطلب. غادي ننفذ ${interpretation.actions.size} خطوات بالترتيب ونتحقق من كل خطوة."
                            } else {
                                interpretation.clarification ?: "الطلب محتاج توضيح قبل التنفيذ."
                            }
                        },
                        onFailure = { error ->
                            "تعذر تحليل أمر الهاتف: ${error.message ?: "تحقق من اتصال Gemini والمفتاح."}"
                        }
                    )
                }
                useGemini -> runCatching {
                    geminiClient.generate(
                        apiKey = geminiKey!!,
                        model = AgentModelRouter.modelFor(displayAgent, message),
                        agent = displayAgent,
                        userMessage = message
                    )
                }.getOrElse {
                    "تعذر الاتصال بـ Google AI Studio: ${it.message ?: "تحقق من الاتصال والمفتاح."}"
                }
                useLocalModel -> runCatching { localAi.reply(message, displayAgent) }
                    .getOrElse { "تعذر تشغيل النموذج المحلي: ${it.message ?: "خطأ غير معروف"}" }
                isDevicePlanningRequest ->
                    "هاد الأمر محتاج ربط Google AI Studio باش نفسروه لخطة آمنة. الأوامر المعروفة محلياً باقية خدامة."
                else -> reply.text
            }
            addMessage(displayAgent.title, answer)
            val plannedActions = routedActions.ifEmpty { modelPlannedActions }
            performLocalActions(plannedActions)
            speak(answer)
            }
        }
    }

    private fun manageHuggingFaceToken() {
        AlertDialog.Builder(this)
            .setTitle("رمز Hugging Face")
            .setMessage("رمز القراءة محفوظ مشفراً داخل Android Keystore ويُستخدم فقط لتنزيل نموذج Gemma. حذف الرمز لا يحذف ملف النموذج المثبت.")
            .setNegativeButton("إغلاق", null)
            .setPositiveButton("حذف الرمز من هذا الهاتف") { _, _ ->
                runCatching { huggingFaceCredentials.clearToken() }
                    .onSuccess {
                        updateAiControls()
                        Toast.makeText(this, "تم حذف رمز Hugging Face المحلي.", Toast.LENGTH_LONG).show()
                    }
                    .onFailure {
                        Toast.makeText(this, "تعذر حذف الرمز: ${it.message}", Toast.LENGTH_LONG).show()
                    }
            }
            .show()
    }

    private fun updateAiControls() {
        if (::huggingFaceButton.isInitialized) {
            huggingFaceButton.visibility =
                if (huggingFaceCredentials.hasToken()) View.VISIBLE else View.GONE
        }
        if (::engineStatus.isInitialized) {
            engineStatus.text = when {
                localAi.isReady() -> "●  نموذج Gemma المحلي يعمل"
                localAi.isModelInstalled() -> "●  نموذج Gemma موجود • لم يتم تشغيله"
                geminiCredentials.hasApiKey() -> "●  مفتاح Google AI Studio محفوظ • لم يتم اختبار الاتصال بعد"
                else -> "●  الأوامر الأساسية جاهزة • لا يوجد نموذج دردشة مفعّل"
            }
            engineStatus.setTextColor(if (localAi.isReady()) accent else white)
        }
        if (::geminiButton.isInitialized) {
            geminiButton.text = if (geminiCredentials.hasApiKey())
                "مفتاح Google AI Studio محفوظ • تغيير"
            else "ربط Google AI Studio"
        }
        if (localAi.isReady()) {
            aiStatus.text = "النموذج محمّل ويعمل محلياً."
            aiButton.text = "الذكاء الاصطناعي مفعّل"
            aiButton.isEnabled = false
        } else if (localAi.isModelInstalled()) {
            aiStatus.text = "النموذج موجود على الهاتف. اضغط لتشغيله."
            aiButton.text = "تشغيل نموذج الذكاء الاصطناعي"
        } else {
            aiStatus.text = "النموذج غير مثبت • الحجم التقريبي 584 MB"
            aiButton.text = "تحميل نموذج الذكاء الاصطناعي (584 MB)"
        }
    }



    private fun connectGoogleDrive() {
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(DriveStorageClient.DRIVE_FILE_SCOPE)))
            .build()
        driveButton.isEnabled = false
        Identity.getAuthorizationClient(this)
            .authorize(request)
            .addOnSuccessListener { authorization ->
                if (authorization.hasResolution()) {
                    val pendingIntent = authorization.pendingIntent
                    if (pendingIntent == null) {
                        driveButton.isEnabled = true
                        Toast.makeText(this, "Google لم يرجع طلب الموافقة. حاول من جديد.", Toast.LENGTH_LONG).show()
                        return@addOnSuccessListener
                    }
                    try {
                        startIntentSenderForResult(
                            pendingIntent.intentSender,
                            driveAuthorizationRequestCode,
                            null,
                            0,
                            0,
                            0
                        )
                    } catch (error: android.content.IntentSender.SendIntentException) {
                        driveButton.isEnabled = true
                        Toast.makeText(this, "تعذر فتح موافقة Google: ${error.message}", Toast.LENGTH_LONG).show()
                    }
                } else {
                    acceptDriveAuthorization(authorization.accessToken.orEmpty())
                }
            }
            .addOnFailureListener { error ->
                driveButton.isEnabled = true
                Toast.makeText(this, "تعذر ربط Google Drive: ${error.message ?: "خطأ تفويض"}", Toast.LENGTH_LONG).show()
            }
    }

    private fun acceptDriveAuthorization(accessToken: String) {
        if (accessToken.isBlank()) {
            driveButton.isEnabled = true
            Toast.makeText(this, "Google لم يمنح رمز الوصول إلى Drive.", Toast.LENGTH_LONG).show()
            return
        }
        activityScope.launch {
            try {
                agentStatus.text = "Google Drive • جاري تجهيز مجلد NOVA-ONE..."
                val savedFolderId = drivePreferences.getString("folder_id", null)
                val folderId = savedFolderId ?: driveStorage.ensureAppFolder(accessToken).also {
                    check(drivePreferences.edit().putString("folder_id", it).commit()) {
                        "تعذر حفظ إعداد اتصال Google Drive على الهاتف."
                    }
                }
                driveButton.text = "إدارة ملفات Google Drive"
                addMessage("NOVA", "تم ربط Google Drive وتجهيز مجلد NOVA-ONE. التخزين السحابي جاهز، أما تشغيل النماذج والحوسبة فليس من وظائف Drive.")
                showDriveManager(accessToken, folderId)
            } catch (error: Exception) {
                Toast.makeText(
                    this@MainActivity,
                    "فشل تجهيز Google Drive: ${error.message ?: "خطأ غير معروف"}",
                    Toast.LENGTH_LONG
                ).show()
            } finally {
                driveButton.isEnabled = true
            }
        }
    }

    private fun showDriveManager(accessToken: String, folderId: String) {
        val actions = arrayOf(
            "رفع نسخة احتياطية من المحادثات",
            "عرض وإدارة الملفات المحفوظة",
            "إغلاق"
        )
        AlertDialog.Builder(this)
            .setTitle("Google Drive • NOVA-ONE")
            .setMessage("الملفات التي ترفعها هنا تُخزن في مجلد NOVA-ONE داخل حسابك. لن يُحذف أي ملف تلقائياً عند انتهاء مهمة.")
            .setItems(actions) { _, which ->
                when (which) {
                    0 -> confirmConversationBackup(accessToken, folderId)
                    1 -> loadDriveFiles(accessToken, folderId)
                }
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun confirmConversationBackup(accessToken: String, folderId: String) {
        AlertDialog.Builder(this)
            .setTitle("رفع نسخة المحادثات")
            .setMessage("سيتم رفع سجل المحادثات المحفوظ محلياً إلى Google Drive. قد يحتوي السجل على معلومات شخصية؛ راجعه قبل الرفع.")
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("رفع النسخة") { _, _ ->
                activityScope.launch {
                    var temporary: File? = null
                    try {
                        val entries = ConversationMemory.load(this@MainActivity)
                        val array = JSONArray()
                        entries.forEach { entry ->
                            array.put(
                                JSONObject()
                                    .put("speaker", entry.speaker)
                                    .put("message", entry.message)
                                    .put("timestamp", entry.timestamp)
                            )
                        }
                        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                        temporary = File(cacheDir, "nova-conversation-backup-$stamp.json")
                        temporary!!.writeText(array.toString(2), Charsets.UTF_8)
                        val uploaded = driveStorage.uploadFile(
                            accessToken = accessToken,
                            folderId = folderId,
                            localFile = temporary!!,
                            remoteName = temporary!!.name,
                            mimeType = "application/json"
                        )
                        Toast.makeText(
                            this@MainActivity,
                            "تم رفع النسخة: ${uploaded.name}",
                            Toast.LENGTH_LONG
                        ).show()
                    } catch (error: Exception) {
                        Toast.makeText(
                            this@MainActivity,
                            "فشل رفع النسخة: ${error.message ?: "خطأ غير معروف"}",
                            Toast.LENGTH_LONG
                        ).show()
                    } finally {
                        temporary?.delete()
                    }
                }
            }
            .show()
    }

    private fun loadDriveFiles(accessToken: String, folderId: String) {
        activityScope.launch {
            try {
                val files = driveStorage.listFiles(accessToken, folderId)
                if (files.isEmpty()) {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("ملفات NOVA-ONE")
                        .setMessage("مجلد NOVA-ONE فارغ حالياً.")
                        .setPositiveButton("حسناً", null)
                        .show()
                    return@launch
                }
                val labels = files.map { file ->
                    val size = file.size?.let { String.format(Locale.US, "%.1f MB", it / 1048576.0) } ?: "الحجم غير معروف"
                    "${file.name} • $size"
                }.toTypedArray()
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("ملفات Google Drive")
                    .setItems(labels) { _, index ->
                        showDriveFileActions(accessToken, folderId, files[index])
                    }
                    .setNegativeButton("إغلاق", null)
                    .show()
            } catch (error: Exception) {
                Toast.makeText(
                    this@MainActivity,
                    "تعذر قراءة ملفات Drive: ${error.message ?: "خطأ غير معروف"}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun showDriveFileActions(
        accessToken: String,
        folderId: String,
        storedFile: DriveStoredFile
    ) {
        val actions = arrayOf("تنزيل إلى ملفات NOVA-ONE", "حذف نهائياً", "إلغاء")
        AlertDialog.Builder(this)
            .setTitle(storedFile.name)
            .setItems(actions) { _, which ->
                when (which) {
                    0 -> downloadDriveFile(accessToken, folderId, storedFile)
                    1 -> confirmDriveFileDeletion(accessToken, folderId, storedFile)
                }
            }
            .show()
    }

    private fun safeDriveFileName(rawName: String): String {
        val leaf = rawName.substringAfterLast('/').substringAfterLast('\\')
        val cleaned = buildString {
            leaf.forEach { character ->
                if (character.code >= 32 && character !in charArrayOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')) {
                    append(character)
                } else {
                    append('_')
                }
            }
        }.replace("..", "_").trim().trim('.')
        return cleaned.take(150).ifBlank { "drive-file" }
    }

    private fun downloadDriveFile(
        accessToken: String,
        folderId: String,
        storedFile: DriveStoredFile
    ) {
        activityScope.launch {
            try {
                val downloadDirectory = (getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir).canonicalFile
                downloadDirectory.mkdirs()
                val safeName = safeDriveFileName(storedFile.name)
                val destination = File(downloadDirectory, safeName).canonicalFile
                check(destination.parentFile == downloadDirectory) { "اسم الملف غير آمن للتنزيل." }
                driveStorage.downloadFile(accessToken, folderId, storedFile.id, destination)
                Toast.makeText(
                    this@MainActivity,
                    "تم التنزيل إلى: ${destination.absolutePath}",
                    Toast.LENGTH_LONG
                ).show()
            } catch (error: Exception) {
                Toast.makeText(
                    this@MainActivity,
                    "فشل تنزيل الملف: ${error.message ?: "خطأ غير معروف"}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun confirmDriveFileDeletion(
        accessToken: String,
        folderId: String,
        storedFile: DriveStoredFile
    ) {
        AlertDialog.Builder(this)
            .setTitle("حذف ملف من Google Drive")
            .setMessage("سيتم حذف «${storedFile.name}» نهائياً من مجلد NOVA-ONE. لا يمكن استرجاعه من سلة المهملات بعد هذا الحذف.")
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("حذف نهائياً") { _, _ ->
                activityScope.launch {
                    try {
                        driveStorage.deleteFile(accessToken, folderId, storedFile.id)
                        Toast.makeText(this@MainActivity, "تم حذف الملف من Google Drive.", Toast.LENGTH_LONG).show()
                    } catch (error: Exception) {
                        Toast.makeText(
                            this@MainActivity,
                            "فشل حذف الملف: ${error.message ?: "خطأ غير معروف"}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
            .show()
    }

    private fun showGeminiSetupDialog() {
        val keyInput = EditText(this).apply {
            hint = if (geminiCredentials.hasApiKey()) "أدخل مفتاحاً جديداً أو اتركه فارغاً" else "مفتاح Google AI Studio"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
        }
        val builder = AlertDialog.Builder(this)
            .setTitle("ربط Google AI Studio")
            .setMessage("أنشئ مفتاح Gemini API من Google AI Studio وأدخله هنا. سيُحفظ مشفراً باستخدام Android Keystore، ولن يظهر داخل الكود أو سجلات المحادثة. الاستخدام المجاني يخضع لحدود الحساب والنموذج.")
            .setView(keyInput)
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("حفظ المفتاح", null)

        if (geminiCredentials.hasApiKey()) {
            builder.setNeutralButton("حذف المفتاح") { _, _ ->
                geminiCredentials.clearApiKey()
                updateAiControls()
                Toast.makeText(this, "تم حذف مفتاح Google AI Studio من هذا الهاتف.", Toast.LENGTH_LONG).show()
            }
        }

        val dialog = builder.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val key = keyInput.text.toString().trim()
                if (key.length !in 20..256) {
                    keyInput.error = "أدخل مفتاح API صالحاً"
                    return@setOnClickListener
                }
                runCatching { geminiCredentials.saveApiKey(key) }
                    .onSuccess {
                        dialog.dismiss()
                        updateAiControls()
                        Toast.makeText(this, "تم حفظ المفتاح بشكل مشفر. ستُستخدم نماذج Gemini للمهام المناسبة.", Toast.LENGTH_LONG).show()
                    }
                    .onFailure {
                        keyInput.error = "تعذر حفظ المفتاح: ${it.message ?: "خطأ تخزين"}"
                    }
            }
        }
        dialog.show()
    }

    private fun prepareLocalAi() {
        if (localAi.isReady()) return
        if (localAi.isModelInstalled()) {
            activityScope.launch {
                aiButton.isEnabled = false
                try {
                    activateLocalAi()
                } catch (error: Exception) {
                    aiStatus.text = error.message ?: "تعذر تشغيل النموذج."
                    Toast.makeText(this@MainActivity, aiStatus.text, Toast.LENGTH_LONG).show()
                } finally {
                    aiButton.isEnabled = !localAi.isReady()
                }
            }
            return
        }

        showHuggingFaceDownloadDialog()
    }

    private fun showHuggingFaceDownloadDialog() {
        val tokenInput = EditText(this).apply {
            hint = if (huggingFaceCredentials.hasToken()) {
                "اتركه فارغاً لاستعمال الرمز المحفوظ"
            } else {
                "رمز قراءة Hugging Face (hf_...)"
            }
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("تحميل Gemma • وصول المستودع")
            .setMessage(
                "حجم الملف 584 MB. تنزيل هذا النموذج يتطلب قبول شروط ترخيص Gemma على صفحة المصدر واستعمال رمز Hugging Face بصلاحية قراءة فقط. سيُحفظ الرمز مشفراً داخل Android Keystore ويُرسل فقط إلى Hugging Face أثناء تنزيل النموذج. لا ترسل رمزك في المحادثة أو لأي شخص.\n\nالحد الأدنى الموصى به من ناشر النموذج هو 6 GB RAM؛ سيتحقق NOVA من ذاكرة الجهاز قبل التشغيل."
            )
            .setView(tokenInput)
            .setNegativeButton("إلغاء", null)
            .setNeutralButton("صفحة Gemma والشروط") { _, _ ->
                runCatching {
                    startActivity(
                        Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("https://huggingface.co/litert-community/Gemma3-1B-IT")
                        )
                    )
                }.onFailure {
                    Toast.makeText(this, "تعذر فتح صفحة النموذج.", Toast.LENGTH_LONG).show()
                }
            }
            .setPositiveButton("حفظ الرمز والتنزيل", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val entered = tokenInput.text.toString().trim()
                try {
                    if (entered.isNotEmpty()) huggingFaceCredentials.saveToken(entered)
                    if (huggingFaceCredentials.readToken().isNullOrBlank()) {
                        tokenInput.error = "أدخل رمز قراءة صالحاً بعد قبول شروط Gemma."
                        return@setOnClickListener
                    }
                    dialog.dismiss()
                    downloadAndActivateAi()
                } catch (error: Exception) {
                    tokenInput.error = error.message ?: "تعذر حفظ رمز الوصول."
                }
            }
        }
        dialog.show()
    }

    private fun downloadAndActivateAi() {
        aiButton.isEnabled = false
        activityScope.launch {
            try {
                aiStatus.text = "جاري تنزيل النموذج..."
                localAi.downloadModel(huggingFaceCredentials.readToken().orEmpty()) { progress ->
                    runOnUiThread { aiStatus.text = "تحميل النموذج: $progress%" }
                }
                aiStatus.text = "اكتمل التنزيل. جاري تهيئة محرك الذكاء الاصطناعي..."
                activateLocalAi()
            } catch (error: Exception) {
                aiStatus.text = error.message ?: "فشل تنزيل أو تشغيل النموذج."
                Toast.makeText(this@MainActivity, aiStatus.text, Toast.LENGTH_LONG).show()
            } finally {
                aiButton.isEnabled = !localAi.isReady()
                updateAiControls()
            }
        }
    }

    private suspend fun activateLocalAi() {
        val manager = getSystemService(ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(memory)
        val minTotalRam = 6L * 1024L * 1024L * 1024L
        // Gemma/LiteRT may allocate large native buffers during initialization.
        // Refuse startup when free RAM is low instead of risking Android killing the app.
        val minAvailableRam = 1800L * 1024L * 1024L
        val availableMb = memory.availMem / (1024L * 1024L)
        val totalMb = memory.totalMem / (1024L * 1024L)
        check(memory.totalMem >= minTotalRam) {
            "النموذج Gemma 3 1B مضبوط للأجهزة ذات 6 GB RAM على الأقل. Android أبلغ عن ${totalMb} MB فقط؛ لذلك أوقفت تشغيله حتى لا ينهار التطبيق. استعمال نموذج Gemini عبر الإنترنت يبقى متاحاً عند ربط مفتاحك."
        }
        check(memory.availMem >= minAvailableRam) {
            "الذاكرة المتاحة حالياً هي حوالي $availableMb MB، وGemma محتاج تقريباً 1800 MB فارغة على الأقل عند بدء التشغيل. سد التطبيقات الأخرى، أعد تشغيل الهاتف، ثم جرّب مرة أخرى."
        }
        aiStatus.text = "جاري تحميل النموذج فالذاكرة. أول تشغيل يقدر ياخذ شوية الوقت..."
        localAi.initialize()
        aiStatus.text = "Gemma 3 1B مفعّل • الاستدلال محلي وبلا API."
        aiButton.text = "الذكاء الاصطناعي مفعّل"
        aiButton.isEnabled = false
        Toast.makeText(this, "تم تفعيل الذكاء الاصطناعي المحلي.", Toast.LENGTH_LONG).show()
    }

    /**
     * Runs every recognized device action through TaskPlanExecutor. The next action
     * is not started until the previous action has a verified postcondition.
     */
    private suspend fun performLocalActions(actions: List<String>) {
        if (actions.isEmpty()) return

        val plan = DeviceTaskPlanFactory.create(
            planId = "ui_${System.currentTimeMillis()}",
            request = actions.joinToString(" then "),
            actions = actions
        )
        if (plan == null) {
            Toast.makeText(this, "رفضت NOVA الخطة لأنها تحتوي خطوة غير مدعومة أو غير صالحة.", Toast.LENGTH_LONG).show()
            return
        }

        try {
            val needsAccessibility = plan.steps.any { it.action != DeviceAction.LAUNCH_APP }
            if (needsAccessibility && !NovaAccessibilityService.isConnected()) {
                AlertDialog.Builder(this)
                    .setTitle("خدمة التحكم غير مفعّلة")
                    .setMessage("فتح التطبيقات والإعدادات يعمل مباشرة. أما الضغط والكتابة والتمرير وقراءة الشاشة فتحتاج تفعيل NOVA-ONE من إعدادات إمكانية الوصول.")
                    .setNegativeButton("إلغاء", null)
                    .setPositiveButton("فتح الإعدادات") { _, _ ->
                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }
                    .show()
                return
            }
            val result = taskExecutor.execute(plan) { step, state, _ ->
                val stateLabel = when (state) {
                    TaskState.RUNNING -> "جاري"
                    TaskState.SUCCEEDED -> "اكتملت"
                    TaskState.FAILED -> "تعذرت"
                    TaskState.CANCELLED -> "أُلغيت"
                    TaskState.SKIPPED -> "تجاوزت"
                    TaskState.PENDING -> "في الانتظار"
                }
                val stepNumber = plan.steps.indexOfFirst { it.id == step.id } + 1
                agentStatus.text = stateLabel + " • " + stepNumber + "/" + plan.steps.size + " • " + step.title
            }
            val failedStep = result.steps.lastOrNull { it.state != TaskState.SUCCEEDED }
            val message = when (result.state) {
                TaskState.SUCCEEDED -> "تنفذات وتأكدات جميع الخطوات: ${result.steps.size}."
                TaskState.CANCELLED -> "توقف التنفيذ لأن التأكيد لم تتم الموافقة عليه."
                else -> "توقف التنفيذ عند ${failedStep?.stepId ?: "خطوة غير معروفة"}: ${failedStep?.detail ?: "فشل التحقق"}"
            }
            agentStatus.text = message
            val stepTitles = plan.steps.associate { it.id to it.title }
            val executionLog = result.steps.joinToString("\n") { step ->
                val marker = if (step.state == TaskState.SUCCEEDED) "✓" else "•"
                marker + " " + (stepTitles[step.stepId] ?: step.stepId)
            }
            if (executionLog.isNotBlank()) addMessage("سجل تنفيذ NOVA", executionLog)
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val message = "فشل محرك المهام: ${error.message ?: error::class.java.simpleName}"
            agentStatus.text = message
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        }
    }

    private fun addMessage(sender: String, message: String) {
        val isUser = sender == "أنت"
        val bubble = TextView(this).apply {
            text = "$sender\n$message"
            textSize = 14f
            textDirection = View.TEXT_DIRECTION_RTL
            gravity = Gravity.START
            setLineSpacing(dp(2).toFloat(), 1.05f)
            setTextColor(if (isUser) 0xFF102033.toInt() else white)
            setPadding(dp(13), dp(10), dp(13), dp(10))
            background = rounded(if (isUser) 0xFFBDEDE4.toInt() else 0xFF223149.toInt(), 17)
        }
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = if (isUser) Gravity.END else Gravity.START
            addView(bubble, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.88f))
        }
        val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        params.setMargins(0, dp(5), 0, dp(7))
        transcript.addView(line, params)
        if (!restoringHistory) {
            activityScope.launch { ConversationMemory.append(this@MainActivity, sender, message) }
        }
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun confirmClearHistory() {
        AlertDialog.Builder(this)
            .setTitle("مسح المحادثة")
            .setMessage("واش متأكد بغيتي تمسح سجل المحادثات المحفوظ فهاد الهاتف؟")
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("مسح") { _, _ ->
                activityScope.launch {
                    ConversationMemory.clear(this@MainActivity)
                    transcript.removeAllViews()
                    addMessage("NOVA", "تم تفريغ السجل المحلي. نبدأو محادثة جديدة.")
                }
            }
            .show()
    }

    private fun startVoiceRecognition() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-MA")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "هضر مع NOVA")
        }
        try { startActivityForResult(intent, speechRequest) }
        catch (_: Exception) { Toast.makeText(this, "التعرف الصوتي غير متاح على الجهاز.", Toast.LENGTH_LONG).show() }
    }

    @Deprecated("Compatibility callback for speech recognizer")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == driveAuthorizationRequestCode) {
            driveButton.isEnabled = true
            if (resultCode == RESULT_OK) {
                runCatching {
                    Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(data)
                }.onSuccess { authorization ->
                    acceptDriveAuthorization(authorization.accessToken.orEmpty())
                }.onFailure { error ->
                    Toast.makeText(this, "لم تكتمل موافقة Google Drive: ${error.message}", Toast.LENGTH_LONG).show()
                }
            } else {
                Toast.makeText(this, "تم إلغاء ربط Google Drive.", Toast.LENGTH_SHORT).show()
            }
            return
        }
        if (requestCode == speechRequest && resultCode == RESULT_OK) {
            val spoken = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) { input.setText(spoken); sendMessage() }
        }
    }

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
        if (ttsReady) {
            val result = tts?.setLanguage(Locale("ar"))
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                ttsReady = false
            }
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    runOnUiThread {
                        avatarView?.setSpeaking(true)
                        avatarView?.setAttention(true)
                    }
                }
                override fun onDone(utteranceId: String?) {
                    runOnUiThread {
                        avatarView?.setSpeaking(false)
                        avatarView?.setAttention(false)
                    }
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    runOnUiThread {
                        avatarView?.setSpeaking(false)
                        avatarView?.setAttention(false)
                    }
                }
            })
        }
    }

    private fun speak(text: String) {
        if (!ttsReady) return
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "nova_reply")
    }

    override fun onResume() {
        super.onResume()
        avatarView?.onResume()
    }

    override fun onPause() {
        avatarView?.onPause()
        super.onPause()
    }

    private fun rounded(color: Int, radius: Int): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        if (::aiButton.isInitialized) localAi.close()
        activityScope.cancel()
        super.onDestroy()
    }
}
