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
import android.widget.TextView
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityEvent

/**
 * User-enabled accessibility bridge for explicit NOVA commands.
 * It performs only a single requested navigation/scroll/tap operation.
 */
class NovaAccessibilityService : AccessibilityService() {
    private var windowManager: WindowManager? = null
    private var floatingBubble: TextView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null

    companion object {
        @Volatile private var active: NovaAccessibilityService? = null

        fun execute(command: String): Boolean {
            val service = active ?: return false
            return service.performCommand(command)
        }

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

    /**
     * A single lightweight accessibility overlay. It does not poll the screen,
     * run animations, or inspect other apps while idle.
     */
    private fun toggleBubble() {
        if (floatingBubble != null) {
            removeBubble()
            return
        }
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val density = resources.displayMetrics.density
        val bubble = TextView(this).apply {
            text = "👩🏻‍💻"
            textSize = 27f
            gravity = Gravity.CENTER
            contentDescription = "NOVA assistant. Double tap to open."
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(37, 61, 91))
                setStroke((2 * density).toInt(), Color.rgb(101, 214, 196))
            }
            elevation = 8 * density
            isClickable = true
        }
        val params = WindowManager.LayoutParams(
            (58 * density).toInt(),
            (58 * density).toInt(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (12 * density).toInt()
            y = (180 * density).toInt()
        }

        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragged = false
        bubble.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = params.x
                    startY = params.y
                    dragged = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (kotlin.math.abs(dx) > 7 * density || kotlin.math.abs(dy) > 7 * density) dragged = true
                    if (dragged) {
                        params.x = startX + dx.toInt()
                        params.y = startY + dy.toInt()
                        runCatching { wm.updateViewLayout(view, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragged) {
                        val launch = Intent(this, MainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        }
                        runCatching { startActivity(launch) }
                    }
                    true
                }
                else -> true
            }
        }
        runCatching {
            wm.addView(bubble, params)
            windowManager = wm
            floatingBubble = bubble
            bubbleParams = params
        }
    }

    private fun removeBubble() {
        val bubble = floatingBubble ?: return
        runCatching { windowManager?.removeView(bubble) }
        floatingBubble = null
        bubbleParams = null
        windowManager = null
    }

    private fun performCommand(command: String): Boolean {
        return when (command) {
            "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
            "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
            "notifications" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            "quick_settings" -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
            "scroll_up" -> scrollFocused(forward = false)
            "scroll_down" -> scrollFocused(forward = true)
            else -> if (command.startsWith("tap:")) tapVisibleText(command.removePrefix("tap:")) else false
        }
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
                if (candidate.isClickable && candidate.isEnabled) {
                    return candidate.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                }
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
