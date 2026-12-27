package com.novaone.agent

import android.app.Activity
import android.app.ActivityManager
import android.Manifest
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.Context
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import android.speech.RecognizerIntent
import android.speech.tts.UtteranceProgressListener
import androidx.core.content.ContextCompat
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.provider.OpenableColumns
import java.io.File
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import com.novaone.agent.device.accessibility.AccessibilityController
import com.novaone.agent.executor.ActionStatus
import com.novaone.agent.executor.DefaultActionExecutor
import com.novaone.agent.executor.NovaCommand
import com.novaone.agent.executor.NovaAction
import com.novaone.agent.autonomy.ActivityToolConsentGate
import com.novaone.agent.autonomy.AndroidToolPack
import com.novaone.agent.autonomy.AutonomousAgentRuntime
import com.novaone.agent.autonomy.GeminiToolCallingModel
import com.novaone.agent.autonomy.SharedPreferencesCheckpointStore
import com.novaone.agent.autonomy.ToolRegistry
import com.novaone.agent.autonomy.WorkspaceToolPack

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private lateinit var videoSearchPanel: VideoSearchPanel
    private lateinit var transcript: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var agentStatus: TextView
    private lateinit var agentStrip: LinearLayout
    private lateinit var aiStatus: TextView
    private lateinit var aiButton: Button
    private lateinit var cloudStatus: TextView
    private lateinit var cloudButton: Button
    private lateinit var gatewayStatus: TextView
    private lateinit var gatewayButton: Button
    private lateinit var gatewayTestButton: Button
    private lateinit var profileButton: Button
    private val profileImageRequest = 4103
    private lateinit var connectionStatus: TextView
    private lateinit var connectionButton: Button
    private lateinit var wakeButton: Button
    private lateinit var wakeStatus: TextView
    private var wakeRecognizer: SpeechRecognizer? = null
    private val wakePrefs by lazy { getSharedPreferences("nova_voice_settings", Context.MODE_PRIVATE) }
    private val profilePrefs by lazy { getSharedPreferences("nova_user_profile", Context.MODE_PRIVATE) }
    private val wakeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == WakeWordService.ACTION_DETECTED) startOnDeviceSpeechRecognition()
        }
    }
    private val localAi by lazy { LocalLlmRuntime(applicationContext) }
    private val cloudAi by lazy { CloudAiClient(applicationContext) }
    private val agentGateway by lazy { AgentGatewayClient(applicationContext) }
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val speechRequest = 4102
    private var restoringHistory = false
    private var selectedAgent = AgentId.AUTO
    private var voiceCommandPending = false
    private var autonomousModeEnabled = false
    private lateinit var autonomousModeButton: Button
    private lateinit var stopAutonomousButton: Button
    private lateinit var autonomousProgress: TextView
    private lateinit var importWorkspaceButton: Button
    private val workspaceImportRequest = 4104
    private var activeAutonomousCancellation: AtomicBoolean? = null
    private val activityScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val navy = 0xFF070B16.toInt()
    private val panel = 0xFF121C30.toInt()
    private val accent = 0xFF8DE8D4.toInt()
    private val muted = 0xFFB2BED2.toInt()
    private val white = 0xFFF7F9FF.toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        buildInterface()
        updateAiControls()
        updateCloudControls()
        updateGatewayControls()
        updateWakeControls()
        if (intent?.action == WakeWordService.ACTION_DETECTED) startOnDeviceSpeechRecognition()
        if (intent?.getBooleanExtra("nova_start_voice", false) == true) {
            window.decorView.post { startVoiceRecognition() }
        }
        activityScope.launch {
            val saved = ConversationMemory.load(this@MainActivity)
            if (saved.isEmpty()) {
                addMessage("NOVA", "مرحبا بك فـ NOVA-ONE. اختار وكيلاً أو خلّي Auto يوجّه رسالتك. تقدر تحمل وتفعّل نموذج الذكاء الاصطناعي المحلي من البطاقة اللي فوق.")
            } else {
                restoringHistory = true
                saved.forEach { entry -> addMessage(entry.speaker, entry.message) }
                restoringHistory = false
            }
        }
        dispatchInitialCommand(intent)
    }

    private fun dispatchInitialCommand(source: Intent?) {
        val command = source?.getStringExtra("nova_initial_command")?.trim().orEmpty()
        if (command.isBlank()) return
        source?.removeExtra("nova_initial_command")
        window.decorView.post {
            if (!isFinishing && ::input.isInitialized) {
                input.setText(command)
                sendMessage()
            }
        }
    }

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(12))
            background = screenGradient()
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
            text = "مركز التحكم الذكي • مساعدك الشخصي"
            textSize = 12f
            setTextColor(muted)
        })
        profileButton = Button(this).apply {
            text = (if (profilePrefs.getString("avatar_uri", null) != null) "🖼 " else "👤 ") + profilePrefs.getString("name", "الملف الشخصي")
            textSize = 11f
            setTextColor(white)
            background = rounded(0xFF29384D.toInt(), 14)
            setOnClickListener { showProfileSettings() }
        }
        val clear = Button(this).apply {
            text = "مسح"
            textSize = 12f
            setTextColor(white)
            background = rounded(0xFF29384D.toInt(), 14)
            setOnClickListener { confirmClearHistory() }
        }
        top.addView(brand, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(profileButton)
        top.addView(clear)

        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(11), dp(14), dp(11))
            background = premiumCard(18)
        }
        statusCard.addView(TextView(this).apply {
            text = "✦  NOVA CORE  •  جاهز للعمل"
            textSize = 14f
            setTextColor(accent)
            typeface = Typeface.DEFAULT_BOLD
        })
        statusCard.addView(TextView(this).apply {
            text = "تحكم بموافقتك • وكلاء متخصصون • ذكاء محلي أو سحابي."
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
        wakeStatus = TextView(this).apply {
            text = "الاستماع بكلمة NOVA متوقف."
            textSize = 11f
            setTextColor(muted)
            setPadding(0, dp(9), 0, dp(4))
        }
        wakeButton = Button(this).apply {
            text = "تفعيل الاستماع بكلمة NOVA"
            textSize = 12f
            setTextColor(white)
            background = rounded(0xFF4B477F.toInt(), 14)
            setOnClickListener { toggleWakeWord() }
        }
        cloudStatus = TextView(this).apply {
            text = "Google AI Studio غير مهيأ."
            textSize = 11f
            setTextColor(muted)
            setPadding(0, dp(8), 0, dp(3))
        }
        cloudButton = Button(this).apply {
            text = "إعداد Google AI Studio واختيار النموذج"
            textSize = 12f
            setTextColor(white)
            background = rounded(0xFF315C86.toInt(), 14)
            setOnClickListener { showAiStudioSettings() }
        }
        statusCard.addView(wakeStatus)
        statusCard.addView(wakeButton)
        statusCard.addView(Button(this).apply {
            text = "إظهار NOVA فوق التطبيقات"
            textSize = 12f
            setTextColor(white)
            background = rounded(0xFF315C86.toInt(), 14)
            setOnClickListener {
                if (NovaAccessibilityService.toggleFloatingAssistant()) {
                    Toast.makeText(this@MainActivity, "تفعّلت الفقاعة العائمة. ضغط عليها لفتح لوحة أوامر الهاتف، وحركها باش تبدل مكانها.", Toast.LENGTH_LONG).show()
                } else {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("تفعيل خدمة التحكم")
                        .setMessage("خاصك تفعّل خدمة NOVA من إمكانية الوصول أولاً. من بعد رجع للتطبيق واضغط على الزر مرة أخرى.")
                        .setNegativeButton("إلغاء", null)
                        .setPositiveButton("فتح الإعدادات") { _, _ ->
                            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }
                        .show()
                }
            }
        })
        statusCard.addView(Button(this).apply {
            text = "إعدادات الصوت وتحسين النطق"
            textSize = 12f
            setTextColor(white)
            background = rounded(0xFF315C86.toInt(), 14)
            setOnClickListener { showVoiceSettings() }
        })
        connectionStatus = TextView(this).apply {
            text = "حالة الاتصال: " + if (hasInternetConnection()) "الإنترنت متصل" else "لا يوجد اتصال بالإنترنت"
            textSize = 11f
            setTextColor(muted)
            setPadding(0, dp(8), 0, dp(3))
        }
        connectionButton = Button(this).apply {
            text = "اختبار اتصال NOVA بالخادم"
            textSize = 12f
            setTextColor(white)
            background = rounded(0xFF315C86.toInt(), 14)
            setOnClickListener { testCloudConnection() }
        }
        gatewayStatus = TextView(this).apply {
            text = "سيرفر تنفيذ المهام غير مربوط."
            textSize = 11f
            setTextColor(muted)
            setPadding(0, dp(9), 0, dp(3))
        }
        gatewayButton = Button(this).apply {
            text = "ربط محرك تنفيذ المهام السحابي"
            textSize = 12f
            setTextColor(white)
            background = rounded(0xFF5A4D91.toInt(), 14)
            setOnClickListener { showAgentGatewaySettings() }
        }
        statusCard.addView(cloudStatus)
        statusCard.addView(cloudButton)
        gatewayTestButton = Button(this).apply {
            text = "اختبار اتصال سيرفر المهام"
            textSize = 12f
            setTextColor(white)
            background = rounded(0xFF315C86.toInt(), 14)
            setOnClickListener { testAgentGatewayConnection() }
        }
        statusCard.addView(gatewayStatus)
        statusCard.addView(gatewayButton)
        statusCard.addView(gatewayTestButton)
        statusCard.addView(connectionStatus)
        statusCard.addView(connectionButton)
        statusCard.addView(aiStatus)
        statusCard.addView(aiButton)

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
                    AgentId.BROWSER -> "الويب"
                    AgentId.AUTOMATION -> "تنفيذ المهام"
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
            background = premiumCard(20)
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
            minLines = 1
            maxLines = 4
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            gravity = Gravity.TOP or Gravity.START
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
        autonomousModeButton = Button(this).apply {
            text = "✦ تنفيذ مستقل: متوقف"
            textSize = 12f
            setTextColor(white)
            background = rounded(0xFF315C86.toInt(), 14)
            setOnClickListener {
                autonomousModeEnabled = !autonomousModeEnabled
                text = if (autonomousModeEnabled) "✦ تنفيذ مستقل: مفعّل" else "✦ تنفيذ مستقل: متوقف"
                setTextColor(if (autonomousModeEnabled) navy else white)
                background = rounded(if (autonomousModeEnabled) accent else 0xFF315C86.toInt(), 14)
                agentStatus.text = if (autonomousModeEnabled)
                    "NOVA AUTONOMOUS • النموذج يخطط ويستعمل أدوات الهاتف مع التحقق"
                else "Auto • الاختيار التلقائي للوكيل"
            }
        }
        stopAutonomousButton = Button(this).apply {
            text = "إيقاف المهمة"
            textSize = 11f
            isEnabled = false
            setTextColor(white)
            background = rounded(0xFF5B3342.toInt(), 14)
            setOnClickListener {
                activeAutonomousCancellation?.set(true)
                text = "جار الإيقاف..."
                isEnabled = false
                agentStatus.text = "NOVA AUTONOMOUS • كيتوقف بعد إنهاء الخطوة الحالية"
            }
        }
        val autonomyControls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(autonomousModeButton, LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(7) })
            addView(stopAutonomousButton, LinearLayout.LayoutParams(dp(104), dp(42)))
        }
        composerCard.addView(autonomyControls, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(42)
        ).apply { bottomMargin = dp(7) })
        autonomousProgress = TextView(this).apply {
            visibility = View.GONE
            textSize = 10f
            setTextColor(muted)
            maxLines = 4
            setPadding(dp(7), dp(5), dp(7), dp(7))
            background = rounded(0xFF172538.toInt(), 12)
        }
        importWorkspaceButton = Button(this).apply {
            text = "استيراد ملف للمشروع"
            textSize = 11f
            setTextColor(white)
            background = rounded(0xFF233B50.toInt(), 12)
            setOnClickListener {
                val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivityForResult(picker, workspaceImportRequest)
            }
        }
        composerCard.addView(importWorkspaceButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(38)
        ).apply { bottomMargin = dp(7) })
        composerCard.addView(autonomousProgress, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(7) })
        composerCard.addView(composer)
        composerCard.addView(TextView(this).apply {
            text = "المحادثات كتتحفظ محلياً على الهاتف."
            textSize = 10f
            setTextColor(muted)
            setPadding(dp(5), dp(5), 0, 0)
        })

        statusCard.visibility = View.GONE
        val controlsToggle = Button(this).apply {
            text = "إعدادات المحركات والصوت  ▾"
            textSize = 12f
            setTextColor(white)
            background = rounded(0xFF263A54.toInt(), 14)
            setOnClickListener {
                val show = statusCard.visibility != View.VISIBLE
                statusCard.visibility = if (show) View.VISIBLE else View.GONE
                text = if (show) "إخفاء إعدادات المحركات  ▴" else "إعدادات المحركات والصوت  ▾"
            }
        }
        root.addView(top)
        root.addView(controlsToggle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)).apply { topMargin = dp(8) })
        root.addView(statusCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(7) })
        root.addView(agentsTitle)
        root.addView(agentScroller)
        root.addView(agentStatus)

        val quickScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
        }
        val quickStrip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        listOf(
            "الإعدادات" to "افتح الإعدادات",
            "Wi-Fi" to "افتح الواي فاي",
            "Bluetooth" to "افتح البلوتوث",
            "الإشعارات" to "افتح الإشعارات",
            "رجوع" to "رجع",
            "Google" to "افتح Google",
            "YouTube" to "افتح YouTube",
            "TikTok" to "افتح TikTok",
            "Instagram" to "افتح Instagram",
            "Netflix" to "افتح Netflix",
            "Chrome" to "افتح Chrome"
        ).forEach { (label, command) ->
            val chip = TextView(this).apply {
                text = label
                textSize = 11f
                gravity = Gravity.CENTER
                setTextColor(white)
                setPadding(dp(13), dp(8), dp(13), dp(8))
                background = rounded(0xFF263A54.toInt(), 24)
                setOnClickListener {
                    input.setText(command)
                    sendMessage()
                }
            }
            quickStrip.addView(chip, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(7) })
        }
        quickScroll.addView(quickStrip)
        root.addView(quickScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(5); bottomMargin = dp(4) })

        val videoSearchToggle = Button(this).apply {
            text = "بحث ذكي عن الفيديوهات  ▾"
            textSize = 12f
            setTextColor(white)
            background = rounded(0xFF315C86.toInt(), 14)
            setOnClickListener {
                val show = videoSearchPanel.visibility != View.VISIBLE
                videoSearchPanel.visibility = if (show) View.VISIBLE else View.GONE
                text = if (show) "إخفاء بحث الفيديوهات  ▴" else "بحث ذكي عن الفيديوهات  ▾"
            }
        }
        videoSearchPanel = VideoSearchPanel(this).apply { visibility = View.GONE }
        root.addView(videoSearchToggle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42)).apply { topMargin = dp(4) })
        root.addView(videoSearchPanel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(5) })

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
        val fromVoice = voiceCommandPending
        voiceCommandPending = false
        addMessage("أنت", message)
        val videoQuery = VideoSearchPanel.extractQuery(message)
        if (videoQuery != null) {
            videoSearchPanel.visibility = View.VISIBLE
            val searchMode = VideoSearchPanel.extractMode(message)
            videoSearchPanel.search(videoQuery, mode = searchMode)
            val modeLabel = when (searchMode) { "web" -> "الويب"; "images" -> "الصور"; "news" -> "الأخبار"; else -> "الفيديوهات" }
            addMessage("NOVA • Smart Search", "كنقلب على $modeLabel المتعلقة بـ: $videoQuery. تقدر تبدل محرك البحث بين Google وBing وDuckDuckGo، وتفلتر النتائج حسب YouTube وTikTok وInstagram وNetflix وغيرها. النتائج كتظهر داخل واجهة المحادثة.")
            scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
            return
        }
        if (autonomousModeEnabled) {
            runAutonomousGoal(message)
            return
        }
        val q = message.lowercase(Locale.ROOT)
        val isTimeRequest = q.contains("الوقت") || q.contains("شحال فالساعة") || q.contains("time")
        val isDateRequest = q.contains("التاريخ") || (q.contains("نهار") && q.contains("اليوم")) || q.contains("date")
        val isLocalUtility = isTimeRequest || isDateRequest
        val reply = when {
            isTimeRequest -> AgentReply(AgentId.GENERAL, "الوقت دابا هو " + SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()))
            isDateRequest -> AgentReply(AgentId.GENERAL, "تاريخ اليوم هو " + SimpleDateFormat("EEEE، d MMMM yyyy", Locale("ar")).format(Date()))
            else -> AgentEngine.reply(message, if (fromVoice) AgentId.AUTO else selectedAgent)
        }

        NovaAccessibilityService.setAvatarState("thinking")
        activityScope.launch {
            val needsAi = !isLocalUtility && reply.command == null && reply.localTask == null && reply.agent != AgentId.DEVICE
            val useGateway = needsAi && agentGateway.isConfigured()
            val useCloud = needsAi && !useGateway && cloudAi.isConfigured()
            val useLocal = needsAi && !useGateway && !useCloud && localAi.isReady()
            agentStatus.text = when {
                useGateway -> "NOVA CLOUD AGENTS • LangGraph كينفذ المهمة..."
                useCloud -> "GOOGLE AI STUDIO • ${cloudAi.selectedModel()} كيعالج الطلب..."
                useLocal -> "NOVA GEMMA LOCAL • كيعالج الطلب على الهاتف..."
                needsAi -> "ربط سيرفر الوكلاء أو إعداد Google AI Studio أو Gemma المحلي"
                else -> "${reply.agent.title} • ${reply.agent.subtitle}"
            }
            val answer = when {
                useGateway -> runCatching {
                    withContext(Dispatchers.IO) { agentGateway.runTask(message) }
                }.getOrElse { gatewayError ->
                    "تعذر تنفيذ المهمة عبر سيرفر NOVA: ${gatewayError.message ?: "خطأ غير معروف"}. ما تمش تحويل المهمة تلقائياً لمحرك آخر."
                }
                useCloud -> runCatching {
                    withContext(Dispatchers.IO) {
                        cloudAi.reply(message, reply.agent, ConversationMemory.load(this@MainActivity))
                    }
                }.getOrElse { cloudError ->
                    if (localAi.isReady()) {
                        runCatching { localAi.reply(message, reply.agent) }.getOrElse {
                            "تعذر الاتصال بـ Google AI Studio: ${cloudError.message ?: "خطأ غير معروف"}"
                        }
                    } else {
                        "تعذر الاتصال بـ Google AI Studio: ${cloudError.message ?: "خطأ غير معروف"}"
                    }
                }
                useLocal -> runCatching { localAi.reply(message, reply.agent) }
                    .getOrElse { "وقع خطأ أثناء تشغيل النموذج المحلي: ${it.message ?: "خطأ غير معروف"}" }
                needsAi -> "مازال ما تفعّل حتى محرك ذكاء اصطناعي. افتح إعداد Google AI Studio وأدخل المفتاح لاكتشاف النماذج، أو حمّل Gemma المحلي."
                else -> reply.text
            }
            addMessage(reply.agent.title, answer)
            NovaAccessibilityService.setAvatarState("speaking")
            performLocalAction(reply.command, reply.localTask, voiceInitiated = fromVoice)
            speak(answer)
        }
    }

    private fun runAutonomousGoal(goal: String) {
        if (!hasInternetConnection()) {
            addMessage("NOVA", "وضع التنفيذ المستقل محتاج اتصال إنترنت صالح مع Google AI Studio.")
            return
        }
        if (!cloudAi.isConfigured()) {
            addMessage("NOVA", "فعّل Google AI Studio من إعدادات المحركات أولاً. وضع التنفيذ المستقل ما غاديش يتظاهر بأنه خدام بلا نموذج.")
            return
        }

        NovaAccessibilityService.setAvatarState("thinking")
        agentStatus.text = "NOVA AUTONOMOUS • كيبني خطة التنفيذ..."
        autonomousProgress.visibility = View.VISIBLE
        autonomousProgress.text = "كنحضّر المهمة والأدوات..."
        val cancellation = AtomicBoolean(false)
        activeAutonomousCancellation = cancellation
        stopAutonomousButton.isEnabled = true
        stopAutonomousButton.text = "إيقاف المهمة"
        activityScope.launch {
            val outcome = try { runCatching {
                val modelId = withContext(Dispatchers.IO) {
                    val selected = cloudAi.selectedModel()
                    if (selected != "AUTO") selected
                    else cloudAi.listModels().firstOrNull {
                        it.id.contains("flash", ignoreCase = true) &&
                            !it.id.contains("preview", ignoreCase = true) &&
                            !it.id.contains("experimental", ignoreCase = true)
                    }?.id ?: cloudAi.listModels().firstOrNull()?.id
                        ?: error("Google AI Studio ما رجع حتى نموذج صالح.")
                }
                val registry = ToolRegistry()
                val executor = DefaultActionExecutor(
                    applicationContext,
                    AccessibilityController(applicationContext)
                )
                AndroidToolPack(executor, applicationContext).registerInto(registry)
                WorkspaceToolPack(applicationContext).registerInto(registry)
                val runtime = AutonomousAgentRuntime(
                    model = GeminiToolCallingModel(applicationContext, modelId),
                    registry = registry,
                    consentGate = ActivityToolConsentGate(this@MainActivity),
                    checkpoints = SharedPreferencesCheckpointStore(applicationContext) { checkpoint ->
                        runOnUiThread {
                            autonomousProgress.visibility = View.VISIBLE
                            val latest = checkpoint.transcript.takeLast(3).joinToString("\n") {
                                "• ${it.toolId}: ${it.summary.take(110)} ${if (it.verified) "✓" else "…"}"
                            }
                            autonomousProgress.text = "المهمة: ${checkpoint.status.name} • الخطوة ${checkpoint.step}/32" +
                                if (latest.isBlank()) "\nبانتظار أول إجراء..." else "\n$latest"
                            agentStatus.text = "NOVA AUTONOMOUS • ${checkpoint.status.name} • ${checkpoint.step}/32"
                        }
                    },
                    maxSteps = 32,
                    requireToolExecution = true
                )
                runtime.run(UUID.randomUUID().toString(), goal, cancellation)
            } } finally {
                activeAutonomousCancellation = null
                stopAutonomousButton.isEnabled = false
                stopAutonomousButton.text = "إيقاف المهمة"
            }
            val answer = outcome.fold(
                onSuccess = { result ->
                    val evidence = result.feedback.joinToString("\n") { step ->
                        "• ${step.toolId}: ${step.summary} ${if (step.verified) "✓ متحقق" else "⚠ غير متحقق"}"
                    }
                    when (result.status) {
                        com.novaone.agent.autonomy.TaskStatus.COMPLETED ->
                            "اكتملت المهمة بعد تنفيذ أدوات فعلية والتحقق من آخر إجراء.\n${result.finalMessage}\n$evidence"
                        com.novaone.agent.autonomy.TaskStatus.WAITING_FOR_CONSENT ->
                            "توقفت المهمة في انتظار الموافقة.\n${result.finalMessage}"
                        com.novaone.agent.autonomy.TaskStatus.CONSENT_DENIED ->
                            "رفضت الموافقة، لذلك ما تنفذش الإجراء.\n${result.finalMessage}"
                        com.novaone.agent.autonomy.TaskStatus.NEEDS_ATTENTION ->
                            "ما نقدرش نعلن نجاح المهمة: ما تحققش شرط التنفيذ أو التحقق.\n${result.finalMessage}\n$evidence"
                        com.novaone.agent.autonomy.TaskStatus.STEP_LIMIT_REACHED ->
                            "وصل التنفيذ للحد الآمن ديال الخطوات وتوقف باش ما يدخلش فحلقة لا نهائية.\n$evidence"
                        com.novaone.agent.autonomy.TaskStatus.CANCELLED ->
                            "تلغات المهمة.\n$evidence"
                        com.novaone.agent.autonomy.TaskStatus.RUNNING ->
                            "المهمة ما زالت قيد التنفيذ."
                    }
                },
                onFailure = { "فشل التنفيذ المستقل: ${it.message ?: it.javaClass.simpleName}" }
            )
            addMessage("NOVA • AUTONOMOUS", answer)
            agentStatus.text = "NOVA AUTONOMOUS • انتهت دورة التنفيذ"
            NovaAccessibilityService.setAvatarState("speaking")
            speak(answer)
        }
    }

    private fun hasInternetConnection(): Boolean {
        val manager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun showProfileSettings() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }
        val name = EditText(this).apply {
            hint = "اسم المستخدم"
            setSingleLine(true)
            setText(profilePrefs.getString("name", ""))
            setTextColor(white)
            setHintTextColor(muted)
        }
        val bio = EditText(this).apply {
            hint = "نبذة قصيرة (اختياري)"
            setText(profilePrefs.getString("bio", ""))
            setTextColor(white)
            setHintTextColor(muted)
        }
        panel.addView(TextView(this).apply {
            text = "الملف الشخصي كيتحفظ محلياً على هاد الهاتف فقط."
            textSize = 12f
            setTextColor(muted)
        })
        val avatar = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(76), dp(76)).apply { topMargin = dp(8); bottomMargin = dp(8) }
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackground(rounded(0xFF29384D.toInt(), 38))
            profilePrefs.getString("avatar_uri", null)?.let { saved -> runCatching { setImageURI(Uri.parse(saved)) } }
            contentDescription = "الصورة الشخصية"
        }
        val chooseAvatar = Button(this).apply {
            text = "اختيار صورة شخصية"
            setTextColor(white)
            background = rounded(0xFF315C86.toInt(), 14)
            setOnClickListener {
                val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "image/*"
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                }
                startActivityForResult(picker, profileImageRequest)
            }
        }
        panel.addView(avatar)
        panel.addView(chooseAvatar)
        panel.addView(name)
        panel.addView(bio)
        AlertDialog.Builder(this)
            .setTitle("ملف المستخدم")
            .setView(panel)
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("حفظ") { _, _ ->
                val displayName = name.text.toString().trim().ifBlank { "الملف الشخصي" }
                profilePrefs.edit().putString("name", displayName).putString("bio", bio.text.toString().trim()).apply()
                profileButton.text = (if (profilePrefs.getString("avatar_uri", null) != null) "🖼 " else "👤 ") + displayName
                Toast.makeText(this, "تحفظ الملف الشخصي على الهاتف.", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun testCloudConnection() {
        if (!hasInternetConnection()) {
            connectionStatus.text = "حالة الاتصال: الهاتف ما عندوش إنترنت متاح حالياً."
            connectionStatus.setTextColor(0xFFFFB86B.toInt())
            return
        }
        if (!cloudAi.isConfigured()) {
            connectionStatus.text = "الإنترنت متصل، ولكن خاص إعداد مفتاح AI Studio."
            connectionStatus.setTextColor(0xFFFFB86B.toInt())
            return
        }
        connectionButton.isEnabled = false
        connectionButton.text = "جاري اختبار اتصال الخادم..."
        connectionStatus.text = "الإنترنت متصل • كنختبر صلاحية الاتصال بـ Google AI Studio..."
        activityScope.launch {
            try {
                val models = withContext(Dispatchers.IO) { cloudAi.listModels() }
                connectionStatus.text = if (models.isEmpty()) "وصلنا للخادم، ولكن ما تلقاو نماذج متاحة." else
                    "الاتصال ناجح • ${models.size} نموذج متاح للمفتاح."
                connectionStatus.setTextColor(accent)
                updateCloudControls()
            } catch (error: Exception) {
                connectionStatus.text = "فشل الاتصال: ${error.message ?: "خطأ غير معروف"}"
                connectionStatus.setTextColor(0xFFFFB86B.toInt())
            } finally {
                connectionButton.isEnabled = true
                connectionButton.text = "إعادة اختبار الاتصال"
            }
        }
    }

    private fun updateGatewayControls() {
        gatewayStatus.text = if (agentGateway.isConfigured()) {
            "سيرفر الوكلاء مربوط • ${agentGateway.baseUrl()} • الوكيل: ${agentGateway.assistantId()}"
        } else {
            "سيرفر الوكلاء غير مربوط • LangGraph + أدوات Browser Use / Playwright / OpenHands من جهة السيرفر."
        }
        gatewayButton.text = if (agentGateway.isConfigured()) "إعدادات محرك تنفيذ المهام" else "ربط محرك تنفيذ المهام السحابي"
        gatewayTestButton.isEnabled = agentGateway.isConfigured()
    }

    private fun showAgentGatewaySettings() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(6))
        }
        val note = TextView(this).apply {
            text = "دخل رابط LangGraph Server المنشور عبر HTTPS، ومعرّف Assistant، ورمز المصادقة. محركات Browser Use وPlaywright وOpenHands خاصها تكون مركبة ومفعّلة داخل السيرفر نفسه. الرمز كيتخزن مشفراً فـ Android Keystore."
            textSize = 12f
            setTextColor(muted)
        }
        val url = EditText(this).apply {
            hint = "https://your-agent-server.example.com"
            setSingleLine(true)
            setText(agentGateway.baseUrl())
            setTextColor(white)
            setHintTextColor(muted)
        }
        val assistant = EditText(this).apply {
            hint = "Assistant ID (مثلاً agent)"
            setSingleLine(true)
            setText(agentGateway.assistantId())
            setTextColor(white)
            setHintTextColor(muted)
        }
        val token = EditText(this).apply {
            hint = if (agentGateway.isConfigured()) "رمز محفوظ. اكتب رمزاً جديداً للتبديل" else "Bearer token ديال السيرفر"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
            setTextColor(white)
            setHintTextColor(muted)
        }
        panel.addView(note)
        panel.addView(url)
        panel.addView(assistant)
        panel.addView(token)
        AlertDialog.Builder(this)
            .setTitle("محرك تنفيذ المهام السحابي")
            .setView(panel)
            .setNegativeButton("إغلاق", null)
            .setNeutralButton("فصل السيرفر", null)
            .setPositiveButton("حفظ وربط") { _, _ ->
                runCatching { agentGateway.saveSettings(url.text.toString(), assistant.text.toString().trim().ifBlank { "agent" }, token.text.toString()) }
                    .onSuccess {
                        updateGatewayControls()
                        testAgentGatewayConnection()
                    }
                    .onFailure { Toast.makeText(this, it.message ?: "تعذر حفظ الإعدادات.", Toast.LENGTH_LONG).show() }
            }
            .create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                        agentGateway.clearSettings()
                        updateGatewayControls()
                        dialog.dismiss()
                    }
                }
                dialog.show()
            }
    }

    private fun testAgentGatewayConnection() {
        if (!agentGateway.isConfigured()) {
            gatewayStatus.text = "دخل رابط HTTPS ورمز مصادقة صالحين أولاً."
            return
        }
        gatewayButton.isEnabled = false
        gatewayStatus.text = "جاري اختبار LangGraph Server..."
        activityScope.launch {
            try {
                val status = withContext(Dispatchers.IO) { agentGateway.testConnection() }
                gatewayStatus.text = "اتصال ناجح بمحرك المهام • $status"
                gatewayStatus.setTextColor(accent)
            } catch (error: Exception) {
                gatewayStatus.text = "فشل اتصال محرك المهام: ${error.message ?: "خطأ غير معروف"}"
                gatewayStatus.setTextColor(0xFFFFB86B.toInt())
            } finally {
                gatewayButton.isEnabled = true
            }
        }
    }

    private fun updateCloudControls() {
        cloudStatus.text = if (cloudAi.isConfigured()) {
            if (cloudAi.selectedModel() == "AUTO") "Google AI Studio جاهز • التوجيه الذكي التلقائي للنماذج مفعّل." else "Google AI Studio جاهز • النموذج المثبّت: ${cloudAi.selectedModel()}"
        } else {
            "Google AI Studio غير مهيأ • المفتاح كيتخزن مشفراً على الهاتف."
        }
    }

    private fun showAiStudioSettings() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }
        val explanation = TextView(this).apply {
            text = "دخل مفتاح Google AI Studio. NOVA غادي يكتاشف جميع صفحات النماذج المتاحة للمفتاح، ويختار تلقائياً النموذج الأنسب لكل طلب. ويمكنك تثبيت نموذج يدوياً إذا بغيت."
            textSize = 13f
            setTextColor(white)
        }
        val keyInput = EditText(this).apply {
            hint = if (cloudAi.isConfigured()) "المفتاح محفوظ. اكتب مفتاحاً جديداً للتبديل" else "Google AI Studio API key"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
            setTextColor(white)
            setHintTextColor(muted)
        }
        val modelLabel = TextView(this).apply {
            text = if (cloudAi.selectedModel() == "AUTO") "النموذج الحالي: اختيار ذكي تلقائي حسب المهمة" else "النموذج المثبّت: ${cloudAi.selectedModel()}"
            textSize = 12f
            setTextColor(accent)
            setPadding(0, dp(10), 0, dp(8))
        }
        val fetchButton = Button(this).apply {
            text = "حفظ المفتاح واكتشاف النماذج"
            setTextColor(navy)
            background = rounded(accent, 14)
        }
        container.addView(explanation)
        container.addView(keyInput)
        container.addView(modelLabel)
        container.addView(fetchButton)
        val dialog = AlertDialog.Builder(this)
            .setTitle("Google AI Studio")
            .setView(container)
            .setNegativeButton("إغلاق", null)
            .create()
        fetchButton.setOnClickListener {
            val newKey = keyInput.text.toString().trim()
            try {
                if (newKey.isNotBlank()) cloudAi.saveApiKey(newKey)
                check(cloudAi.isConfigured()) { "دخل مفتاح Google AI Studio أولاً." }
            } catch (error: Exception) {
                Toast.makeText(this, error.message ?: "المفتاح غير صالح.", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            fetchButton.isEnabled = false
            fetchButton.text = "جاري جلب النماذج..."
            activityScope.launch {
                try {
                    val models = withContext(Dispatchers.IO) { cloudAi.listModels() }
                    if (models.isEmpty()) {
                        modelLabel.text = "ما لقيتش نماذج كتدعم generateContent لهاد المفتاح."
                    } else {
                        cloudAi.setModel("AUTO")
                        val labels = arrayOf("✦ الاختيار التلقائي الذكي") + models.map { "${it.displayName}  •  ${it.id}" }
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("طريقة اختيار النموذج")
                            .setItems(labels) { _, which ->
                                if (which == 0) {
                                    cloudAi.setModel("AUTO")
                                    modelLabel.text = "مفعّل: NOVA يختار النموذج حسب المهمة."
                                } else {
                                    cloudAi.setModel(models[which - 1].id)
                                    modelLabel.text = "النموذج المثبّت: ${models[which - 1].id}"
                                }
                                updateCloudControls()
                            }
                            .setNegativeButton("إغلاق", null)
                            .show()
                        modelLabel.text = "تلقاو ${models.size} نموذج متاح. الاختيار التلقائي مفعّل."
                    }
                    updateCloudControls()
                } catch (error: Exception) {
                    modelLabel.text = "فشل جلب النماذج: ${error.message ?: "خطأ غير معروف"}"
                    Toast.makeText(this@MainActivity, modelLabel.text, Toast.LENGTH_LONG).show()
                } finally {
                    fetchButton.isEnabled = true
                    fetchButton.text = "إعادة اكتشاف النماذج"
                }
            }
        }
        dialog.show()
    }

    private fun updateWakeControls() {
        val enabled = wakePrefs.getBoolean("wake_enabled", false)
        wakeButton.text = if (enabled) "إيقاف الاستماع بكلمة NOVA" else "تفعيل الاستماع بكلمة NOVA"
        wakeStatus.text = if (enabled) "وضع NOVA مفعّل • كشف الكلمة محلياً والميكروفون ظاهر بإشعار دائم." else
            "الاستماع متوقف. لن يعمل الميكروفون حتى تفعّله."
    }

    private fun toggleWakeWord() {
        if (wakePrefs.getBoolean("wake_enabled", false)) {
            wakePrefs.edit().putBoolean("wake_enabled", false).apply()
            stopService(Intent(this, WakeWordService::class.java))
            updateWakeControls()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("تفعيل كلمة التنبيه NOVA")
            .setMessage("سيتم تنزيل محرك كشف صوتي إنجليزي بحجم يقارب 19 MB مرة واحدة. يبقى الميكروفون نشيطاً أثناء التفعيل، لكن كشف كلمة NOVA يتم محلياً ولا يُرسل الصوت الخام إلى Gemini. بعد اكتشاف الكلمة، سنحاول استعمال التعرف الصوتي المحلي على الجهاز؛ إذا لم يكن متاحاً فلن نرسل صوتك تلقائياً إلى خدمة خارجية. سيظهر إشعار دائم ويمكنك إيقاف الاستماع منه.")
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("متابعة") { _, _ -> requestWakePermissions() }
            .show()
    }

    private fun requestWakePermissions() {
        val permissions = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permissions.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (permissions.isEmpty()) startWakeService()
        else requestPermissions(permissions.toTypedArray(), 7401)
    }

    private fun startWakeService() {
        wakePrefs.edit().putBoolean("wake_enabled", true).apply()
        val serviceIntent = Intent(this, WakeWordService::class.java).setAction(WakeWordService.ACTION_START)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(serviceIntent) else startService(serviceIntent)
        updateWakeControls()
    }

    private fun resumeWakeService() {
        if (!wakePrefs.getBoolean("wake_enabled", false)) return
        val serviceIntent = Intent(this, WakeWordService::class.java).setAction(WakeWordService.ACTION_RESUME)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(serviceIntent) else startService(serviceIntent)
    }

    private fun startOnDeviceSpeechRecognition() {
        NovaAccessibilityService.setAvatarState("listening")
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 7402)
            return
        }
        val onDeviceAvailable = Build.VERSION.SDK_INT >= 31 &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(this)
        if (!onDeviceAvailable) {
            AlertDialog.Builder(this)
                .setTitle("محرك الصوت المحلي غير متاح")
                .setMessage("يمكن استعمال محرك التعرف الصوتي المثبت في أندرويد. قد يعالج مزود النظام الصوت عبر الإنترنت حسب إعداداته. لن يبدأ التسجيل إلا بعد موافقتك.")
                .setNegativeButton("إلغاء") { _, _ -> resumeWakeService() }
                .setPositiveButton("استعمال محرك النظام") { _, _ -> startSpeechRecognition(useOnDevice = false) }
                .show()
            return
        }
        startSpeechRecognition(useOnDevice = true)
    }

    private fun startSpeechRecognition(useOnDevice: Boolean) {
        runCatching { wakeRecognizer?.destroy() }
        val recognizer = runCatching {
            if (useOnDevice) SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
            else SpeechRecognizer.createSpeechRecognizer(this)
        }.getOrElse {
            Toast.makeText(this, "محرك التعرف الصوتي غير متاح.", Toast.LENGTH_LONG).show()
            resumeWakeService()
            return
        }
        wakeRecognizer = recognizer
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                Toast.makeText(this@MainActivity, "سمعت NOVA. تكلم دابا.", Toast.LENGTH_SHORT).show()
            }
            override fun onResults(results: Bundle?) {
                val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                wakeRecognizer?.destroy()
                wakeRecognizer = null
                if (!spoken.isNullOrBlank()) {
                    voiceCommandPending = true
                    input.setText(spoken)
                    sendMessage()
                } else {
                    resumeWakeService()
                }
            }
            override fun onError(error: Int) {
                wakeRecognizer?.destroy()
                wakeRecognizer = null
                NovaAccessibilityService.setAvatarState("idle")
                Toast.makeText(this@MainActivity, "محرك الصوت ما قدرش يتعرف على الكلام. جرّب مرة أخرى.", Toast.LENGTH_LONG).show()
                resumeWakeService()
            }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val speechIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-MA")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        }
        runCatching { recognizer.startListening(speechIntent) }.onFailure {
            wakeRecognizer?.destroy()
            wakeRecognizer = null
            Toast.makeText(this, "تعذر بدء محرك التعرف الصوتي.", Toast.LENGTH_LONG).show()
            resumeWakeService()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 7401) {
            val micGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (micGranted) startWakeService() else Toast.makeText(this, "خاص إذن الميكروفون باش يخدم Wake Word.", Toast.LENGTH_LONG).show()
        } else if (requestCode == 7402) {
            val micGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (micGranted) startOnDeviceSpeechRecognition()
            else {
                NovaAccessibilityService.setAvatarState("idle")
                Toast.makeText(this, "خاص تسمح بالميكروفون باش NOVA تسمع الأمر الصوتي.", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        ContextCompat.registerReceiver(this, wakeReceiver, IntentFilter(WakeWordService.ACTION_DETECTED), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStop() {
        runCatching { unregisterReceiver(wakeReceiver) }
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == WakeWordService.ACTION_DETECTED) startOnDeviceSpeechRecognition()
        if (intent.getBooleanExtra("nova_start_voice", false)) window.decorView.post { startVoiceRecognition() }
        dispatchInitialCommand(intent)
    }

    private fun updateAiControls() {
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
            .setTitle("تحميل نموذج الذكاء الاصطناعي")
            .setMessage("حجم النموذج حوالي 584 MB. غادي يتحمل مرة واحدة ويتخزن فالهاتف. من بعد يقدر يخدم بلا إنترنت. راجع شروط استعمال Gemma قبل التحميل، واستعمل Wi-Fi إذا كان حجم البيانات مهم بالنسبة ليك.")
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
        // Gemma/LiteRT may allocate large native buffers during initialization.
        // Refuse startup when free RAM is low instead of risking Android killing the app.
        val minAvailableRam = 1800L * 1024L * 1024L
        val availableMb = memory.availMem / (1024L * 1024L)
        check(memory.totalMem >= minTotalRam) {
            "الذاكرة الإجمالية للهاتف أقل من الحد المحافظ لتشغيل Gemma 1B. النموذج باقي مخزّن، ولكن التشغيل توقف لحماية التطبيق."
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

    private fun isNovaAccessibilityEnabled(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?: return false
        val expected = android.content.ComponentName(this, NovaAccessibilityService::class.java).flattenToString()
        return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
    }

    private fun performLocalAction(
        command: NovaCommand?,
        localTask: String? = null,
        voiceInitiated: Boolean = false
    ) {
        if (localTask == "godot:create_horror_game") {
            buildGodotHorrorGame()
            return
        }
        if (command == null) return

        val action = command.action
        val label = command.params["label"] ?: command.params["package"].orEmpty()
        val targetText = command.params["text"].orEmpty()
        val details = when (action) {
            NovaAction.OPEN_APP -> Triple("فتح تطبيق", "غادي نحاول نفتح التطبيق: $label ثم نتحقق من package ديالو فالواجهة.", "open_app")
            NovaAction.OPEN_URL -> Triple("فتح رابط", "غادي نفتح الرابط: ${command.params["url"].orEmpty()}", "open_url")
            NovaAction.OPEN_SYSTEM_PAGE -> Triple("فتح صفحة Android", "غادي نفتح صفحة النظام المطلوبة دون تغيير إعداداتك تلقائياً.", "system_page")
            NovaAction.ACCESSIBILITY_TAP -> Triple("الضغط على عنصر", "غادي نحاول نضغط على العنصر الظاهر: $targetText", "tap")
            NovaAction.ACCESSIBILITY_TAP_POINT -> Triple("الضغط بإحداثيات الشاشة", "غادي نضغط على الموضع النسبي ${command.params["x"]}, ${command.params["y"]}.", "tap_point")
            NovaAction.ACCESSIBILITY_SWIPE -> Triple("السحب على الشاشة", "غادي نسحب من ${command.params["start_x"]},${command.params["start_y"]} إلى ${command.params["end_x"]},${command.params["end_y"]}.", "swipe")
            NovaAction.ACCESSIBILITY_TYPE -> Triple("كتابة نص", "غادي نكتب النص فالحقل النشيط فقط:\n$targetText", "type")
            NovaAction.ACCESSIBILITY_SCROLL_FORWARD -> Triple("التمرير للأسفل", "غادي نمرر الشاشة الحالية للأسفل.", "scroll")
            NovaAction.ACCESSIBILITY_SCROLL_BACKWARD -> Triple("التمرير للأعلى", "غادي نمرر الشاشة الحالية للأعلى.", "scroll")
            NovaAction.GLOBAL_BACK -> Triple("الرجوع", "غادي نرجع للشاشة السابقة.", "navigation")
            NovaAction.GLOBAL_HOME -> Triple("الشاشة الرئيسية", "غادي نرجع للشاشة الرئيسية.", "navigation")
            NovaAction.GLOBAL_RECENTS -> Triple("التطبيقات المفتوحة", "غادي نعرض التطبيقات المفتوحة مؤخراً.", "navigation")
            NovaAction.GLOBAL_NOTIFICATIONS -> Triple("الإشعارات", "غادي نفتح لوحة الإشعارات.", "navigation")
            NovaAction.GLOBAL_QUICK_SETTINGS -> Triple("الإعدادات السريعة", "غادي نفتح لوحة الاختصارات.", "navigation")
            NovaAction.GLOBAL_LOCK_SCREEN -> Triple("قفل الشاشة", "غادي نقفل الشاشة بعد التأكيد.", "sensitive")
            NovaAction.GLOBAL_POWER_DIALOG -> Triple("قائمة الطاقة", "غادي نعرض قائمة الطاقة فقط.", "sensitive")
        }
        val requiresConfirmation = !voiceInitiated ||
            action == NovaAction.OPEN_URL ||
            action == NovaAction.ACCESSIBILITY_TAP ||
            action == NovaAction.ACCESSIBILITY_TAP_POINT ||
            action == NovaAction.ACCESSIBILITY_SWIPE ||
            action == NovaAction.ACCESSIBILITY_TYPE ||
            action == NovaAction.GLOBAL_LOCK_SCREEN ||
            action == NovaAction.GLOBAL_POWER_DIALOG

        val executeNow = {
            activityScope.launch {
                val executor = DefaultActionExecutor(
                    this@MainActivity,
                    AccessibilityController(this@MainActivity)
                )
                val result = executor.execute(command.copy(requiresConfirmation = false))
                val message = when (result.status) {
                    ActionStatus.VERIFIED_SUCCESS -> "تأكد التنفيذ بدليل: ${result.code}"
                    ActionStatus.UNVERIFIED -> "الأمر تقبل، ولكن النتيجة غير مثبتة: ${result.code}"
                    ActionStatus.FAILED -> "فشل التنفيذ: ${result.code} • ${result.message}"
                    ActionStatus.PERMISSION_REQUIRED -> "الصلاحية مطلوبة: ${result.code} • ${result.message}"
                    ActionStatus.CONFIRMATION_REQUIRED -> "الأمر يحتاج تأكيداً إضافياً: ${result.code}"
                }
                Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
                if (result.status == ActionStatus.PERMISSION_REQUIRED) {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("خاص تفعيل صلاحية التحكم")
                        .setMessage(result.message)
                        .setNegativeButton("إغلاق", null)
                        .setPositiveButton("فتح الإعدادات") { _, _ ->
                            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }
                        .show()
                }
            }
        }
        if (requiresConfirmation) {
            AlertDialog.Builder(this)
                .setTitle(details.first)
                .setMessage(details.second + "\n\nواش تأكد تنفيذ الأمر؟")
                .setNegativeButton("إلغاء", null)
                .setPositiveButton("تأكيد") { _, _ -> executeNow() }
                .show()
        } else {
            executeNow()
        }
    }

    private fun buildGodotHorrorGame() {
        Toast.makeText(this, "NOVA كيبني مشروع Godot 4...", Toast.LENGTH_SHORT).show()
        activityScope.launch {
            try {
                val uri = withContext(Dispatchers.IO) {
                    GodotProjectBuilder.createHorrorGame(this@MainActivity)
                }
                addMessage(
                    "NOVA • Godot Builder",
                    "توجد مشروع لعبة رعب 3D قابل للتعديل والتشغيل. حفظتو فـ Downloads/NOVA-ONE/NOVA_Haunted_House_Godot_Project.zip. فيه حركة FPS، مصباح، مفاتيح، باب خروج وظل كيتبع اللاعب. حل ZIP وفك الضغط، ثم استورد المجلد اللي فيه project.godot من Godot 4."
                )
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "application/zip"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newUri(contentResolver, "NOVA Godot project", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(share, "فتح أو مشاركة مشروع Godot"))
            } catch (error: Exception) {
                val message = "تعذر إنشاء مشروع Godot: ${error.message ?: "خطأ غير معروف"}"
                addMessage("NOVA • Godot Builder", message)
                Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun launchGodotEditor() {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val godotApp = packageManager.queryIntentActivities(launcher, 0)
            .firstOrNull { info ->
                info.loadLabel(packageManager).toString().contains("godot", ignoreCase = true)
            }
        val launchIntent = godotApp?.let {
            packageManager.getLaunchIntentForPackage(it.activityInfo.packageName)
        }
        if (launchIntent == null) {
            Toast.makeText(this, "ما لقيتش Godot Editor مثبت. ثبت Godot 4 Editor ثم عاود الأمر.", Toast.LENGTH_LONG).show()
            return
        }
        runCatching { startActivity(launchIntent) }
            .onFailure {
                Toast.makeText(this, "تعذر فتح Godot Editor على هاد الجهاز.", Toast.LENGTH_LONG).show()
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
        NovaAccessibilityService.setAvatarState("listening")
        if (wakePrefs.getBoolean("wake_enabled", false)) stopService(Intent(this, WakeWordService::class.java))
        startOnDeviceSpeechRecognition()
    }

    @Deprecated("Compatibility callback for speech recognizer")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == profileImageRequest && resultCode == RESULT_OK) {
            val uri = data?.data
            if (uri != null) {
                runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                profilePrefs.edit().putString("avatar_uri", uri.toString()).apply()
                val displayName = profilePrefs.getString("name", "الملف الشخصي") ?: "الملف الشخصي"
                profileButton.text = "🖼 $displayName"
                Toast.makeText(this, "تم حفظ الصورة الشخصية.", Toast.LENGTH_SHORT).show()
            }
            return
        }
        if (requestCode == workspaceImportRequest && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            activityScope.launch {
                val imported = runCatching {
                    withContext(Dispatchers.IO) {
                        val displayName = contentResolver.query(
                            uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
                        )?.use { cursor ->
                            if (cursor.moveToFirst()) cursor.getString(0) else null
                        } ?: "import_${System.currentTimeMillis()}.bin"
                        val safeName = displayName.substringAfterLast('/')
                            .replace(Regex("[^A-Za-z0-9._-]"), "_")
                            .take(100)
                            .ifBlank { "import_${System.currentTimeMillis()}.bin" }
                        val folder = File(filesDir, "nova_workspace/imports")
                        if (!folder.exists() && !folder.mkdirs()) error("Could not create workspace import folder.")
                        var target = File(folder, safeName)
                        if (target.exists()) {
                            val dot = safeName.lastIndexOf('.').takeIf { it > 0 } ?: safeName.length
                            target = File(folder, safeName.substring(0, dot) + "_${System.currentTimeMillis()}" + safeName.substring(dot))
                        }
                        var copied = 0L
                        try {
                            contentResolver.openInputStream(uri)?.use { source ->
                                target.outputStream().use { output ->
                                    val buffer = ByteArray(8192)
                                    while (true) {
                                        val count = source.read(buffer)
                                        if (count < 0) break
                                        copied += count
                                        if (copied > 100L * 1024L * 1024L) error("Import limit is 100 MB per file.")
                                        output.write(buffer, 0, count)
                                    }
                                }
                            } ?: error("Could not open the selected file.")
                            if (!target.isFile || target.length() != copied) error("Imported file failed size verification.")
                        } catch (error: Exception) {
                            target.delete()
                            throw error
                        }
                        "imports/${target.name} • ${copied} bytes"
                    }
                }
                imported.fold(
                    onSuccess = {
                        autonomousProgress.visibility = View.VISIBLE
                        autonomousProgress.text = "تم استيراد الملف والتحقق منه:\n$it"
                        Toast.makeText(this@MainActivity, "تم استيراد الملف إلى مساحة NOVA.", Toast.LENGTH_SHORT).show()
                    },
                    onFailure = {
                        Toast.makeText(this@MainActivity, "فشل الاستيراد: ${it.message}", Toast.LENGTH_LONG).show()
                    }
                )
            }
            return
        }
        if (requestCode == speechRequest && resultCode == RESULT_OK) {
            val spoken = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) { voiceCommandPending = true; input.setText(spoken); sendMessage() }
        }
    }

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
        if (ttsReady) {
            val result = tts?.setLanguage(Locale("ar"))
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) ttsReady = false
            val prefs = getSharedPreferences("nova_voice_settings", Context.MODE_PRIVATE)
            tts?.setSpeechRate(prefs.getFloat("speech_rate", 0.88f))
            tts?.setPitch(prefs.getFloat("speech_pitch", 0.96f))
        }
    }

    private fun showVoiceSettings() {
        val prefs = getSharedPreferences("nova_voice_settings", Context.MODE_PRIVATE)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        val rateValue = TextView(this).apply { setTextColor(white); textSize = 13f }
        val rate = SeekBar(this).apply {
            max = 100
            progress = ((prefs.getFloat("speech_rate", 0.88f) - 0.55f) / 0.9f * 100f).toInt().coerceIn(0, 100)
        }
        val pitchValue = TextView(this).apply { setTextColor(white); textSize = 13f }
        val pitch = SeekBar(this).apply {
            max = 100
            progress = ((prefs.getFloat("speech_pitch", 0.96f) - 0.65f) / 0.8f * 100f).toInt().coerceIn(0, 100)
        }
        fun refresh() {
            val r = 0.55f + rate.progress / 100f * 0.9f
            val p = 0.65f + pitch.progress / 100f * 0.8f
            rateValue.text = "سرعة الكلام: ${"%.2f".format(Locale.US, r)}"
            pitchValue.text = "حدة الصوت: ${"%.2f".format(Locale.US, p)}"
            tts?.setSpeechRate(r)
            tts?.setPitch(p)
        }
        rate.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) = refresh()
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        pitch.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) = refresh()
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        panel.addView(TextView(this).apply { text = "خفّض السرعة أو عدّل حدة الصوت حتى تلقى نطقاً مريحاً."; setTextColor(muted); textSize = 12f })
        panel.addView(rateValue); panel.addView(rate)
        panel.addView(pitchValue); panel.addView(pitch)
        refresh()
        AlertDialog.Builder(this)
            .setTitle("تحسين صوت NOVA")
            .setView(panel)
            .setNegativeButton("إلغاء") { _, _ ->
                tts?.setSpeechRate(prefs.getFloat("speech_rate", 0.88f))
                tts?.setPitch(prefs.getFloat("speech_pitch", 0.96f))
            }
            .setNeutralButton("تجربة الصوت") { _, _ -> speak("مرحبا، هذا اختبار لصوت NOVA. يمكن تعديل السرعة ووضوح النطق من هنا.") }
            .setPositiveButton("حفظ") { _, _ ->
                prefs.edit()
                    .putFloat("speech_rate", 0.55f + rate.progress / 100f * 0.9f)
                    .putFloat("speech_pitch", 0.65f + pitch.progress / 100f * 0.8f)
                    .apply()
                speak("تم حفظ إعدادات الصوت.")
            }
            .show()
    }

    private fun speak(text: String) {
        if (!ttsReady || tts == null) {
            NovaAccessibilityService.setAvatarState("idle")
            resumeWakeService()
            return
        }
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                if (utteranceId == "nova_reply") runOnUiThread {
                    NovaAccessibilityService.setAvatarState("idle")
                    resumeWakeService()
                }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                runOnUiThread {
                    NovaAccessibilityService.setAvatarState("idle")
                    resumeWakeService()
                }
            }
        })
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "nova_reply")
    }

    private fun screenGradient(): GradientDrawable =
        GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF080D19.toInt(), 0xFF101A2B.toInt(), 0xFF11152A.toInt())
        )

    private fun premiumCard(radius: Int): GradientDrawable =
        GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF1A2940.toInt(), 0xFF121C2E.toInt())
        ).apply {
            cornerRadius = dp(radius).toFloat()
            setStroke(dp(1), 0xFF2D415D.toInt())
        }

    private fun rounded(color: Int, radius: Int): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        activeAutonomousCancellation?.set(true)
        tts?.stop()
        tts?.shutdown()
        runCatching { wakeRecognizer?.destroy() }
        wakeRecognizer = null
        if (::aiButton.isInitialized) localAi.close()
        activityScope.cancel()
        super.onDestroy()
    }
}
