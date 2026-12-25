package com.novaone.agent

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private lateinit var transcript: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var agentStatus: TextView
    private lateinit var agentStrip: LinearLayout
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val speechRequest = 4102
    private var restoringHistory = false
    private var selectedAgent = AgentId.AUTO
    private val activityScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val navy = 0xFF101827.toInt()
    private val panel = 0xFF182438.toInt()
    private val accent = 0xFF65D6C4.toInt()
    private val muted = 0xFF9BAAC0.toInt()
    private val white = 0xFFF4F7FB.toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        buildInterface()
        activityScope.launch {
            val saved = ConversationMemory.load(this@MainActivity)
            if (saved.isEmpty()) {
                addMessage("NOVA", "مرحبا بك فـ NOVA-ONE. اختار وكيلاً أو خلّي Auto يوجّه رسالتك. هاد النسخة كتخدم محلياً بمهارات مبرمجة، والنموذج اللغوي الكبير مازال ما تدمجش.")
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
            text = "الوكلاء والمهارات المحلية متاحة  |  نموذج LLM: غير مدمج"
            textSize = 11f
            setTextColor(muted)
        })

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
                    agentStatus.text = "\${agent.title} • \${agent.subtitle}"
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
        val reply = when {
            q.contains("الوقت") || q.contains("شحال فالساعة") || q.contains("time") ->
                AgentReply(AgentId.GENERAL, "الوقت دابا هو " + SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()))
            q.contains("التاريخ") || (q.contains("نهار") && q.contains("اليوم")) || q.contains("date") ->
                AgentReply(AgentId.GENERAL, "تاريخ اليوم هو " + SimpleDateFormat("EEEE، d MMMM yyyy", Locale("ar")).format(Date()))
            else -> AgentEngine.reply(message, selectedAgent)
        }
        agentStatus.text = "\${reply.agent.title} • \${reply.agent.subtitle}"
        addMessage(reply.agent.title, reply.text)
        performLocalAction(reply.action)
        speak(reply.text)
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
            text = "\$sender\\n\$message"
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
        tts?.stop()
        tts?.shutdown()
        activityScope.cancel()
        super.onDestroy()
    }
}
