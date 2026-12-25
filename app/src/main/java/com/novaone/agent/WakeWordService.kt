package com.novaone.agent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Local-only wake-word listener. It never uploads microphone samples.
 * The service must be started by the user from the visible activity.
 */
class WakeWordService : Service() {
    companion object {
        const val ACTION_START = "com.novaone.agent.WAKE_START"
        const val ACTION_RESUME = "com.novaone.agent.WAKE_RESUME"
        const val ACTION_STOP = "com.novaone.agent.WAKE_STOP"
        const val ACTION_DETECTED = "com.novaone.agent.WAKE_DETECTED"
        const val EXTRA_WAKE = "wake_detected"
        private const val CHANNEL_ID = "nova_wake_word"
        private const val NOTIFICATION_ID = 7204
        private const val TAG = "NOVA-WakeWord"
        private const val SAMPLE_RATE = 16000
        private const val MODEL_DIR = "sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01"
        private const val MODEL_URL =
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/kws-models/sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01.tar.bz2"
    }

    private val running = AtomicBoolean(false)
    @Volatile private var recorder: AudioRecord? = null
    @Volatile private var worker: Thread? = null
    @Volatile private var spotter: KeywordSpotter? = null
    @Volatile private var activeStream: com.k2fsa.sherpa.onnx.OnlineStream? = null
    @Volatile private var modelReady = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                getSharedPreferences("nova_voice_settings", MODE_PRIVATE)
                    .edit().putBoolean("wake_enabled", false).apply()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RESUME, ACTION_START, null -> {
                showForegroundNotification("NOVA كيتسنى كلمة التنبيه")
                startDetector()
            }
        }
        return START_STICKY
    }

    private fun showForegroundNotification(message: String) {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            action = ACTION_DETECTED
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this, 7205, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPending = PendingIntent.getService(
            this, 7206, Intent(this, WakeWordService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("NOVA Voice Agent")
            .setContentText(message)
            .setContentIntent(openPending)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_media_pause), "إيقاف الاستماع", stopPending).build())
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "NOVA wake word",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "إشعار دائم عند تفعيل الاستماع لكلمة NOVA"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    @Synchronized
    private fun startDetector() {
        if (running.get()) return
        if (worker?.isAlive == true) return
        running.set(true)
        worker = Thread({
            var audio: AudioRecord? = null
            var stream: com.k2fsa.sherpa.onnx.OnlineStream? = null
            var wakeDetected = false
            try {
                if (!modelReady) {
                    updateNotification("جاري تجهيز محرك كلمة NOVA لأول مرة")
                    ensureModelFiles()
                    if (!running.get()) return@Thread
                    val dir = File(filesDir, MODEL_DIR)
                    val featureConfig = FeatureConfig.builder()
                        .setSampleRate(SAMPLE_RATE)
                        .setFeatureDim(80)
                        .build()
                    val transducer = OnlineTransducerModelConfig.builder()
                        .setEncoder(File(dir, "encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx").absolutePath)
                        .setDecoder(File(dir, "decoder-epoch-12-avg-2-chunk-16-left-64.onnx").absolutePath)
                        .setJoiner(File(dir, "joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx").absolutePath)
                        .build()
                    val modelConfig = OnlineModelConfig.builder()
                        .setTransducer(transducer)
                        .setTokens(File(dir, "tokens.txt").absolutePath)
                        .setNumThreads(1)
                        .setProvider("cpu")
                        .setModelType("zipformer2")
                        .build()
                    val keywordsFile = File(dir, "keywords.txt")
                    if (!keywordsFile.exists()) {
                        keywordsFile.writeText("NOVA 1.0\\n")
                    }
                    val config = KeywordSpotterConfig.builder()
                        .setFeatureConfig(featureConfig)
                        .setOnlineModelConfig(modelConfig)
                        .setKeywordsFile(keywordsFile.absolutePath)
                        .setKeywordsThreshold(0.25f)
                        .build()
                    spotter = KeywordSpotter(config)
                    modelReady = true
                }
                if (!running.get()) return@Thread

                val kws = checkNotNull(spotter)
                stream = kws.createStream("NOVA")
                activeStream = stream
                val minBytes = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                check(minBytes > 0) { "تعذر إعداد تسجيل الصوت على هذا الهاتف." }
                val audioBufferBytes = maxOf(minBytes * 2, SAMPLE_RATE * 2)
                audio = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    audioBufferBytes
                )
                check(audio?.state == AudioRecord.STATE_INITIALIZED) {
                    "أندرويد ما قدرش يفتح الميكروفون. تحقق من الإذن أو من استعمال تطبيق آخر له."
                }
                recorder = audio
                audio?.startRecording()
                updateNotification("الميكروفون نشيط محلياً • كنستنى NOVA")

                // 100 ms chunks keep latency reasonable without busy polling.
                val pcm = ShortArray(1600)
                while (running.get()) {
                    val count = audio?.read(pcm, 0, pcm.size) ?: break
                    if (count <= 0) continue
                    val samples = FloatArray(count) { index -> pcm[index] / 32768.0f }
                    stream?.acceptWaveform(samples, SAMPLE_RATE)
                    while (stream != null && kws.isReady(stream!!)) {
                        kws.decode(stream!!)
                        val detected = kws.getResult(stream!!).keyword
                        if (detected.contains("NOVA", ignoreCase = true)) {
                            wakeDetected = true
                            running.set(false)
                            break
                        }
                    }
                }
            } catch (error: Exception) {
                if (running.get()) {
                    Log.e(TAG, "Wake-word listener stopped", error)
                    updateNotification("توقف الاستماع: ${error.message ?: "خطأ غير معروف"}")
                }
                running.set(false)
            } finally {
                // Release the microphone before handing control to speech recognition.
                runCatching { audio?.stop() }
                runCatching { audio?.release() }
                recorder = null
                runCatching { stream?.release() }
                activeStream = null
            }
            if (wakeDetected) {
                updateNotification("سمعت NOVA • كنستنى الأمر الصوتي")
                sendBroadcast(Intent(ACTION_DETECTED).setPackage(packageName))
            }
        }, "NOVA-WakeWord").apply {
            priority = Thread.NORM_PRIORITY
            start()
        }
    }

    private fun ensureModelFiles() {
        val dir = File(filesDir, MODEL_DIR)
        val required = listOf(
            "encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
            "decoder-epoch-12-avg-2-chunk-16-left-64.onnx",
            "joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
            "tokens.txt",
            "bpe.model"
        )
        if (required.all { File(dir, it).isFile && File(dir, it).length() > 1000L }) return

        dir.mkdirs()
        val archive = File(cacheDir, "nova-kws-model.tar.bz2")
        archive.delete()
        val connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 25_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "NOVA-ONE-Android")
        }
        try {
            connection.connect()
            val status = connection.responseCode
            check(status in 200..299) { "تعذر تنزيل محرك التنبيه (HTTP $status)." }
            connection.inputStream.use { input ->
                FileOutputStream(archive).use { output ->
                    input.copyTo(output, 64 * 1024)
                    output.fd.sync()
                }
            }
            check(archive.length() > 5L * 1024L * 1024L) {
                "ملف محرك التنبيه ناقص. تحقق من الإنترنت وأعد المحاولة."
            }
        } finally {
            connection.disconnect()
        }

        BZip2CompressorInputStream(BufferedInputStream(archive.inputStream())).use { bz ->
            TarArchiveInputStream(bz).use { tar ->
                var entry = tar.nextTarEntry
                val buffer = ByteArray(64 * 1024)
                while (entry != null) {
                    val name = entry.name.substringAfterLast('/')
                    if (!entry.isDirectory && name in required) {
                        val target = File(dir, name)
                        FileOutputStream(target).use { output ->
                            while (true) {
                                val count = tar.read(buffer)
                                if (count < 0) break
                                output.write(buffer, 0, count)
                            }
                            output.fd.sync()
                        }
                    }
                    entry = tar.nextTarEntry
                }
            }
        }
        archive.delete()
        check(required.all { File(dir, it).isFile && File(dir, it).length() > 1000L }) {
            "بعض ملفات محرك NOVA ناقصة بعد فك الضغط."
        }
    }

    private fun updateNotification(message: String) {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            action = ACTION_DETECTED
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            this, 7205, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPending = PendingIntent.getService(
            this, 7206, Intent(this, WakeWordService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("NOVA Voice Agent")
            .setContentText(message)
            .setContentIntent(pending)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_media_pause), "إيقاف الاستماع", stopPending).build())
            .build()
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
    }

    override fun onDestroy() {
        running.set(false)
        runCatching { recorder?.stop() }
        runCatching { worker?.join(1200) }
        recorder?.release()
        recorder = null
        activeStream = null
        if (worker?.isAlive != true) {
            runCatching { spotter?.release() }
            spotter = null
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
