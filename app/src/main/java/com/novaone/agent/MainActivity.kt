package com.novaone.agent

import android.app.Activity
import android.Manifest
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private lateinit var transcript: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var agentStatus: TextView
    private lateinit var agentStrip: LinearLayout
    private lateinit var aiStatus: TextView
    private lateinit var aiButton: Button
    private lateinit var screenCaptureStatus: TextView
    private val localAi by lazy { LocalLlmRuntime(applicationContext) }
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var continuousListening = false
    private var speechRecognizer: SpeechRecognizer? = null
    private var micButton: Button? = null
    private var liveButton: Button? = null
    private var liveSessionActive = false
    private var pendingLiveStart = false
    private val speechPermissionRequest = 4103
    private val speechHandler = Handler(Looper.getMainLooper())
    private val speechRequest = 4102
    private var restoringHistory = false
    private var selectedAgent = AgentId.AUTO
    private var activeDeviceTaskRunner: AndroidDeviceTaskRunner? = null
    private val activityScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val liveVoiceReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != OpenSkyLiveVoiceService.ACTION_EVENT) return
            val kind = intent.getStringExtra(OpenSkyLiveVoiceService.EXTRA_KIND).orEmpty()
            val text = intent.getStringExtra(OpenSkyLiveVoiceService.EXTRA_TEXT).orEmpty()
            when (kind) {
                "ready" -> {
                    liveSessionActive = true
                    liveButton?.text = "■ LIVE"
                    if (::agentStatus.isInitialized) agentStatus.text = "NOVA VOICE • بث PCM مباشر"
                }
                "status" -> if (::agentStatus.isInitialized) agentStatus.text = text
                "transcript" -> if (text.isNotBlank()) addMessage("أنت • LIVE", text)
                "assistant" -> if (text.isNotBlank()) {
                    addMessage("NOVA • LIVE", text)
                    speak(text)
                }
                "error" -> {
                    liveSessionActive = false
                    liveButton?.text = "LIVE"
                    if (::agentStatus.isInitialized) agentStatus.text = "NOVA VOICE • توقف"
                    Toast.makeText(this@MainActivity, text, Toast.LENGTH_LONG).show()
                }
                "stopped" -> {
                    liveSessionActive = false
                    liveButton?.text = "LIVE"
                    if (::agentStatus.isInitialized) agentStatus.text = text
                }
            }
        }
    }

    private val navy = 0xFF101827.toInt()
    private val panel = 0xFF182438.toInt()
    private val accent = 0xFF65D6C4.toInt()
    private val muted = 0xFF9BAAC0.toInt()
    private val white = 0xFFF4F7FB.toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        buildInterface()
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(liveVoiceReceiver, IntentFilter(OpenSkyLiveVoiceService.ACTION_EVENT), Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(liveVoiceReceiver, IntentFilter(OpenSkyLiveVoiceService.ACTION_EVENT))
        }
        updateAiControls()
        activityScope.launch {
            val saved = ConversationMemory.load(this@MainActivity)
            if (saved.isEmpty()) {
                addMessage("NOVA", "مرحبا بك فـ NOVA-ONE. اختار وكيلاً أو خلّي Auto يوجّه رسالتك. تقدر تحمل وتفعّل نموذج الرؤية واللغة المحلي من البطاقة اللي فوق.")
            } else {
                restoringHistory = true
                saved.forEach { entry -> addMessage(entry.speaker, entry.message) }
                restoringHistory = false
            }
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
        statusCard.addView(TextView(this).apply {
            text = "●  المحرك المحلي نشيط"
            textSize = 14f
            setTextColor(accent)
            typeface = Typeface.DEFAULT_BOLD
        })
        statusCard.addView(TextView(this).apply {
            text = "نموذج الرؤية واللغة كيتشغل محلياً بعد التحميل • بلا API سحابية"
            textSize = 11f
            setTextColor(muted)
        })
        aiStatus = TextView(this).apply {
            text = "نموذج الرؤية متعدد الوسائط غير مثبت • حوالي 820 MB"
            textSize = 11f
            setTextColor(muted)
            setPadding(0, dp(7), 0, dp(3))
        }
        aiButton = Button(this).apply {
            text = "تحميل نموذج الرؤية والذكاء الاصطناعي (820 MB)"
            textSize = 12f
            setTextColor(navy)
            typeface = Typeface.DEFAULT_BOLD
            background = rounded(accent, 14)
            setOnClickListener { prepareLocalAi() }
        }
        statusCard.addView(aiStatus)
        statusCard.addView(aiButton)

        screenCaptureStatus = TextView(this).apply {
            text = "مشاركة الشاشة متوقفة. أي التقاط يتطلب موافقة Android."
            textSize = 11f
            setTextColor(muted)
            setPadding(0, dp(9), 0, dp(4))
        }
        val screenControls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val shareScreen = Button(this).apply {
            text = "السماح بمشاركة الشاشة"
            textSize = 11f
            setTextColor(navy)
            background = rounded(accent, 12)
            setOnClickListener { AndroidScreenCapture.requestPermission(this@MainActivity) }
        }
        val stopScreen = Button(this).apply {
            text = "إيقاف"
            textSize = 11f
            setTextColor(white)
            background = rounded(0xFF29384D.toInt(), 12)
            setOnClickListener {
                AndroidScreenCapture.stop(this@MainActivity)
                screenCaptureStatus.text = "مشاركة الشاشة متوقفة."
            }
        }
        val captureScreen = Button(this).apply {
            text = "لقطة الآن"
            textSize = 11f
            setTextColor(white)
            background = rounded(0xFF29384D.toInt(), 12)
            setOnClickListener {
                screenCaptureStatus.text = "جاري التقاط الشاشة..."
                activityScope.launch {
                    val image = withContext(Dispatchers.IO) {
                        AndroidScreenCapture.captureLatest(this@MainActivity)
                    }
                    screenCaptureStatus.text = if (image != null) {
                        "تم حفظ لقطة محلية: ${image.name}"
                    } else {
                        "ما كايناش جلسة مشاركة شاشة نشطة أو تعذر التقاط الإطار."
                    }
                }
            }
        }
        screenControls.addView(shareScreen, LinearLayout.LayoutParams(0, dp(44), 1f))
        screenControls.addView(captureScreen, LinearLayout.LayoutParams(0, dp(44), 0.72f).apply { marginStart = dp(5) })
        screenControls.addView(stopScreen, LinearLayout.LayoutParams(0, dp(44), 0.48f).apply { marginStart = dp(5) })
        statusCard.addView(screenCaptureStatus)
        statusCard.addView(screenControls)
        val accessibilityButton = Button(this).apply {
            text = "إعداد صلاحية التحكم في الشاشة"
            textSize = 11f
            setTextColor(white)
            background = rounded(0xFF29384D.toInt(), 12)
            setOnClickListener { AndroidDeviceBridge.openAccessibilitySettings(this@MainActivity) }
        }
        statusCard.addView(accessibilityButton)
        val savedWorkflowsButton = Button(this).apply {
            text = "سير العمل المحفوظ"
            textSize = 11f
            setTextColor(white)
            background = rounded(0xFF29384D.toInt(), 12)
            setOnClickListener { showSavedWorkflows() }
        }
        statusCard.addView(savedWorkflowsButton)
        val providerButton = Button(this).apply {
            text = "إعداد مزوّدي الذكاء الاصطناعي"
            textSize = 11f
            setTextColor(white)
            background = rounded(0xFF29384D.toInt(), 12)
            setOnClickListener { showProviderSettings() }
        }
        statusCard.addView(providerButton)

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
        micButton = Button(this).apply {
            text = "🎙"
            textSize = 17f
            setTextColor(white)
            background = rounded(0xFF29384D.toInt(), 14)
            contentDescription = "بدء أو إيقاف الاستماع المستمر"
            setOnClickListener { toggleContinuousVoice() }
        }
        liveButton = Button(this).apply {
            text = "LIVE"
            textSize = 11f
            setTextColor(white)
            background = rounded(0xFF315B76.toInt(), 14)
            contentDescription = "بدء أو إيقاف بث صوت PCM مباشر عبر WebSocket"
            setOnClickListener { toggleLiveVoice() }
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
        composer.addView(micButton, LinearLayout.LayoutParams(dp(44), dp(48)).apply { marginStart = dp(5) })
        composer.addView(liveButton, LinearLayout.LayoutParams(dp(58), dp(48)).apply { marginStart = dp(5) })
        composer.addView(send, LinearLayout.LayoutParams(dp(64), dp(48)).apply { marginStart = dp(5) })
        composerCard.addView(composer)
        composerCard.addView(TextView(this).apply {
            text = "المحادثات كتتحفظ محلياً على الهاتف."
            textSize = 10f
            setTextColor(muted)
            setPadding(dp(5), dp(5), 0, 0)
        })

        root.addView(top)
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

        val devicePlan = AndroidTaskPlanner.parse(this, message)
        if (devicePlan != null) {
            confirmDeviceTask(devicePlan, message, localAi.isReady())
            return
        }

        val openRequest = AndroidCommandRouter.parseOpenApp(message)
        if (openRequest != null) {
            handleOpenAppRequest(openRequest.appName)
            return
        }

        if (AiDeviceTaskPlanner.isLikelyDeviceTask(message)) {
            if (!localAi.isReady()) {
                addMessage("NOVA", "هاد الطلب محتاج النموذج المحلي باش يحوّل كلامك لخطة واضحة. فعّل InternVL أولاً، ومن بعد عاود الأمر. الأوامر المباشرة المعروفة ما زالت كتخدم بلا نموذج.")
            } else {
                agentStatus.text = "NOVA DEVICE AI • كيبني خطة محلية..."
                activityScope.launch {
                    val plan = runCatching {
                        AiDeviceTaskPlanner.parse(this@MainActivity, localAi.proposeDevicePlan(message))
                    }.getOrElse { error ->
                        addMessage("NOVA", "ما قدرتش نبني خطة آمنة: ${error.message ?: "خطأ غير معروف"}. ما تنفذ حتى إجراء.")
                        null
                    }
                    if (plan != null) confirmDeviceTask(plan, message, true)
                    else addMessage("NOVA", "النموذج ما أنتجش خطة صالحة أو الهدف ما تطابقش تطبيقاً مثبتاً بشكل وحيد. ما تنفذ حتى إجراء.")
                    agentStatus.text = "NOVA DEVICE • جاهز"
                }
            }
            return
        }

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

        activityScope.launch {
            val providerSettings = AiProviderConfigStore.load(this@MainActivity)
            val useProvider = !isLocalUtility && reply.action == null &&
                reply.agent != AgentId.DEVICE && providerSettings.provider != AiProvider.ON_DEVICE
            val useModel = !isLocalUtility && reply.action == null &&
                reply.agent != AgentId.DEVICE && localAi.isReady() && !useProvider
            agentStatus.text = when {
                useProvider -> "NOVA AI • كيتصل بالمزوّد المختار..."
                useModel -> "NOVA AI • كيعالج الطلب محلياً..."
                else -> "${reply.agent.title} • ${reply.agent.subtitle}"
            }
            val answer = when {
                useProvider -> runCatching { AiProviderClient.reply(this@MainActivity, message) }
                    .getOrElse { "فشل المزوّد المختار: ${it.message ?: "خطأ غير معروف"}. ما وقع حتى تحويل صامت لمزوّد آخر." }
                useModel -> runCatching { localAi.reply(message, reply.agent) }
                    .getOrElse { "وقع خطأ أثناء تشغيل النموذج المحلي: ${it.message ?: "خطأ غير معروف"}" }
                else -> reply.text
            }
            addMessage(reply.agent.title, answer)
            performLocalAction(reply.action)
            speak(answer)
        }
    }


    private fun showProviderSettings() {
        val current = AiProviderConfigStore.load(this)
        val providers = AiProvider.selectableProviders()
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(4))
        }
        val providerPicker = Spinner(this)
        providerPicker.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            providers.map { it.label }
        )
        val initialProvider = current.provider.takeIf { it in providers } ?: AiProvider.ON_DEVICE
        providerPicker.setSelection(providers.indexOf(initialProvider).coerceAtLeast(0))
        val baseUrl = EditText(this).apply {
            hint = "عنوان الخدمة / Base URL"
            setSingleLine(true)
            setText(current.baseUrl)
        }
        val model = EditText(this).apply {
            hint = "اسم النموذج"
            setSingleLine(true)
            setText(current.model)
        }
        val apiKey = EditText(this).apply {
            hint = "API Key • كيتخزن مشفراً"
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText("")
        }
        val credentialInfo = TextView(this).apply {
            textSize = 11f
            setTextColor(muted)
            setPadding(0, dp(3), 0, dp(4))
        }
        fun loadProviderFields(selected: AiProvider) {
            val saved = AiProviderConfigStore.load(this, selected)
            baseUrl.setText(saved.baseUrl)
            model.setText(saved.model)
            apiKey.setText("")
            apiKey.visibility = if (selected.needsKey || selected == AiProvider.CUSTOM) View.VISIBLE else View.GONE
            credentialInfo.text = when {
                selected.needsKey && selected.keyEnvironment.isNotBlank() && saved.apiKey.isNotBlank() ->
                    "OpenSky: ${selected.keyEnvironment} • المفتاح ديال هاد المزوّد محفوظ ومشفّر. خلّي الحقل فارغ باش تحتافظ به."
                selected.needsKey && selected.keyEnvironment.isNotBlank() ->
                    "OpenSky: ${selected.keyEnvironment} • دخل المفتاح الحقيقي من حسابك. الاسم أعلاه غير اسم متغير، ماشي قيمة المفتاح."
                selected == AiProvider.CUSTOM ->
                    "OpenSky: OPENSKY_CUSTOM_BASE_URL + OPENSKY_CUSTOM_API_KEY"
                else -> "هاد الاتصال المحلي ما كيحتاجش API Key."
            }
        }
        loadProviderFields(initialProvider)
        providerPicker.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                loadProviderFields(providers[position])
            }
        }
        panel.addView(TextView(this).apply { text = "المزوّد"; setTextColor(white) })
        panel.addView(providerPicker)
        panel.addView(baseUrl)
        panel.addView(model)
        val discoverModels = Button(this).apply {
            text = "اكتشاف النماذج المتاحة فعلياً"
            setOnClickListener {
                val selected = providers[providerPicker.selectedItemPosition]
                val savedKey = AiProviderConfigStore.load(this@MainActivity, selected).apiKey
                val candidate = AiProviderSettings(
                    selected,
                    baseUrl.text.toString(),
                    model.text.toString(),
                    apiKey.text.toString().ifBlank { savedKey }
                )
                isEnabled = false
                activityScope.launch {
                    val result = runCatching { AiProviderClient.discoverModels(this@MainActivity, candidate) }
                    isEnabled = true
                    result.onSuccess { models ->
                        if (models.isEmpty()) {
                            Toast.makeText(this@MainActivity, "ما رجعش المزوّد أي نموذج متاح.", Toast.LENGTH_LONG).show()
                        } else {
                            AlertDialog.Builder(this@MainActivity)
                                .setTitle("نماذج " + selected.label)
                                .setItems(models.toTypedArray()) { _, index -> model.setText(models[index]) }
                                .setNegativeButton("إلغاء", null)
                                .show()
                        }
                    }.onFailure {
                        Toast.makeText(this@MainActivity, it.message ?: "تعذر اكتشاف النماذج.", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
        panel.addView(discoverModels)
        panel.addView(apiKey)
        panel.addView(credentialInfo)
        panel.addView(TextView(this).apply {
            text = "كتالوج OpenSky: OpenAI Responses/Realtime، Google OpenAI-compatible وGemini Live/Chat، OpenRouter Chat/Realtime، DeepSeek، Vercel، TrustedRouter، Ollama، MonstarX Studio، MiniCPM والخادم المخصص. كل مزوّد عنده نموذج وعنوان مستقل ومفتاحه كيظل محفوظ. ChatGPT/Codex يحتاج OAuth خاص، ماشي API Key، ومازال ما تنقلش."
            textSize = 11f
            setTextColor(muted)
            setPadding(0, dp(8), 0, 0)
        })
        AlertDialog.Builder(this)
            .setTitle("اتصالات الذكاء الاصطناعي")
            .setView(panel)
            .setNegativeButton("إلغاء", null)
            .setNeutralButton("رجوع للمحلي") { _, _ ->
                AiProviderConfigStore.save(this, AiProviderSettings())
                addMessage("NOVA • المزوّد", "تم اختيار النموذج المحلي كافتراضي.")
            }
            .setPositiveButton("حفظ الإعدادات") { _, _ ->
                val selected = providers[providerPicker.selectedItemPosition]
                val settings = AiProviderSettings(
                    selected,
                    baseUrl.text.toString(),
                    model.text.toString(),
                    apiKey.text.toString()
                )
                runCatching { AiProviderConfigStore.save(this, settings) }
                    .onSuccess {
                        addMessage("NOVA • المزوّد", "تم حفظ ${selected.label}. مفاتيح الوصول محفوظة مشفرة داخل Android Keystore.")
                    }
                    .onFailure {
                        Toast.makeText(this, it.message ?: "إعداد غير صالح.", Toast.LENGTH_LONG).show()
                    }
            }
            .show()
    }

    private fun updateAiControls() {
        if (localAi.isReady()) {
            aiStatus.text = "النموذج محمّل ويعمل محلياً."
            aiButton.text = "الذكاء الاصطناعي مفعّل"
            aiButton.isEnabled = false
        } else if (localAi.isModelInstalled()) {
            aiStatus.text = "النموذج موجود على الهاتف. اضغط لتشغيله."
            aiButton.text = "تشغيل نموذج الرؤية والذكاء الاصطناعي"
        } else {
            aiStatus.text = "نموذج الرؤية متعدد الوسائط غير مثبت • حوالي 820 MB"
            aiButton.text = "تحميل نموذج الرؤية والذكاء الاصطناعي (820 MB)"
        }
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

        AlertDialog.Builder(this)
            .setTitle("تحميل نموذج الرؤية والذكاء الاصطناعي")
            .setMessage("حجم النموذج حوالي 820 MB. هذا نموذج رؤية ولغة متعدد الوسائط InternVL 3.5 1B يفحص الصور ولقطات الشاشة محلياً دون رفعها. غادي يتحمل مرة واحدة ويتخزن فالهاتف. استعمل Wi-Fi وتأكد من توفر مساحة وذاكرة كافية. الترخيص Apache 2.0.")
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("تحميل") { _, _ -> downloadAndActivateAi() }
            .show()
    }

    private fun downloadAndActivateAi() {
        aiButton.isEnabled = false
        activityScope.launch {
            try {
                aiStatus.text = "جاري تنزيل النموذج..."
                localAi.downloadModel { progress ->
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
        val minTotalRam = 3L * 1024L * 1024L * 1024L
        val minAvailableRam = 1800L * 1024L * 1024L
        val availableMb = memory.availMem / (1024L * 1024L)
        check(memory.totalMem >= minTotalRam) {
            "الذاكرة الإجمالية للهاتف أقل من الحد المحافظ لتشغيل InternVL 3.5 1B. النموذج باقي مخزّن، ولكن التشغيل توقف لحماية التطبيق."
        }
        check(memory.availMem >= minAvailableRam) {
            "الذاكرة المتاحة حالياً هي حوالي $availableMb MB، ونموذج الرؤية محتاج تقريباً 1800 MB فارغة على الأقل عند بدء التشغيل. سد التطبيقات الأخرى، أعد تشغيل الهاتف، ثم جرّب مرة أخرى."
        }
        aiStatus.text = "جاري تحميل النموذج فالذاكرة. أول تشغيل يقدر ياخذ شوية الوقت..."
        localAi.initialize()
        aiStatus.text = "InternVL 3.5 1B مفعّل • الاستدلال محلي وبلا API."
        aiButton.text = "الذكاء الاصطناعي مفعّل"
        aiButton.isEnabled = false
        Toast.makeText(this, "تم تفعيل الذكاء الاصطناعي المحلي.", Toast.LENGTH_LONG).show()
    }

    private fun confirmDeviceTask(plan: DeviceTaskPlan, userGoal: String, dynamic: Boolean) {
        val summary = plan.steps.mapIndexed { index, step ->
            "${index + 1}. ${AndroidTaskPlanner.describe(step)}"
        }.joinToString("\n")
        val executionMode = if (dynamic) {
            "\n\nبعد الخطوة الأولى، غادي يفحص الوكيل الشاشة ويعيد اختيار الخطوة التالية بعد كل نتيجة (حتى 12 خطوة)."
        } else {
            "\n\nسيتم تنفيذ الخطة المعروضة كما هي؛ فعّل النموذج المحلي لتشغيل إعادة التخطيط الديناميكية."
        }
        AlertDialog.Builder(this)
            .setTitle("مراجعة خطة التنفيذ")
            .setMessage("$summary$executionMode\n\nتقدر توقف التنفيذ أثناء العمل.")
            .setNegativeButton("إلغاء", null)
            .setNeutralButton("حفظ كسير عمل") { _, _ ->
                promptSaveWorkflow(plan, userGoal)
            }
            .setPositiveButton("تأكيد وتنفيذ") { _, _ ->
                executeDeviceTask(plan, userGoal, dynamic)
            }
            .show()
    }

    private fun promptSaveWorkflow(plan: DeviceTaskPlan, userGoal: String) {
        val nameInput = EditText(this).apply {
            setSingleLine(true)
            setText(plan.title)
            hint = "اسم سير العمل"
        }
        AlertDialog.Builder(this)
            .setTitle("حفظ سير العمل على الهاتف")
            .setMessage("الخطوات والنصوص التي كتبتها داخل الخطة غادي تتحفظ محلياً على هذا الهاتف فقط.")
            .setView(nameInput)
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("حفظ") { _, _ ->
                val name = nameInput.text.toString()
                activityScope.launch {
                    val saved = runCatching { SavedWorkflowStore.save(this@MainActivity, name, userGoal, plan) }
                        .getOrElse { error ->
                            Toast.makeText(this@MainActivity, error.message ?: "تعذر حفظ سير العمل.", Toast.LENGTH_LONG).show()
                            return@launch
                        }
                    addMessage("NOVA • سير العمل", "تحفظ «${saved.name}» محلياً. تقدر تلقاه من زر سير العمل المحفوظ.")
                    Toast.makeText(this@MainActivity, "تم حفظ سير العمل.", Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    private fun showSavedWorkflows() {
        activityScope.launch {
            val workflows = runCatching { SavedWorkflowStore.load(this@MainActivity) }.getOrElse {
                Toast.makeText(this@MainActivity, "تعذر قراءة سير العمل المحفوظ.", Toast.LENGTH_LONG).show()
                return@launch
            }
            if (workflows.isEmpty()) {
                Toast.makeText(this@MainActivity, "مازال ما حفظتي حتى سير عمل.", Toast.LENGTH_SHORT).show()
                return@launch
            }
            AlertDialog.Builder(this@MainActivity)
                .setTitle("سير العمل المحفوظ")
                .setItems(workflows.map { "${it.name} • ${it.plan.steps.size} خطوات" }.toTypedArray()) { _, index ->
                    val selected = workflows[index]
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle(selected.name)
                        .setItems(arrayOf("مراجعة وإعادة التشغيل", "حذف")) { _, action ->
                            if (action == 0) {
                                confirmDeviceTask(selected.plan, selected.userGoal, localAi.isReady())
                            } else {
                                AlertDialog.Builder(this@MainActivity)
                                    .setTitle("حذف سير العمل")
                                    .setMessage("واش متأكد بغيتي تحذف «${selected.name}» من الهاتف؟")
                                    .setNegativeButton("إلغاء", null)
                                    .setPositiveButton("حذف") { _, _ ->
                                        activityScope.launch {
                                            val removed = SavedWorkflowStore.delete(this@MainActivity, selected.id)
                                            Toast.makeText(this@MainActivity, if (removed) "تم الحذف." else "سير العمل ما بقاش موجود.", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                    .show()
                            }
                        }
                        .setNegativeButton("إغلاق", null)
                        .show()
                }
                .setNegativeButton("إغلاق", null)
                .show()
        }
    }
    private fun executeDeviceTask(plan: DeviceTaskPlan, userGoal: String, dynamic: Boolean) {
        if (activeDeviceTaskRunner != null) {
            Toast.makeText(this, "كاينة مهمة أخرى قيد التنفيذ.", Toast.LENGTH_SHORT).show()
            return
        }
        val runner = AndroidDeviceTaskRunner(this)
        activeDeviceTaskRunner = runner
        val progress = AlertDialog.Builder(this)
            .setTitle(if (dynamic) "وكيل Android الديناميكي" else "تنفيذ المهمة")
            .setMessage("جاري تنفيذ الخطوات...")
            .setNegativeButton("إيقاف التنفيذ", null)
            .create()
        progress.setCancelable(false)
        progress.show()
        progress.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
            runner.cancel()
            progress.setMessage("جاري إيقاف المهمة بعد التحقق من الخطوة الحالية...")
            progress.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = false
        }
        activityScope.launch {
            try {
                val result = if (dynamic && localAi.isReady()) {
                    runner.executeDynamic(plan, userGoal, localAi) { update ->
                        progress.setMessage(update)
                    }
                } else {
                    runner.execute(plan)
                }
                progress.dismiss()
                val detail = if (dynamic) {
                    "${result.message}\nعدد الإجراءات المنفذة: ${result.completed}."
                } else {
                    "${result.message}\nاكتملت ${result.completed} من ${result.total} خطوات."
                }
                addMessage("NOVA • تنفيذ الجهاز", detail)
            } catch (error: Exception) {
                progress.dismiss()
                addMessage("NOVA • تنفيذ الجهاز", "توقف التنفيذ بسبب خطأ: ${error.message ?: "غير معروف"}")
            } finally {
                activeDeviceTaskRunner = null
            }
        }
    }

    private fun handleOpenAppRequest(appName: String) {
        val matches = InstalledAppCatalog.find(this, appName)
        when (matches.size) {
            0 -> addMessage("NOVA", "ما لقيتش تطبيق مثبت بالاسم «$appName». تأكد من الاسم أو ثبّت التطبيق أولاً.")
            1 -> confirmAppLaunch(matches.single())
            else -> AlertDialog.Builder(this)
                .setTitle("اختار التطبيق الصحيح")
                .setItems(matches.map { it.label }.toTypedArray()) { _, index ->
                    confirmAppLaunch(matches[index])
                }
                .setNegativeButton("إلغاء", null)
                .show()
        }
    }

    private fun confirmAppLaunch(app: InstalledApp) {
        AlertDialog.Builder(this)
            .setTitle("تأكيد فتح التطبيق")
            .setMessage("غادي نفتح «${app.label}» دابا. واش موافق؟")
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("فتح التطبيق") { _, _ ->
                val started = AndroidDeviceBridge.openApp(this, app.packageName)
                addMessage(
                    "NOVA",
                    if (started) "أرسلت أمر فتح ${app.label} إلى Android."
                    else "Android ما قدرش يفتح ${app.label}."
                )
            }
            .show()
    }

    private fun performLocalAction(action: String?) {
        val intent = when (action) {
            "wifi" -> Intent(Settings.ACTION_WIFI_SETTINGS)
            "bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            "settings" -> Intent(Settings.ACTION_SETTINGS)
            "camera" -> Intent("android.media.action.IMAGE_CAPTURE")
            else -> return
        }
        try { startActivity(intent) }
        catch (_: Exception) { Toast.makeText(this, "ماقدرتش نفتح هاد التطبيق فالهاتف.", Toast.LENGTH_SHORT).show() }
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


    private fun toggleLiveVoice() {
        if (liveSessionActive) {
            OpenSkyLiveVoiceService.stop(this)
            liveSessionActive = false
            liveButton?.text = "LIVE"
            return
        }
        val selected = AiProviderConfigStore.load(this)
        if (!selected.provider.isLive) {
            Toast.makeText(this, "اختَر OpenAI Realtime أو Gemini Live أو OpenRouter Realtime من إعدادات المزوّد أولاً.", Toast.LENGTH_LONG).show()
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pendingLiveStart = true
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), speechPermissionRequest)
            return
        }
        confirmLiveVoiceStart(selected.provider.label)
    }

    private fun confirmLiveVoiceStart(providerLabel: String) {
        AlertDialog.Builder(this)
            .setTitle("بدء بث PCM مباشر")
            .setMessage(
                if (AiProviderConfigStore.load(this).provider == AiProvider.MINICPM)
                    "سيتم إرسال صوت PCM16 وصور الشاشة إلى خادم MiniCPM المحلي المحدد. إذا كان الخادم على 127.0.0.1 فالمعالجة داخل الهاتف؛ أما عنوان الشبكة المحلية فينقل البيانات داخل تلك الشبكة. خاصك تفعّل مشاركة الشاشة بإذن Android قبل التشغيل. سيظهر إشعار دائم بزر إيقاف البث."
                else
                    "سيتم فتح WebSocket مع " + providerLabel + " وإرسال صوت الميكروفون مباشرةً بصيغة PCM16 في كتل 20ms، مع استقبال صوت المساعد. الصوت يغادر الهاتف إلى المزوّد الخارجي. هذه القناة لا ترسل صور الشاشة ولا تتحكم بالتطبيقات. سيظهر إشعار دائم بزر إيقاف البث."
            )
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("بدء البث") { _, _ ->
                liveSessionActive = true
                liveButton?.text = "■ LIVE"
                runCatching { OpenSkyLiveVoiceService.start(this) }.onFailure {
                    liveSessionActive = false
                    liveButton?.text = "LIVE"
                    Toast.makeText(this, it.message ?: "تعذر تشغيل البث.", Toast.LENGTH_LONG).show()
                }
            }
            .show()
    }

    private fun toggleContinuousVoice() {
        if (continuousListening) {
            stopContinuousVoice()
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), speechPermissionRequest)
            return
        }
        AlertDialog.Builder(this)
            .setTitle("تشغيل الاستماع المستمر")
            .setMessage("غادي يبقى الميكروفون خدام ما دام هاد الوضع مفعّل والتطبيق مفتوح. التعرف كيعتمد على خدمة Android وقد تعالج الصوت خارج الهاتف حسب إعداداتها. تقدر توقفه من نفس الزر.")
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("تشغيل") { _, _ ->
                continuousListening = true
                micButton?.text = "■"
                startContinuousRecognition()
            }
            .show()
    }

    private fun startContinuousRecognition() {
        if (!continuousListening) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            stopContinuousVoice()
            Toast.makeText(this, "خدمة التعرف الصوتي غير متاحة.", Toast.LENGTH_LONG).show()
            return
        }
        if (speechRecognizer == null) {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).also { recognizer ->
                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        agentStatus.text = "NOVA VOICE • كيسمع دابا"
                    }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onError(error: Int) {
                        if (!continuousListening) return
                        if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                            stopContinuousVoice()
                            Toast.makeText(this@MainActivity, "خاص إذن الميكروفون.", Toast.LENGTH_LONG).show()
                        } else {
                            speechHandler.postDelayed({ startContinuousRecognition() }, 900)
                        }
                    }
                    override fun onResults(results: Bundle?) {
                        val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        if (!spoken.isNullOrBlank()) {
                            input.setText(spoken)
                            sendMessage()
                        }
                        if (continuousListening) speechHandler.postDelayed({ startContinuousRecognition() }, 350)
                    }
                    override fun onPartialResults(partialResults: Bundle?) {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
            }
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-MA")
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        runCatching { speechRecognizer?.startListening(intent) }.onFailure {
            speechHandler.postDelayed({ startContinuousRecognition() }, 1200)
        }
    }

    private fun stopContinuousVoice() {
        continuousListening = false
        speechHandler.removeCallbacksAndMessages(null)
        runCatching { speechRecognizer?.stopListening() }
        runCatching { speechRecognizer?.cancel() }
        runCatching { speechRecognizer?.destroy() }
        speechRecognizer = null
        micButton?.text = "🎙"
        if (::agentStatus.isInitialized) agentStatus.text = "NOVA • الاستماع متوقف"
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == speechPermissionRequest &&
            grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            if (pendingLiveStart) {
                pendingLiveStart = false
                val provider = AiProviderConfigStore.load(this).provider
                if (provider.isLive) confirmLiveVoiceStart(provider.label)
                else Toast.makeText(this, "اختَر مزوّداً يدعم Realtime أولاً.", Toast.LENGTH_LONG).show()
            } else {
                continuousListening = true
                micButton?.text = "■"
                startContinuousRecognition()
            }
        } else if (requestCode == speechPermissionRequest) {
            pendingLiveStart = false
        }
    }

    private fun startVoiceRecognition() {
        AlertDialog.Builder(this)
            .setTitle("قبل تشغيل الميكروفون")
            .setMessage("التعرف الصوتي كيعتمد على خدمة النظام المختارة. ممكن تعالج الصوت خارج الهاتف حسب الخدمة وإعداداتها. NOVA ما كتسجلش الصوت من تلقاء نفسها. واش بغيتي تفتح التعرف الصوتي دابا؟")
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("متابعة") { _, _ ->
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-MA")
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    putExtra(RecognizerIntent.EXTRA_PROMPT, "هضر مع NOVA")
                }
                try { startActivityForResult(intent, speechRequest) }
                catch (_: Exception) { Toast.makeText(this, "التعرف الصوتي غير متاح على الجهاز.", Toast.LENGTH_LONG).show() }
            }
            .show()
    }

    @Deprecated("Compatibility callback for speech recognizer")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == AndroidScreenCapture.REQUEST_CODE) {
            if (resultCode == RESULT_OK && data != null) {
                AndroidScreenCapture.startFromConsent(this, resultCode, data)
                screenCaptureStatus.text = "مشاركة الشاشة نشطة بإذن Android. البيانات لا تُرسل تلقائياً."
                android.os.Handler(mainLooper).postDelayed({
                    activityScope.launch {
                        val file = withContext(Dispatchers.IO) {
                            AndroidScreenCapture.captureLatest(this@MainActivity)
                        }
                        if (file != null) addMessage("NOVA", "تم التقاط إطار شاشة وحفظه محلياً داخل مساحة التطبيق.")
                        else screenCaptureStatus.text = "الجلسة بدأت، لكن التقاط الإطار الأول لم ينجح. جرّب لقطة الآن."
                    }
                }, 1200)
            } else {
                screenCaptureStatus.text = "رفضت إذن مشاركة الشاشة. لم يتم التقاط أي صورة."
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
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) ttsReady = false
        }
    }

    private fun speak(text: String) {
        if (ttsReady) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "nova_reply")
    }

    private fun rounded(color: Int, radius: Int): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        activeDeviceTaskRunner?.cancel()
        stopContinuousVoice()
        OpenSkyLiveVoiceService.stop(this)
        runCatching { unregisterReceiver(liveVoiceReceiver) }
        tts?.stop()
        tts?.shutdown()
        if (::aiButton.isInitialized) localAi.close()
        activityScope.cancel()
        super.onDestroy()
    }
}
