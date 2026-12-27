package com.novaone.agent

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * User-authorized Android UI bridge.
 *
 * The service is inert until the device owner enables it in Android Settings.
 * Every mutating operation also requires an explicit userConfirmed=true signal
 * from a visible NOVA-ONE interaction. There is no background command listener.
 */
class NovaAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Events are intentionally not forwarded to a cloud service or model.
        // The Android bridge inspects the active window only when a user action
        // explicitly requests it.
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    internal fun activePackageName(): String? =
        rootInActiveWindow?.packageName?.toString()

    /**
     * Copies visible accessibility labels and their screen bounds while the
     * window is live. No AccessibilityNodeInfo objects escape this method.
     */
    internal fun visibleTextSnapshot(expectedPackage: String? = null): List<ScreenTextElement> {
        val root = rootInActiveWindow ?: return emptyList()
        if (expectedPackage != null && root.packageName?.toString() != expectedPackage) return emptyList()
        val width = resources.displayMetrics.widthPixels.coerceAtLeast(1)
        val height = resources.displayMetrics.heightPixels.coerceAtLeast(1)
        val output = mutableListOf<ScreenTextElement>()
        val pending = ArrayDeque<AccessibilityNodeInfo>()
        pending.add(root)
        var visited = 0
        while (pending.isNotEmpty() && visited < 700 && output.size < 250) {
            val node = pending.removeLast()
            visited++
            if (node.isVisibleToUser) {
                val labels = listOf(
                    node.text?.toString(),
                    node.contentDescription?.toString(),
                    node.hintText?.toString()
                ).filterNotNull().map { it.trim() }.filter { it.isNotBlank() && it.length <= 300 }.distinct()
                if (labels.isNotEmpty()) {
                    val bounds = android.graphics.Rect()
                    node.getBoundsInScreen(bounds)
                    val left = (bounds.left * 1000 / width).coerceIn(0, 1000)
                    val top = (bounds.top * 1000 / height).coerceIn(0, 1000)
                    val right = (bounds.right * 1000 / width).coerceIn(left, 1000)
                    val bottom = (bounds.bottom * 1000 / height).coerceIn(top, 1000)
                    labels.forEach { label ->
                        if (output.size < 250) output += ScreenTextElement(
                            text = label,
                            x = left,
                            y = top,
                            width = right - left,
                            height = bottom - top,
                            source = "accessibility"
                        )
                    }
                }
            }
            for (index in 0 until node.childCount) {
                node.getChild(index)?.let(pending::add)
            }
        }
        return output
    }

    internal fun hasVisibleExactText(text: String, expectedPackage: String? = null): Boolean {
        if (text.isBlank() || text.length > 160) return false
        val root = rootInActiveWindow ?: return false
        if (expectedPackage != null && root.packageName?.toString() != expectedPackage) return false
        return findExactVisibleNodes(root, text).size == 1
    }

    private fun findExactVisibleNodes(root: AccessibilityNodeInfo, text: String): List<AccessibilityNodeInfo> {
        val matches = mutableListOf<AccessibilityNodeInfo>()
        val pending = ArrayDeque<AccessibilityNodeInfo>()
        pending.add(root)
        var visited = 0
        while (pending.isNotEmpty() && visited < 500) {
            val node = pending.removeLast()
            visited++
            val exact = node.text?.toString()?.trim() == text.trim() ||
                node.contentDescription?.toString()?.trim() == text.trim() ||
                node.hintText?.toString()?.trim() == text.trim()
            if (node.isVisibleToUser && exact) matches.add(node)
            for (index in 0 until node.childCount) {
                node.getChild(index)?.let(pending::add)
            }
        }
        return matches
    }

    internal fun clickExactVisibleText(
        text: String,
        userConfirmed: Boolean,
        expectedPackage: String? = null
    ): ActionResult {
        if (!userConfirmed) return ActionResult.DENIED_NOT_CONFIRMED
        if (text.isBlank() || text.length > 160) return ActionResult.INVALID_TARGET

        val root = rootInActiveWindow ?: return ActionResult.NO_ACTIVE_WINDOW
        if (expectedPackage != null && root.packageName?.toString() != expectedPackage) {
            return ActionResult.WRONG_APP
        }
        val matches = findExactVisibleNodes(root, text)
        if (matches.size != 1) return ActionResult.AMBIGUOUS_TARGET

        var target: AccessibilityNodeInfo? = matches.single()
        repeat(8) {
            val node = target ?: return@repeat
            if (node.isClickable) {
                return if (node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    ActionResult.SUCCESS
                } else {
                    ActionResult.ACTION_REJECTED
                }
            }
            target = node.parent
        }
        return ActionResult.NOT_CLICKABLE
    }

    internal fun setFocusedText(
        value: String,
        userConfirmed: Boolean,
        expectedPackage: String? = null
    ): ActionResult {
        if (!userConfirmed) return ActionResult.DENIED_NOT_CONFIRMED
        if (value.length > 4000) return ActionResult.INVALID_TARGET

        val root = rootInActiveWindow ?: return ActionResult.NO_ACTIVE_WINDOW
        if (expectedPackage != null && root.packageName?.toString() != expectedPackage) {
            return ActionResult.WRONG_APP
        }
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: return ActionResult.NO_FOCUSED_FIELD
        if (!focused.isEditable || focused.isPassword) return ActionResult.FIELD_NOT_ALLOWED

        val args = android.os.Bundle().apply {
            putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                value
            )
        }
        return if (focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            ActionResult.SUCCESS
        } else {
            ActionResult.ACTION_REJECTED
        }
    }

    internal fun scrollForward(userConfirmed: Boolean, expectedPackage: String? = null): ActionResult {
        if (!userConfirmed) return ActionResult.DENIED_NOT_CONFIRMED
        val root = rootInActiveWindow ?: return ActionResult.NO_ACTIVE_WINDOW
        if (expectedPackage != null && root.packageName?.toString() != expectedPackage) return ActionResult.WRONG_APP
        return if (root.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
            ActionResult.SUCCESS
        } else {
            ActionResult.ACTION_REJECTED
        }
    }

    enum class ActionResult {
        SUCCESS,
        DENIED_NOT_CONFIRMED,
        INVALID_TARGET,
        NO_ACTIVE_WINDOW,
        AMBIGUOUS_TARGET,
        NOT_CLICKABLE,
        NO_FOCUSED_FIELD,
        FIELD_NOT_ALLOWED,
        WRONG_APP,
        ACTION_REJECTED
    }

    companion object {
        @Volatile
        internal var instance: NovaAccessibilityService? = null
            private set
    }
}
