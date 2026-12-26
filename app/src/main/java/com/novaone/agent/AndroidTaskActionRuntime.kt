package com.novaone.agent

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.provider.Settings
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/**
 * Connects the validated task-plan engine to Android launch intents and the
 * user-enabled Accessibility service. A step is successful only after a
 * post-action state check; a successful dispatch alone is never enough.
 */
class AndroidTaskActionRuntime(
    private val activity: Activity
) : TaskActionRuntime {

    private data class LaunchTarget(val intent: Intent, val expectedPackage: String?)

    private val stateBeforeAction = ConcurrentHashMap<String, AccessibilityWindowState>()
    private val launchPackages = ConcurrentHashMap<String, String>()

    override suspend fun confirm(step: TaskStep): Boolean =
        suspendCancellableCoroutine { continuation ->
            if (activity.isFinishing || activity.isDestroyed) {
                continuation.resume(false)
                return@suspendCancellableCoroutine
            }
            val description = when (step.action) {
                DeviceAction.CLICK_LABEL ->
                    "سيتم الضغط على العنصر الذي يحمل النص: «${step.argument}» داخل التطبيق المفتوح."
                DeviceAction.SET_FOCUSED_TEXT ->
                    "سيتم إدخال النص في خانة الإدخال النشطة: «${step.argument}». لن تتم الكتابة في خانات كلمات المرور."
                DeviceAction.PRESS_IME_ACTION ->
                    "سيتم إرسال إجراء لوحة المفاتيح للخانة النشطة، مثل تنفيذ البحث. راجع التطبيق والخانة قبل الموافقة."
                else -> "السماح بتنفيذ الخطوة: ${step.title}؟"
            }
            val dialog = AlertDialog.Builder(activity)
                .setTitle("تأكيد إجراء NOVA")
                .setMessage(description)
                .setNegativeButton("إلغاء") { _, _ ->
                    if (continuation.isActive) continuation.resume(false)
                }
                .setPositiveButton("تأكيد") { _, _ ->
                    if (continuation.isActive) continuation.resume(true)
                }
                .setOnCancelListener {
                    if (continuation.isActive) continuation.resume(false)
                }
                .create()
            continuation.invokeOnCancellation { dialog.dismiss() }
            if (continuation.isActive) dialog.show()
        }

    override suspend fun checkPrecondition(step: TaskStep): RuntimeCheck {
        // App and Settings launches use Android intents and do not require Accessibility.
        // All screen-inspection and interaction actions still require the user-enabled service.
        if (step.action != DeviceAction.LAUNCH_APP && !NovaAccessibilityService.isConnected()) {
            return RuntimeCheck(false, "NOVA Accessibility service is not enabled")
        }
        return when (step.action) {
            DeviceAction.LAUNCH_APP -> {
                val target = resolveLaunchTarget(step.argument)
                RuntimeCheck(target != null, if (target != null) "Launch target is available" else "App or settings target is unavailable")
            }
            DeviceAction.INSPECT_WINDOW ->
                RuntimeCheck(!NovaAccessibilityService.activeWindowPackage().isNullOrBlank(), "No active accessible window")
            DeviceAction.CLICK_LABEL -> {
                val visible = waitUntil(2_500L) { NovaAccessibilityService.isLabelVisible(step.argument) }
                RuntimeCheck(visible, "Target label is not visible")
            }
            DeviceAction.SET_FOCUSED_TEXT,
            DeviceAction.PRESS_IME_ACTION -> {
                val ready = waitUntil(2_500L) { NovaAccessibilityService.hasSafeFocusedField() }
                RuntimeCheck(ready, "No safe editable field is focused")
            }
            DeviceAction.SCROLL_FORWARD,
            DeviceAction.SCROLL_BACKWARD,
            DeviceAction.SWIPE,
            DeviceAction.GO_BACK,
            DeviceAction.WAIT_FOR_STATE ->
                RuntimeCheck(true, "Accessibility service is ready")
        }
    }

    override suspend fun perform(step: TaskStep): RuntimeCheck {
        stateBeforeAction[step.id] = currentWindowState()
        val result = when (step.action) {
            DeviceAction.LAUNCH_APP -> {
                val target = resolveLaunchTarget(step.argument)
                if (target == null) {
                    RuntimeCheck(false, "Launch target could not be resolved")
                } else {
                    target.expectedPackage?.let { launchPackages[step.id] = it }
                    runCatching {
                        activity.startActivity(target.intent)
                        RuntimeCheck(true, "Android accepted the launch request")
                    }.getOrElse {
                        RuntimeCheck(false, "Android rejected the launch request: ${it.message ?: "unknown error"}")
                    }
                }
            }
            DeviceAction.INSPECT_WINDOW ->
                RuntimeCheck(!NovaAccessibilityService.activeWindowPackage().isNullOrBlank(), "Active window inspected")
            DeviceAction.CLICK_LABEL ->
                RuntimeCheck(
                    NovaAccessibilityService.clickVisibleText(step.argument),
                    "Click action was dispatched"
                )
            DeviceAction.SET_FOCUSED_TEXT ->
                RuntimeCheck(
                    NovaAccessibilityService.typeIntoFocusedField(step.argument),
                    "Text-entry action was dispatched"
                )
            DeviceAction.PRESS_IME_ACTION ->
                RuntimeCheck(
                    NovaAccessibilityService.pressImeAction(),
                    "IME submit action was dispatched"
                )
            DeviceAction.SCROLL_FORWARD ->
                RuntimeCheck(NovaAccessibilityService.scroll("forward"), "Forward scroll was dispatched")
            DeviceAction.SCROLL_BACKWARD ->
                RuntimeCheck(NovaAccessibilityService.scroll("backward"), "Backward scroll was dispatched")
            DeviceAction.SWIPE ->
                RuntimeCheck(NovaAccessibilityService.swipe(step.argument), "Swipe gesture was dispatched")
            DeviceAction.GO_BACK ->
                RuntimeCheck(NovaAccessibilityService.goBack(), "Back action was dispatched")
            DeviceAction.WAIT_FOR_STATE ->
                RuntimeCheck(true, "Waiting for requested state")
        }
        if (!result.succeeded) {
            stateBeforeAction.remove(step.id)
            launchPackages.remove(step.id)
        }
        return result
    }

    override suspend fun verify(step: TaskStep): RuntimeCheck {
        return try {
            when (step.action) {
            DeviceAction.INSPECT_WINDOW -> {
                val packageName = NovaAccessibilityService.activeWindowPackage()
                RuntimeCheck(!packageName.isNullOrBlank(), "Verified active window: ${packageName ?: "unavailable"}")
            }
            DeviceAction.WAIT_FOR_STATE -> {
                val condition = step.argument.removePrefix("text:")
                val found = waitUntil((step.timeoutMs / 2L).coerceAtLeast(1_000L)) {
                    if (step.argument.startsWith("text:")) {
                        NovaAccessibilityService.isLabelVisible(condition)
                    } else {
                        !NovaAccessibilityService.activeWindowPackage().isNullOrBlank()
                    }
                }
                RuntimeCheck(found, if (found) "Requested screen state is visible" else "Requested screen state did not appear")
            }
            DeviceAction.SET_FOCUSED_TEXT -> {
                val matches = waitUntil(2_500L) {
                    NovaAccessibilityService.focusedTextEquals(step.argument)
                }
                RuntimeCheck(matches, if (matches) "Focused field contains the requested text" else "Focused field does not contain the requested text")
            }
            DeviceAction.LAUNCH_APP -> {
                val expected = launchPackages[step.id]
                val opened = waitUntil((step.timeoutMs / 2L).coerceAtLeast(1_000L)) {
                    if (!NovaAccessibilityService.isConnected()) {
                        // Without Accessibility Android does not expose the foreground package.
                        // Losing this Activity's window focus is the strongest safe hand-off signal.
                        !activity.hasWindowFocus()
                    } else {
                        val active = NovaAccessibilityService.activeWindowPackage()
                        if (expected.isNullOrBlank()) {
                            hasSemanticWindowChange(step.id)
                        } else {
                            active == expected || active?.startsWith("$expected.") == true
                        }
                    }
                }
                val verified = NovaAccessibilityService.isConnected()
                RuntimeCheck(
                    opened,
                    when {
                        !opened -> "Launch was accepted but the target app hand-off was not observed"
                        verified -> "Target app/window became active"
                        else -> "Android handed off the launch and this Activity lost focus; foreground package verification requires Accessibility"
                    }
                )
            }
            DeviceAction.CLICK_LABEL,
            DeviceAction.SCROLL_FORWARD,
            DeviceAction.SCROLL_BACKWARD,
            DeviceAction.SWIPE,
            DeviceAction.GO_BACK,
            DeviceAction.PRESS_IME_ACTION -> {
                val changed = waitUntil((step.timeoutMs / 2L).coerceAtLeast(1_000L)) {
                    hasSemanticWindowChange(step.id)
                }
                RuntimeCheck(changed, if (changed) "Accessible window content or package changed after the action" else "Action was dispatched, but no semantic window change was observed")
            }
            }
        } finally {
            stateBeforeAction.remove(step.id)
            launchPackages.remove(step.id)
        }
    }



    private fun currentWindowState(): AccessibilityWindowState = AccessibilityWindowState(
        packageName = NovaAccessibilityService.activeWindowPackage(),
        fingerprint = NovaAccessibilityService.activeWindowFingerprint()
    )

    private fun hasSemanticWindowChange(stepId: String): Boolean {
        val before = stateBeforeAction[stepId] ?: return false
        return AccessibilityStateVerifier.hasChanged(before, currentWindowState())
    }

    private suspend fun waitUntil(timeoutMs: Long, condition: () -> Boolean): Boolean {
        val deadline = System.nanoTime() + timeoutMs.coerceIn(1_000L, 60_000L) * 1_000_000L
        while (System.nanoTime() < deadline) {
            if (condition()) return true
            delay(100L)
        }
        return condition()
    }

    private fun resolveLaunchTarget(raw: String): LaunchTarget? {
        val command = raw.trim()
        if (command.isEmpty() || command.length > 128) return null

        val intent: Intent
        var expectedPackage: String? = null
        when {
            command.startsWith("settings:") -> {
                intent = when (command) {
                    "settings:wifi" -> Intent(Settings.ACTION_WIFI_SETTINGS)
                    "settings:bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                    "settings:sound" -> Intent(Settings.ACTION_SOUND_SETTINGS)
                    "settings:display" -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
                    "settings:main" -> Intent(Settings.ACTION_SETTINGS)
                    else -> return null
                }
                expectedPackage = "com.android.settings"
            }
            command.startsWith("app_search:") -> {
                val query = command.substringAfter("app_search:").trim()
                if (query.isEmpty()) return null
                val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val matches = activity.packageManager.queryIntentActivities(launcher, 0)
                val labels = matches.map { info ->
                    info.loadLabel(activity.packageManager).toString() to info.activityInfo.packageName
                }
                val exact = labels.filter { it.first.equals(query, ignoreCase = true) }
                val prefix = labels.filter { it.first.startsWith(query, ignoreCase = true) }
                val contains = labels.filter { it.first.contains(query, ignoreCase = true) }
                val candidates = when {
                    exact.size == 1 -> exact
                    exact.isNotEmpty() -> return null
                    prefix.size == 1 -> prefix
                    prefix.isNotEmpty() -> return null
                    contains.size == 1 -> contains
                    else -> return null
                }
                expectedPackage = candidates.single().second
                intent = activity.packageManager.getLaunchIntentForPackage(expectedPackage!!) ?: return null
            }
            command.startsWith("app:") -> {
                val key = command.substringAfter("app:")
                intent = when (key) {
                    "camera" -> Intent("android.media.action.IMAGE_CAPTURE")
                    "dialer" -> Intent(Intent.ACTION_DIAL)
                    "youtube" -> appIntent("com.google.android.youtube")?.also { expectedPackage = "com.google.android.youtube" } ?: return null
                    "whatsapp" -> appIntent("com.whatsapp")?.also { expectedPackage = "com.whatsapp" } ?: return null
                    "instagram" -> appIntent("com.instagram.android")?.also { expectedPackage = "com.instagram.android" } ?: return null
                    "tiktok" -> appIntent("com.zhiliaoapp.musically")?.also { expectedPackage = "com.zhiliaoapp.musically" } ?: return null
                    "telegram" -> appIntent("org.telegram.messenger")?.also { expectedPackage = "org.telegram.messenger" } ?: return null
                    "chrome" -> appIntent("com.android.chrome")?.also { expectedPackage = "com.android.chrome" } ?: return null
                    else -> return null
                }
                if (key == "camera" || key == "dialer") {
                    expectedPackage = activity.packageManager.resolveActivity(intent, 0)?.activityInfo?.packageName
                }
            }
            else -> return null
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return LaunchTarget(intent, expectedPackage)
    }

    private fun appIntent(packageName: String): Intent? =
        activity.packageManager.getLaunchIntentForPackage(packageName)
}
