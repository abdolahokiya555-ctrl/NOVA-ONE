package com.novaone.agent

import android.accessibilityservice.AccessibilityService
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.widget.EditText
import android.widget.Toast
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import android.content.Context
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import android.util.Log
import androidx.webkit.WebViewAssetLoader
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.abs

/** User-enabled bridge. Actions are invoked only after the app's confirmation dialog. */
class NovaAccessibilityService : AccessibilityService() {
    private var windowManager: WindowManager? = null
    private var floatingRoot: FrameLayout? = null
    private var commandDialog: AlertDialog? = null
    private var savedInputNode: AccessibilityNodeInfo? = null
    private var avatarWebView: WebView? = null
    private var pendingAvatarState: String = "idle"

    companion object {
        @Volatile private var active: NovaAccessibilityService? = null
        fun execute(command: String): Boolean = active?.performCommand(command) ?: false
        fun toggleFloatingAssistant(): Boolean {
            val service = active ?: return false
            service.toggleBubble()
            return true
        }
        fun setAvatarState(state: String) { active?.updateAvatarState(state) }
    }

    override fun onServiceConnected() { super.onServiceConnected(); active = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    private fun openAssistant() {
        val launch = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra("nova_start_voice", true)
        }
        runCatching { startActivity(launch) }
    }

    private fun toggleBubble() {
        if (floatingRoot != null) { removeBubble(); return }
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val density = resources.displayMetrics.density
        val root = FrameLayout(this).apply { clipChildren = false; clipToPadding = false }
        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()
        val web = WebView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = false
            settings.allowFileAccess = false
            settings.allowFileAccessFromFileURLs = false
            settings.allowUniversalAccessFromFileURLs = false
            settings.allowContentAccess = false
            settings.setSupportZoom(false)
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(message: android.webkit.ConsoleMessage): Boolean {
                    Log.d("NOVA-Avatar", message.message())
                    return true
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?) =
                    request?.url?.let { assetLoader.shouldInterceptRequest(it) }
                        ?: super.shouldInterceptRequest(view, request)

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    updateAvatarState(pendingAvatarState)
                }

                override fun onReceivedError(
                    view: WebView?, request: WebResourceRequest?, error: android.webkit.WebResourceError?
                ) {
                    super.onReceivedError(view, request, error)
                    if (request?.isForMainFrame == true) {
                        Log.e("NOVA-Avatar", "Avatar page failed: " + error?.description)
                    }
                }
            }
            loadUrl("https://appassets.androidplatform.net/assets/nova_avatar.html")
        }
        avatarWebView = web
        root.addView(web, FrameLayout.LayoutParams((166 * density).toInt(), (218 * density).toInt(), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = (28 * density).toInt() })
        val handle = TextView(this).apply {
            text = "NOVA  ⋮"; textSize = 12f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding((12*density).toInt(), (5*density).toInt(), (12*density).toInt(), (5*density).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 16 * density; setColor(Color.rgb(37, 61, 91))
                setStroke((1.5*density).toInt(), Color.rgb(101, 214, 196))
            }
            elevation = 8 * density
        }
        root.addView(handle, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        val talkButton = TextView(this).apply {
            text = "تحدث مع NOVA"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(8, 25, 38))
            setPadding((14 * density).toInt(), (7 * density).toInt(), (14 * density).toInt(), (7 * density).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 18 * density
                setColor(Color.rgb(114, 229, 210))
            }
            elevation = 10 * density
            setOnClickListener { openAssistant() }
        }
        root.addView(talkButton, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply { bottomMargin = (3 * density).toInt() })
        val params = WindowManager.LayoutParams(
            (178 * density).toInt(), (286 * density).toInt(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = (8 * density).toInt(); y = (150 * density).toInt() }
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var dragged = false
        handle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = event.rawX; downY = event.rawY; startX = params.x; startY = params.y; dragged = false; true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX; val dy = event.rawY - downY
                    if (abs(dx) > 5*density || abs(dy) > 5*density) dragged = true
                    if (dragged) { params.x = startX + dx.toInt(); params.y = startY + dy.toInt(); runCatching { wm.updateViewLayout(root, params) } }
                    true
                }
                MotionEvent.ACTION_UP -> { if (!dragged) toggleCommandDialog(); true }
                else -> true
            }
        }
        runCatching { wm.addView(root, params); windowManager = wm; floatingRoot = root }
    }

    private fun toggleCommandDialog() {
        if (commandDialog?.isShowing == true) { commandDialog?.dismiss(); commandDialog = null; return }
        savedInputNode?.recycle()
        savedInputNode = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { AccessibilityNodeInfo.obtain(it) }
        val field = EditText(this).apply { hint = "مثال: افتح تطبيق YouTube أو مرر للأسفل"; setSingleLine(true); setTextColor(Color.BLACK) }
        val dialog = AlertDialog.Builder(this).setTitle("NOVA-ONE • أمر للهاتف").setView(field).setNegativeButton("إغلاق", null).setPositiveButton("تحليل", null).create()
        dialog.window?.setType(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)
        dialog.setOnDismissListener { if (commandDialog === dialog) commandDialog = null }
        dialog.show()
        commandDialog = dialog
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val text = field.text.toString().trim()
            if (text.isEmpty()) return@setOnClickListener
            val reply = AgentEngine.reply(text)
            val action = reply.action
            if (action == null) { Toast.makeText(this, reply.text, Toast.LENGTH_LONG).show(); return@setOnClickListener }
            dialog.dismiss()
            val confirm = AlertDialog.Builder(this).setTitle("تأكيد أمر NOVA").setMessage(reply.text + "\n\nواش تسمح بتنفيذ الأمر؟").setNegativeButton("إلغاء", null).setPositiveButton("تأكيد", null).create()
            confirm.window?.setType(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)
            confirm.show()
            confirm.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                confirm.dismiss()
                Handler(Looper.getMainLooper()).postDelayed({
                    val ok = performCommand(action)
                    Toast.makeText(this, if (ok) "تنفذ الأمر." else "تعذر التنفيذ. تأكد من فتح التطبيق الهدف وتفعيل الصلاحية.", Toast.LENGTH_LONG).show()
                    savedInputNode?.recycle()
                    savedInputNode = null
                }, 250)
            }
        }
    }
    private fun updateAvatarState(state: String) {
        pendingAvatarState = state.filter { it.isLetter() }.take(16).ifBlank { "idle" }
        floatingRoot?.post {
            avatarWebView?.evaluateJavascript("window.setNovaState && window.setNovaState('$pendingAvatarState')", null)
        }
    }

    private fun removeBubble() {
        val root = floatingRoot ?: return
        runCatching { (root.getChildAt(0) as? WebView)?.apply { stopLoading(); loadUrl("about:blank"); destroy() } }
        runCatching { windowManager?.removeView(root) }
        floatingRoot = null; windowManager = null; avatarWebView = null
    }

    private fun performCommand(command: String): Boolean = when {
        command == "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
        command == "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
        command == "recents" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        command == "notifications" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
        command == "quick_settings" -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        command == "power_dialog" -> performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)
        command == "wifi" -> openSystemPage(Intent(android.provider.Settings.ACTION_WIFI_SETTINGS))
        command == "bluetooth" -> openSystemPage(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS))
        command == "settings" -> openSystemPage(Intent(android.provider.Settings.ACTION_SETTINGS))
        command == "camera" -> openSystemPage(Intent("android.media.action.IMAGE_CAPTURE"))
        command == "lock_screen" -> if (android.os.Build.VERSION.SDK_INT >= 28) performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) else false
        command == "scroll_up" -> scrollFocused(forward = false)
        command == "scroll_down" -> scrollFocused(forward = true)
        command.startsWith("tap:") -> tapVisibleText(command.removePrefix("tap:"))
        command.startsWith("type:") -> setFocusedText(command.removePrefix("type:"))
        command.startsWith("launch:") -> launchAppByLabel(command.removePrefix("launch:"))
        else -> false
    }

    private fun openSystemPage(intent: Intent): Boolean = runCatching { intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(intent); true }.getOrDefault(false)

    private fun launchAppByLabel(rawLabel: String): Boolean {
        val label = rawLabel.trim()
        if (label.isEmpty()) return false
        val aliases = mapOf(
            "يوتيوب" to listOf("youtube", "com.google.android.youtube"),
            "youtube" to listOf("youtube", "com.google.android.youtube"),
            "واتساب" to listOf("whatsapp", "com.whatsapp"),
            "whatsapp" to listOf("whatsapp", "com.whatsapp"),
            "تيليجرام" to listOf("telegram", "org.telegram.messenger"),
            "telegram" to listOf("telegram", "org.telegram.messenger"),
            "كروم" to listOf("chrome", "com.android.chrome"),
            "chrome" to listOf("chrome", "com.android.chrome"),
            "فيسبوك" to listOf("facebook", "com.facebook.katana"),
            "انستغرام" to listOf("instagram", "com.instagram.android")
        )
        val searchTerms = aliases[label.lowercase()] ?: listOf(label)
        val pm = packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val matches = runCatching { pm.queryIntentActivities(launcher, 0) }.getOrDefault(emptyList())
        val match = searchTerms.firstNotNullOfOrNull { term -> matches.firstOrNull {
            it.loadLabel(pm).toString().equals(term, ignoreCase = true) ||
                it.activityInfo.packageName.equals(term, ignoreCase = true) ||
                it.activityInfo.packageName.contains(term, ignoreCase = true)
        } ?: matches.firstOrNull { it.loadLabel(pm).toString().contains(term, ignoreCase = true) } }
        val pkg = match?.activityInfo?.packageName ?: return false
        val intent = pm.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) ?: return false
        return runCatching { startActivity(intent); true }.getOrDefault(false)
    }

    private fun setFocusedText(value: String): Boolean {
        if (value.isEmpty()) return false
        val focused = savedInputNode ?: rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        if (!focused.isEditable || !focused.isEnabled) return false
        val args = android.os.Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value) }
        return focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun scrollFocused(forward: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = findScrollable(root) ?: root
        val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        return target.performAction(action)
    }

    private fun findScrollable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isScrollable) return node
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            val found = findScrollable(child)
            if (found != null) return found
        }
        return null
    }

    private fun tapVisibleText(label: String): Boolean {
        if (label.isBlank()) return false
        val root = rootInActiveWindow ?: return false
        val matches = root.findAccessibilityNodeInfosByText(label)
        for (node in matches) {
            var candidate: AccessibilityNodeInfo? = node
            while (candidate != null) {
                if (candidate.isClickable && candidate.isEnabled) return candidate.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                candidate = candidate.parent
            }
        }
        return false
    }

    override fun onDestroy() {
        commandDialog?.dismiss()
        commandDialog = null
        savedInputNode?.recycle()
        savedInputNode = null
        removeBubble()
        if (active === this) active = null
        super.onDestroy()
    }
}