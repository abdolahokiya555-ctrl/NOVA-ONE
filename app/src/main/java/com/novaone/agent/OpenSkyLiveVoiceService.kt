package com.novaone.agent

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/**
 * User-started foreground microphone service. A persistent notification exposes
 * the stop action; credentials are read from encrypted app preferences.
 */
class OpenSkyLiveVoiceService : Service() {
    companion object {
        const val ACTION_START = "com.novaone.agent.LIVE_VOICE_START"
        const val ACTION_STOP = "com.novaone.agent.LIVE_VOICE_STOP"
        const val ACTION_EVENT = "com.novaone.agent.LIVE_VOICE_EVENT"
        private const val CHANNEL = "nova_live_voice"
        private const val NOTIFICATION_ID = 9317
        const val EXTRA_KIND = "kind"
        const val EXTRA_TEXT = "text"

        fun start(context: Context) {
            val intent = Intent(context, OpenSkyLiveVoiceService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, OpenSkyLiveVoiceService::class.java))
        }
    }

    private var session: OpenSkyRealtimeSession? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSession()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> startSession()
            else -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_NOT_STICKY
    }

    private fun startSession() {
        if (session != null) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            publish("error", "إذن الميكروفون غير متاح.")
            stopSelf()
            return
        }
        val settings = runCatching { AiProviderConfigStore.load(this) }.getOrElse {
            publish("error", "تعذر قراءة إعدادات المزوّد المحفوظة.")
            stopSelf()
            return
        }
        if (!settings.provider.isLive) {
            publish("error", "اختَر OpenAI Realtime أو Gemini Live أو OpenRouter Realtime أولاً.")
            stopSelf()
            return
        }
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(
                    NOTIFICATION_ID,
                    notification(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification())
            }
            val active = OpenSkyRealtimeSession(settings, applicationContext) { kind, text -> publish(kind, text) }
            session = active
            active.start()
        } catch (_: Exception) {
            publish("error", "فشل بدء خدمة الصوت المباشر. تحقق من الميكروفون والمزوّد.")
            stopSession()
            stopSelf()
        }
    }

    private fun publish(kind: String, text: String) {
        sendBroadcast(
            Intent(ACTION_EVENT)
                .setPackage(packageName)
                .putExtra(EXTRA_KIND, kind)
                .putExtra(EXTRA_TEXT, text)
        )
        if (kind == "error" || kind == "stopped") {
            stopSession()
            stopSelf()
        }
    }

    private fun stopSession() {
        val current = session
        session = null
        runCatching { current?.stop() }
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onDestroy() {
        stopSession()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL,
                "الصوت المباشر • NOVA-ONE",
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = "إظهار أن بث الميكروفون إلى مزوّد الصوت المباشر نشط." }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun notification(): Notification {
        val stopIntent = PendingIntent.getService(
            this,
            9318,
            Intent(this, OpenSkyLiveVoiceService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL)
            else Notification.Builder(this)
        return builder
            .setContentTitle("NOVA-ONE • الصوت المباشر نشط")
            .setContentText("ميكروفون الهاتف يرسل PCM إلى مزوّد الذكاء الاصطناعي المحدد.")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "إيقاف البث", stopIntent).build())
            .build()
    }
}
