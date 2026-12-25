package com.novaone.agent

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var status: TextView
    private val speechRequest = 4102

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(28, 48, 28, 28)
        }
        val title = TextView(this).apply {
            text = "NOVA-ONE"
            textSize = 30f
            gravity = Gravity.CENTER
        }
        status = TextView(this).apply {
            text = "النسخة الأولية: الواجهة جاهزة، والتحكم بالشاشة اختياري ويتطلب موافقتك من إعدادات أندرويد."
            textSize = 16f
            setPadding(0, 24, 0, 24)
        }
        val voiceButton = Button(this).apply {
            text = "تجربة الأمر الصوتي"
            setOnClickListener { startVoiceRecognition() }
        }
        val accessibilityButton = Button(this).apply {
            text = "فتح إعدادات صلاحية التحكم"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }
        root.addView(title, matchWidth())
        root.addView(status, matchWidth())
        root.addView(voiceButton, matchWidth())
        root.addView(accessibilityButton, matchWidth())
        setContentView(root)
    }

    private fun matchWidth() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    )

    private fun startVoiceRecognition() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PROMPT, "قل أمراً تجريبياً")
        }
        try {
            startActivityForResult(intent, speechRequest)
        } catch (_: Exception) {
            status.text = "التعرف الصوتي غير متاح على هذا الجهاز حالياً."
        }
    }

    @Deprecated("Kept for compatibility with the starter activity")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == speechRequest && resultCode == RESULT_OK) {
            val spoken = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            status.text = if (spoken.isNullOrBlank()) "لم يتم التقاط أمر." else "تم التقاط الأمر: $spoken\nلم يتم تنفيذ أي إجراء تلقائياً في هذه النسخة."
        }
    }
}
