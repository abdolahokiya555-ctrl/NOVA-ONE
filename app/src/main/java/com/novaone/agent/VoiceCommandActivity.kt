package com.novaone.agent

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.widget.Toast
import java.util.Locale

/**
 * Launches Android's speech recognizer and returns the recognized command
 * to the enabled NOVA Accessibility Service. No audio is recorded by NOVA.
 */
class VoiceCommandActivity : Activity() {
    companion object {
        private const val REQUEST_SPEECH = 5102
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-MA")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "قول أمر NOVA")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        runCatching {
            startActivityForResult(intent, REQUEST_SPEECH)
        }.onFailure {
            Toast.makeText(this, "التعرف الصوتي غير متاح على الجهاز.", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    @Deprecated("Compatibility callback for Android speech recognizer")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_SPEECH) return

        if (resultCode == RESULT_OK) {
            val command = data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!command.isNullOrBlank()) {
                NovaAccessibilityService.submitVoiceCommand(command)
            } else {
                Toast.makeText(this, "ما تسمعش أمر واضح. حاول مرة أخرى.", Toast.LENGTH_SHORT).show()
            }
        }
        finish()
    }
}
