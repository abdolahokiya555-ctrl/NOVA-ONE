package com.novaone.agent

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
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
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val speechRequest = 4102
    private var restoringHistory = false
    private val activityScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 24, 18, 14)
            setBackgroundColor(0xFFF4F6FA.toInt())
        }
        val header = TextView(this).apply {
            text = "NOVA-ONE  •  مساعدك"
            textSize = 25f
            gravity = Gravity.CENTER
            setTextColor(0xFF172554.toInt())
            setPadding(0, 8, 0, 14)
        }
        scroll = ScrollView(this)
        transcript = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(4, 8, 4, 8)
        }
        scroll.addView(transcript, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        val composer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        input = EditText(this).apply {
            hint = "كتب ليا أوامر أو سولني..."
            textSize = 16f
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND) { sendMessage(); true } else false
            }
        }
        val send = Button(this).apply {
            text = "إرسال"
            setOnClickListener { sendMessage() }
        }
        val mic = Button(this).apply {
            text = "🎙"
            contentDescription = "تحدث مع NOVA"
            setOnClickListener { startVoiceRecognition() }
        }
        composer.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        composer.addView(mic)
        composer.addView(send)
        root.addView(header)
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        root.addView(composer)
        setContentView(root)

        activityScope.launch {
            val saved = ConversationMemory.load(this@MainActivity)
            if (saved.isEmpty()) {
                addMessage("NOVA", "مرحبا! تقدر تكتب ليا أو تضغط على الميكروفون وتهضر. نقدر حالياً نجاوب على أسئلة بسيطة ونفتح بعض إعدادات الهاتف بأمرك.")
            } else {
                restoringHistory = true
                saved.forEach { entry -> addMessage(entry.speaker, entry.message) }
                restoringHistory = false
            }
        }
    }

    private fun sendMessage() {
        val message = input.text.toString().trim()
        if (message.isEmpty()) return
        input.setText("")
        addMessage("أنت", message)
        val answer = handleMessage(message)
        addMessage("NOVA", answer)
        speak(answer)
    }

    private fun handleMessage(raw: String): String {
        val q = raw.lowercase(Locale.ROOT)
        return when {
            q.contains("الوقت") || q.contains("شحال فالساعة") || q.contains("time") ->
                "الوقت دابا هو " + SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            q.contains("التاريخ") || q.contains("نهار") && q.contains("اليوم") || q.contains("date") ->
                "تاريخ اليوم هو " + SimpleDateFormat("EEEE، d MMMM yyyy", Locale("ar")) .format(Date())
            q.contains("واي فاي") || q.contains("wifi") || q.contains("wi-fi") -> {
                openSettings(Settings.ACTION_WIFI_SETTINGS, "ماقدرتش نفتح إعدادات Wi-Fi.")
                "فتحت ليك إعدادات Wi-Fi. اختار الشبكة أو بدّل الاتصال من تما."
            }
            q.contains("بلوتوث") || q.contains("bluetooth") -> {
                openSettings(Settings.ACTION_BLUETOOTH_SETTINGS, "ماقدرتش نفتح إعدادات Bluetooth.")
                "فتحت إعدادات Bluetooth."
            }
            q.contains("الإعدادات") || q.contains("settings") -> {
                openSettings(Settings.ACTION_SETTINGS, "ماقدرتش نفتح الإعدادات.")
                "فتحت إعدادات الهاتف."
            }
            q.contains("الكاميرا") || q.contains("camera") -> {
                try {
                    startActivity(Intent("android.media.action.IMAGE_CAPTURE"))
                    "فتحت تطبيق الكاميرا إذا كان متوفراً."
                } catch (_: Exception) { "ما لقيتش تطبيق كاميرا متاح." }
            }
            q.contains("مرحبا") || q.contains("السلام") || q == "سلام" ->
                "مرحبا بيك! شنو بغيتي ندير ليك؟"
            q.contains("اسمك") || q.contains("شكون نتا") ->
                "أنا NOVA-ONE، المساعد اللي كنطورو خطوة بخطوة."
            q.contains("شكرا") -> "مرحبا! أنا هنا باش نعاونك."
            else ->
                "وصلاتني رسالتك، ولكن هاد السؤال محتاج محرك ذكاء اصطناعي حقيقي. النسخة الحالية فيها دردشة وصوت وأوامر محلية محدودة، وما غاديش نخترع جواب من عندي."
        }
    }

    private fun openSettings(action: String, error: String) {
        try { startActivity(Intent(action)) }
        catch (_: Exception) { Toast.makeText(this, error, Toast.LENGTH_SHORT).show() }
    }

    private fun addMessage(sender: String, message: String) {
        val bubble = TextView(this).apply {
            text = "$sender\n$message"
            textSize = 16f
            setTextColor(0xFF111827.toInt())
            setBackgroundColor(if (sender == "أنت") 0xFFDCEAFE.toInt() else 0xFFFFFFFF.toInt())
            setPadding(14, 12, 14, 12)
        }
        val params = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 5, 0, 9) }
        transcript.addView(bubble, params)
        if (!restoringHistory) {
            lifecycleScope.launch {
                ConversationMemory.append(this@MainActivity, sender, message)
            }
        }
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun startVoiceRecognition() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-MA")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "هضر مع NOVA")
        }
        try { startActivityForResult(intent, speechRequest) }
        catch (_: Exception) {
            Toast.makeText(this, "التعرف الصوتي غير متاح على الجهاز.", Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Compatibility callback for speech recognizer")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == speechRequest && resultCode == RESULT_OK) {
            val spoken = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                input.setText(spoken)
                sendMessage()
            }
        }
    }

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
        if (ttsReady) {
            val result = tts?.setLanguage(Locale("ar"))
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                ttsReady = false
            }
        }
    }

    private fun speak(text: String) {
        if (ttsReady) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "nova_reply")
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        activityScope.cancel()
        super.onDestroy()
    }
}
