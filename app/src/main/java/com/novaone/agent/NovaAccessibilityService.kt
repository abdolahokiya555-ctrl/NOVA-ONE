package com.novaone.agent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.atomic.AtomicLong

/**
 * User-enabled accessibility controller with a small accessibility overlay.
 * The service does not capture, log, upload, or retain screen content.
 * It inspects visible labels only when the user explicitly requests a named tap.
 */
class NovaAccessibilityService : AccessibilityService() {
    companion object {
        @Volatile private var activeService: NovaAccessibilityService? = null

        fun isConnected(): Boolean = activeService != null
        fun screenRevision(): Long = activeService?.eventRevision?.get() ?: -1L
        fun activeWindowPackage(): String? =
            activeService?.rootInActiveWindow?.packageName?.toString()
        fun isLabelVisible(label: String): Boolean =
            activeService?.hasVisibleLabel(label) ?: false
        fun hasSafeFocusedField(): Boolean =
            activeService?.safeFocusedField() ?: false
        fun focusedTextEquals(value: String): Boolean =
            activeService?.focusedTextEquals(value) ?: false
        fun submitVoiceCommand(command: String) {
            val service = activeService ?: return
            if (command.isBlank() || command.length > 500) return
            service.mainHandler.postDelayed({
                if (activeService === service) service.executeUserCommand(command)
            }, 500L)
        }
        fun clickVisibleText(label: String): Boolean =
            activeService?.clickLabel(label) ?: false
        fun typeIntoFocusedField(value: String): Boolean =
            activeService?.typeFocusedField(value) ?: false
        fun scroll(direction: String): Boolean =
            activeService?.scrollScrollable(direction) ?: false
        fun swipe(direction: String): Boolean =
            activeService?.dispatchSwipe(direction) ?: false
        fun goBack(): Boolean =
            activeService?.performGlobalAction(GLOBAL_ACTION_BACK) ?: false
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val eventRevision = AtomicLong(0L)
    private val windows by lazy { getSystemService(Context.WINDOW_SERVICE) as WindowManager }
    private var bubble: TextView? = null
    private var commandPanel: LinearLayout? = null
    private var commandInput: EditText? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        activeService = this
        showFloatingBubble()
    }

    override fun onAccessibilityEvent(event: android.view.accessibility.AccessibilityEvent?) {
        // Count UI events only. Never read, log, capture, or retain their content.
        if (event != null) eventRevision.incrementAndGet()
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        hideCommandPanel()
        removeOverlay(bubble)
        bubble = null
        if (activeService === this) activeService = null
        super.onDestroy()
    }

    private fun showFloatingBubble() {
        if (bubble != null) return
        val view = TextView(this).apply {
            text = "N"
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(16, 24, 39))
            background = rounded(0xFF65D6C4.toInt(), 28)
            elevation = dp(8).toFloat()
            contentDescription = "فتح أوامر NOVA السريعة"
            setOnClickListener { showCommandPanel() }
        }
        val params = WindowManager.LayoutParams(
            dp(54),
            dp(54),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(12)
            y = dp(180)
        }
        runCatching { windows.addView(view, params) }
            .onSuccess { bubble = view }
            .onFailure {
                Toast.makeText(this, "تعذر عرض فقاعة NOVA فوق التطبيقات.", Toast.LENGTH_LONG).show()
            }
    }

    private fun showCommandPanel() {
        if (commandPanel != null) return
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = rounded(0xFF101827.toInt(), 20)
            elevation = dp(12).toFloat()
        }
        panel.addView(TextView(this).apply {
            text = "NOVA-ONE • تحكم سريع"
            textSize = 16f
            setTextColor(Color.WHITE)
        })
        panel.addView(TextView(this).apply {
            text = "اكتب الأمر أو استعمل ميكروفون لوحة المفاتيح للإملاء الصوتي."
            textSize = 11f
            setTextColor(0xFFB7C5D8.toInt())
            setPadding(0, dp(5), 0, dp(8))
        })
        val field = EditText(this).apply {
            hint = "مثال: اضغط على تسجيل الدخول"
            textSize = 14f
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF9BAAC0.toInt())
            setPadding(dp(10), dp(8), dp(10), dp(8))
            textDirection = View.TEXT_DIRECTION_RTL
            background = rounded(0xFF223149.toInt(), 12)
        }
        panel.addView(field)
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(8), 0, 0)
        }
        val close = Button(this).apply {
            text = "إغلاق"
            setOnClickListener { hideCommandPanel() }
        }
        val voice = Button(this).apply {
            text = "🎙"
            contentDescription = "إملاء أمر صوتياً"
            setOnClickListener {
                hideCommandPanel()
                runCatching {
                    startActivity(
                        Intent(this@NovaAccessibilityService, VoiceCommandActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }.onFailure {
                    Toast.makeText(this@NovaAccessibilityService, "التعرف الصوتي غير متاح على الجهاز.", Toast.LENGTH_LONG).show()
                }
            }
        }
        val execute = Button(this).apply {
            text = "تنفيذ"
            setOnClickListener {
                val command = field.text.toString().trim()
                if (command.isBlank()) {
                    field.error = "كتب الأمر أولاً"
                } else {
                    hideCommandPanel()
                    mainHandler.postDelayed({ executeUserCommand(command) }, 300L)
                }
            }
        }
        buttons.addView(close)
        buttons.addView(voice)
        buttons.addView(execute)
        panel.addView(buttons)

        val params = WindowManager.LayoutParams(
            dp(320),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(110)
        }
        runCatching { windows.addView(panel, params) }
            .onSuccess {
                commandPanel = panel
                commandInput = field
                field.requestFocus()
                mainHandler.postDelayed({
                    val keyboard = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                    keyboard.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT)
                }, 150L)
            }
            .onFailure {
                Toast.makeText(this, "تعذر فتح لوحة الأوامر السريعة.", Toast.LENGTH_LONG).show()
            }
    }

    private fun hideCommandPanel() {
        commandInput?.let { field ->
            runCatching {
                val keyboard = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                keyboard.hideSoftInputFromWindow(field.windowToken, 0)
            }
        }
        removeOverlay(commandPanel)
        commandPanel = null
        commandInput = null
    }

    private fun removeOverlay(view: View?) {
        if (view != null) runCatching { windows.removeView(view) }
    }

    private fun executeUserCommand(command: String) {
        val action = AndroidActionRouter.route(command)
        if (action == null) {
            Toast.makeText(this, "ما تعرفتش على الأمر. استعمل صيغة مباشرة مثل: اضغط على تسجيل الدخول.", Toast.LENGTH_LONG).show()
            return
        }

        when {
            action.startsWith("a11y:click:") -> {
                val target = action.substringAfter("a11y:click:")
                showActionResult(clickLabel(target), "تم إرسال أمر الضغط.")
            }
            action.startsWith("a11y:type:") -> {
                val value = action.substringAfter("a11y:type:")
                showActionResult(typeFocusedField(value), "تم إرسال النص إلى الحقل النشيط.")
            }
            action == "a11y:scroll:forward" ->
                showActionResult(scrollScrollable("forward"), "تم تمرير الشاشة لتحت.")
            action == "a11y:scroll:backward" ->
                showActionResult(scrollScrollable("backward"), "تم تمرير الشاشة لفوق.")
            action.startsWith("a11y:swipe:") ->
                showActionResult(dispatchSwipe(action.substringAfterLast(':')), "تم إرسال حركة السحب.")
            action == "a11y:back" ->
                showActionResult(performGlobalAction(GLOBAL_ACTION_BACK), "تم إرسال أمر الرجوع.")
            action.startsWith("settings:") -> openSettings(action)
            action.startsWith("app_search:") -> openInstalledApp(action.substringAfter("app_search:"))
            action.startsWith("app:") -> openKnownApp(action)
            else -> Toast.makeText(this, "هاد الأمر خارج لائحة الأوامر المتاحة.", Toast.LENGTH_LONG).show()
        }
    }

    private fun openKnownApp(action: String) {
        val intent = when (action) {
            "app:camera" -> Intent("android.media.action.IMAGE_CAPTURE")
            "app:dialer" -> Intent(Intent.ACTION_DIAL)
            else -> {
                val packageName = when (action) {
                    "app:youtube" -> "com.google.android.youtube"
                    "app:whatsapp" -> "com.whatsapp"
                    "app:instagram" -> "com.instagram.android"
                    "app:tiktok" -> "com.zhiliaoapp.musically"
                    "app:telegram" -> "org.telegram.messenger"
                    "app:chrome" -> "com.android.chrome"
                    else -> null
                }
                packageName?.let { packageManager.getLaunchIntentForPackage(it) }
            }
        }
        launchFromService(intent)
    }

    private fun openInstalledApp(name: String) {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val match = packageManager.queryIntentActivities(launcher, 0).firstOrNull {
            it.loadLabel(packageManager).toString().contains(name, ignoreCase = true)
        }
        val intent = match?.activityInfo?.packageName?.let {
            packageManager.getLaunchIntentForPackage(it)
        }
        launchFromService(intent)
    }

    private fun openSettings(action: String) {
        val intent = when (action) {
            "settings:wifi" -> Intent(Settings.ACTION_WIFI_SETTINGS)
            "settings:bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            "settings:sound" -> Intent(Settings.ACTION_SOUND_SETTINGS)
            "settings:display" -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
            "settings:main" -> Intent(Settings.ACTION_SETTINGS)
            else -> null
        }
        launchFromService(intent)
    }

    private fun launchFromService(intent: Intent?) {
        if (intent == null) {
            Toast.makeText(this, "التطبيق غير مثبت أو الصفحة غير متاحة.", Toast.LENGTH_LONG).show()
            return
        }
        runCatching {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        }.onFailure {
            Toast.makeText(this, "تعذر فتح التطبيق أو صفحة الإعدادات.", Toast.LENGTH_LONG).show()
        }
    }

    private fun showActionResult(success: Boolean, successMessage: String) {
        Toast.makeText(
            this,
            if (success) successMessage else "ما قدرش Android ينفذ الأمر في الشاشة الحالية.",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun hasVisibleLabel(label: String): Boolean {
        val clean = label.trim()
        if (clean.isEmpty() || clean.length > 120) return false
        val root = rootInActiveWindow ?: return false
        return containsLabel(root, clean)
    }

    private fun containsLabel(node: AccessibilityNodeInfo, label: String): Boolean {
        if (!node.isVisibleToUser) return false
        val nodeText = node.text?.toString()?.trim()
        val description = node.contentDescription?.toString()?.trim()
        if (nodeText.equals(label, ignoreCase = true) ||
            description.equals(label, ignoreCase = true)) return true
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            if (containsLabel(child, label)) return true
        }
        return false
    }

    private fun safeFocusedField(): Boolean {
        val root = rootInActiveWindow ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        return focused.isEditable && focused.isEnabled && !focused.isPassword
    }

    private fun focusedTextEquals(value: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        if (!focused.isEditable || !focused.isEnabled || focused.isPassword) return false
        return focused.text?.toString() == value
    }

    private fun clickLabel(label: String): Boolean {
        val cleanLabel = label.trim()
        if (cleanLabel.isEmpty() || cleanLabel.length > 80) return false
        val root = rootInActiveWindow ?: return false
        return clickMatchingLabel(root, cleanLabel)
    }

    private fun clickMatchingLabel(node: AccessibilityNodeInfo, label: String): Boolean {
        if (!node.isVisibleToUser) return false
        val nodeText = node.text?.toString()?.trim().orEmpty()
        val description = node.contentDescription?.toString()?.trim().orEmpty()
        val matches = normalizeVisibleText(nodeText) == normalizeVisibleText(label) ||
            normalizeVisibleText(description) == normalizeVisibleText(label)
        if (matches) {
            var candidate: AccessibilityNodeInfo? = node
            repeat(8) {
                val current = candidate ?: return@repeat
                if (current.isClickable && current.isEnabled && current.isVisibleToUser) {
                    if (current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
                }
                candidate = current.parent
            }
        }
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            if (clickMatchingLabel(child, label)) return true
        }
        return false
    }

    private fun normalizeVisibleText(value: String): String = value.lowercase()
        .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
        .replace('ى', 'ي').replace(Regex("\\s+"), " ").trim()

    private fun typeFocusedField(value: String): Boolean {
        if (value.isBlank() || value.length > 500) return false
        val root = rootInActiveWindow ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        if (!focused.isEditable || !focused.isEnabled || focused.isPassword) return false
        val arguments = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }
        return focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
    }

    private fun scrollScrollable(direction: String): Boolean {
        val action = when (direction) {
            "forward" -> AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            "backward" -> AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            else -> return false
        }
        val root = rootInActiveWindow ?: return false
        return scrollFirstScrollable(root, action)
    }

    private fun scrollFirstScrollable(node: AccessibilityNodeInfo, action: Int): Boolean {
        if (node.isVisibleToUser && node.isScrollable && node.isEnabled &&
            node.performAction(action)) return true
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            if (scrollFirstScrollable(child, action)) return true
        }
        return false
    }

    private fun dispatchSwipe(direction: String): Boolean {
        val width = resources.displayMetrics.widthPixels.toFloat()
        val height = resources.displayMetrics.heightPixels.toFloat()
        val centerX = width * 0.5f
        val centerY = height * 0.5f
        val path = Path()
        when (direction) {
            "up" -> {
                path.moveTo(centerX, height * 0.78f)
                path.lineTo(centerX, height * 0.28f)
            }
            "down" -> {
                path.moveTo(centerX, height * 0.28f)
                path.lineTo(centerX, height * 0.78f)
            }
            "left" -> {
                path.moveTo(width * 0.82f, centerY)
                path.lineTo(width * 0.22f, centerY)
            }
            "right" -> {
                path.moveTo(width * 0.22f, centerY)
                path.lineTo(width * 0.82f, centerY)
            }
            else -> return false
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 350L)
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun rounded(color: Int, radius: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
        }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
