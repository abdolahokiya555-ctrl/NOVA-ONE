package com.novaone.agent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo

/**
 * User-enabled accessibility actions.
 * No screen contents are recorded, uploaded, or retained.
 */
class NovaAccessibilityService : AccessibilityService() {
    companion object {
        @Volatile private var activeService: NovaAccessibilityService? = null

        fun isConnected(): Boolean = activeService != null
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

    override fun onServiceConnected() {
        super.onServiceConnected()
        activeService = this
    }

    override fun onAccessibilityEvent(event: android.view.accessibility.AccessibilityEvent?) {
        // Intentionally do not inspect, log, capture, or store app content.
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (activeService === this) activeService = null
        super.onDestroy()
    }

    private fun clickLabel(label: String): Boolean {
        val cleanLabel = label.trim()
        if (cleanLabel.isEmpty() || cleanLabel.length > 80) return false
        val root = rootInActiveWindow ?: return false
        val match = findLabel(root, cleanLabel) ?: return false
        var clickable: AccessibilityNodeInfo? = match
        repeat(6) {
            val candidate = clickable ?: return false
            if (candidate.isClickable && candidate.isEnabled && candidate.isVisibleToUser) {
                return candidate.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            clickable = candidate.parent
        }
        return false
    }

    private fun findLabel(node: AccessibilityNodeInfo, label: String): AccessibilityNodeInfo? {
        if (!node.isVisibleToUser) return null
        val nodeText = node.text?.toString()?.trim()
        val description = node.contentDescription?.toString()?.trim()
        if (nodeText.equals(label, ignoreCase = true) ||
            description.equals(label, ignoreCase = true)) return node

        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            val match = findLabel(child, label)
            if (match != null) return match
        }
        return null
    }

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
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }
}
