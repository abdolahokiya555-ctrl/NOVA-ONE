package com.novaone.agent

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityEvent

/**
 * User-enabled accessibility bridge for explicit NOVA commands.
 * It performs only a single requested navigation/scroll/tap operation.
 */
class NovaAccessibilityService : AccessibilityService() {
    companion object {
        @Volatile private var active: NovaAccessibilityService? = null

        fun execute(command: String): Boolean {
            val service = active ?: return false
            return service.performCommand(command)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        active = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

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
        if (active === this) active = null
        super.onDestroy()
    }
}
