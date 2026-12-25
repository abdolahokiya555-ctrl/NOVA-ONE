package com.novaone.agent

import android.accessibilityservice.AccessibilityService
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
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.abs

/**
 * User-enabled accessibility bridge for explicit NOVA commands.
 * The avatar is rendered only while the user has enabled the floating assistant.
 */
class NovaAccessibilityService : AccessibilityService() {
    private var windowManager: WindowManager? = null
    private var floatingRoot: FrameLayout? = null
    private var bubbleParams: WindowManager.LayoutParams? = null

    companion object {
        @Volatile private var active: NovaAccessibilityService? = null
        fun execute(command: String): Boolean = active?.performCommand(command) ?: false
        fun toggleFloatingAssistant(): Boolean {
            val service = active ?: return false
            service.toggleBubble()
            return true
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        active = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    private fun toggleBubble() {
        if (floatingRoot != null) {
            removeBubble()
            return
        }
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val density = resources.displayMetrics.density
        val root = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
                cornerRadius = 18 * density
            }
            clipChildren = false
            clipToPadding = false
        }
        val web = WebView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = false
            settings.allowFileAccess = true
            settings.allowContentAccess = false
            settings.setSupportZoom(false)
            webChromeClient = WebChromeClient()
            webViewClient = WebViewClient()
            addJavascriptInterface(AvatarBridge(), "NovaBridge")
            loadUrl("file:///android_asset/nova_avatar.html")
        }
        root.addView(web, FrameLayout.LayoutParams(
            (166 * density).toInt(), (218 * density).toInt(), Gravity.CENTER
        ))
        val handle = TextView(this).apply {
            text = "NOVA  ⋮"
            textSize = 12f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding((12*density).toInt(), (5*density).toInt(), (12*density).toInt(), (5*density).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 16 * density
                setColor(Color.rgb(37, 61, 91))
                setStroke((1.5*density).toInt(), Color.rgb(101, 214, 196))
            }
            elevation = 8 * density
            isClickable = true
            setOnClickListener {
                val launch = Intent(this@NovaAccessibilityService, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                runCatching { startActivity(launch) }
            }
        }
        val handleParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL
        )
        root.addView(handle, handleParams)

        val params = WindowManager.LayoutParams(
            (178 * density).toInt(), (246 * density).toInt(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (8 * density).toInt()
            y = (150 * density).toInt()
        }
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragged = false
        handle.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY
                    startX = params.x; startY = params.y
                    dragged = false
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX; val dy = event.rawY - downY
                    if (abs(dx) > 5*density || abs(dy) > 5*density) dragged = true
                    if (dragged) {
                        params.x = startX + dx.toInt()
                        params.y = startY + dy.toInt()
                        runCatching { wm.updateViewLayout(root, params) }
                    }
                    dragged
                }
                MotionEvent.ACTION_UP -> dragged
                else -> false
            }
        }
        runCatching {
            wm.addView(root, params)
            windowManager = wm
            floatingRoot = root
            bubbleParams = params
        }
    }

    private inner class AvatarBridge {
        @JavascriptInterface fun openAssistant() {
            val launch = Intent(this@NovaAccessibilityService, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            runCatching { startActivity(launch) }
        }
    }

    private fun removeBubble() {
        val root = floatingRoot ?: return
        runCatching { (root.getChildAt(0) as? WebView)?.apply { stopLoading(); loadUrl("about:blank"); destroy() } }
        runCatching { windowManager?.removeView(root) }
        floatingRoot = null
        bubbleParams = null
        windowManager = null
    }

    private fun performCommand(command: String): Boolean = when (command) {
        "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
        "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
        "notifications" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
        "quick_settings" -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        "scroll_up" -> scrollFocused(forward = false)
        "scroll_down" -> scrollFocused(forward = true)
        else -> if (command.startsWith("tap:")) tapVisibleText(command.removePrefix("tap:")) else false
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
        removeBubble()
        if (active === this) active = null
        super.onDestroy()
    }
}