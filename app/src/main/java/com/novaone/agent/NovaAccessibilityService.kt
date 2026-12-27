package com.novaone.agent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.widget.EditText
import android.widget.Toast
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Path
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.Display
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
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import androidx.webkit.WebViewAssetLoader
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.abs
import com.novaone.agent.device.accessibility.AccessibilityCommand
import com.novaone.agent.device.accessibility.AccessibilityOperationResult
import com.novaone.agent.device.accessibility.AccessibilityVerification
import com.novaone.agent.device.accessibility.GlobalAccessibilityAction
import com.novaone.agent.device.accessibility.AccessibilityWindowSnapshot
import com.novaone.agent.device.accessibility.AccessibilityTargetSnapshot
import com.novaone.agent.device.accessibility.PostconditionVerifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withTimeoutOrNull

/** User-enabled bridge. Actions are invoked only after the app's confirmation dialog. */
class NovaAccessibilityService : AccessibilityService() {
    private var windowManager: WindowManager? = null
    private var floatingRoot: FrameLayout? = null
    private var commandDialog: AlertDialog? = null
    private var avatarWebView: WebView? = null
    private var pendingAvatarState: String = "idle"

    companion object {
        @Volatile private var active: NovaAccessibilityService? = null
        suspend fun executeVerified(command: AccessibilityCommand): AccessibilityOperationResult? =
            active?.executeVerifiedCommand(command)
        suspend fun awaitForegroundPackage(packageName: String, timeoutMs: Long): AccessibilityOperationResult? =
            active?.awaitForegroundPackageInternal(packageName, timeoutMs)
        fun toggleFloatingAssistant(): Boolean {
            val service = active ?: return false
            service.toggleBubble()
            return true
        }
        fun setAvatarState(state: String) { active?.updateAvatarState(state) }
        suspend fun observeCurrentScreen(): Map<String, String>? = active?.observeScreenSnapshot()
    }

    override fun onServiceConnected() { super.onServiceConnected(); active = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    private fun openAssistant() {
        val launch = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra("nova_start_voice", true)
        }
        runLogged("launch assistant activity", false) { startActivity(launch); true }
    }

    private fun openAssistantWithCommand(command: String) {
        val launch = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra("nova_initial_command", command)
        }
        runLogged("route floating command to MainActivity", false) { startActivity(launch); true }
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
                    if (dragged) { params.x = startX + dx.toInt(); params.y = startY + dy.toInt(); runLogged("update floating assistant position", false) { wm.updateViewLayout(root, params); true } }
                    true
                }
                MotionEvent.ACTION_UP -> { if (!dragged) toggleCommandDialog(); true }
                else -> true
            }
        }
        runLogged("attach floating assistant window", false) { wm.addView(root, params); windowManager = wm; floatingRoot = root; true }
    }

    private fun toggleCommandDialog() {
        if (commandDialog?.isShowing == true) { commandDialog?.dismiss(); commandDialog = null; return }
        val field = EditText(this).apply {
            hint = "مثال: افتح تطبيق YouTube أو مرر للأسفل"
            setSingleLine(true)
            setTextColor(Color.BLACK)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("NOVA-ONE • أمر للهاتف")
            .setView(field)
            .setNegativeButton("إغلاق", null)
            .setPositiveButton("إرسال إلى NOVA", null)
            .create()
        dialog.window?.setType(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)
        dialog.setOnDismissListener { if (commandDialog === dialog) commandDialog = null }
        dialog.show()
        commandDialog = dialog
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val text = field.text.toString().trim()
            if (text.isEmpty()) return@setOnClickListener
            dialog.dismiss()
            openAssistantWithCommand(text)
        }
    }

    private suspend fun executeVerifiedCommand(command: AccessibilityCommand): AccessibilityOperationResult =
        withContext(Dispatchers.Main.immediate) {
            val startedAt = System.currentTimeMillis()
            try {
                val targetText = (command as? AccessibilityCommand.TapText)?.text
                val before = captureWindowSnapshot(targetText)
                    ?: return@withContext operationFailure(
                        AccessibilityVerification.FAILED,
                        "ACTIVE_WINDOW_UNAVAILABLE",
                        "Android did not expose a readable active window.",
                        true,
                        startedAt
                    )
                val accepted = when (command) {
                    is AccessibilityCommand.TapText -> performTap(command.text)
                    is AccessibilityCommand.TapPoint -> performTapPoint(command.x, command.y)
                    is AccessibilityCommand.Swipe -> performSwipe(command.startX, command.startY, command.endX, command.endY, command.durationMs)
                    is AccessibilityCommand.SetFocusedText -> performSetText(command.text)
                    is AccessibilityCommand.Scroll -> performScroll(command.forward)
                    is AccessibilityCommand.GlobalAction -> performGlobal(command.action)
                }
                if (!accepted) {
                    return@withContext operationFailure(
                        AccessibilityVerification.FAILED,
                        "ACCESSIBILITY_ACTION_REJECTED",
                        "Android rejected the accessibility action or its target was unavailable.",
                        true,
                        startedAt
                    )
                }

                val after = withTimeoutOrNull(1800L) {
                    while (true) {
                        delay(100L)
                        val snapshot = captureWindowSnapshot(targetText)
                        val decision = when (command) {
                            is AccessibilityCommand.TapText -> PostconditionVerifier.verifyClick(before, snapshot)
                            is AccessibilityCommand.SetFocusedText ->
                                PostconditionVerifier.verifyTypeText(before, snapshot, command.text)
                            is AccessibilityCommand.Scroll, is AccessibilityCommand.GlobalAction, is AccessibilityCommand.TapPoint, is AccessibilityCommand.Swipe ->
                                if (snapshot != null && (
                                    before.windowId != snapshot.windowId ||
                                    before.packageName != snapshot.packageName ||
                                    before.windowFingerprint != snapshot.windowFingerprint
                                )) com.novaone.agent.device.accessibility.PostconditionDecision(
                                    true, "WINDOW_STATE_CHANGED",
                                    "The active window state changed after the requested action.",
                                    mapOf("beforeWindowId" to before.windowId.toString(),
                                        "afterWindowId" to snapshot.windowId.toString(),
                                        "beforePackage" to before.packageName,
                                        "afterPackage" to snapshot.packageName)
                                ) else null
                        }
                        if (decision?.verified == true) return@withTimeoutOrNull snapshot
                    }
                    @Suppress("UNREACHABLE_CODE")
                    null
                }

                val decision = when (command) {
                    is AccessibilityCommand.TapText ->
                        PostconditionVerifier.verifyClick(before, after)
                    is AccessibilityCommand.SetFocusedText ->
                        PostconditionVerifier.verifyTypeText(before, after, command.text)
                    is AccessibilityCommand.Scroll, is AccessibilityCommand.GlobalAction, is AccessibilityCommand.TapPoint, is AccessibilityCommand.Swipe ->
                        if (after != null && (
                            before.windowId != after.windowId ||
                            before.packageName != after.packageName ||
                            before.windowFingerprint != after.windowFingerprint
                        )) com.novaone.agent.device.accessibility.PostconditionDecision(
                            true, "WINDOW_STATE_CHANGED",
                            "The active window state changed after the requested action.",
                            mapOf("beforeWindowId" to before.windowId.toString(),
                                "afterWindowId" to after.windowId.toString(),
                                "beforePackage" to before.packageName,
                                "afterPackage" to after.packageName)
                        ) else null
                }

                if (decision?.verified == true) {
                    AccessibilityOperationResult(
                        AccessibilityVerification.VERIFIED_SUCCESS,
                        decision.code,
                        decision.message,
                        true,
                        System.currentTimeMillis(),
                        decision.evidence + mapOf(
                            "beforeWindowId" to before.windowId.toString(),
                            "afterWindowId" to after!!.windowId.toString(),
                            "beforePackage" to before.packageName,
                            "afterPackage" to after.packageName
                        )
                    )
                } else {
                    AccessibilityOperationResult(
                        AccessibilityVerification.UNVERIFIED,
                        decision?.code ?: "ACTION_ACCEPTED_UNVERIFIED",
                        decision?.message ?: "Android accepted the action, but no reliable postcondition was observed.",
                        true,
                        System.currentTimeMillis(),
                        mapOf("beforeWindowId" to before.windowId.toString(),
                            "beforePackage" to before.packageName)
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: SecurityException) {
                operationFailure(
                    AccessibilityVerification.PERMISSION_REQUIRED,
                    "ACCESSIBILITY_SECURITY_EXCEPTION",
                    error.message ?: "Android denied the accessibility operation.",
                    true,
                    startedAt
                )
            } catch (error: Exception) {
                operationFailure(
                    AccessibilityVerification.FAILED,
                    "ACCESSIBILITY_EXECUTION_EXCEPTION",
                    error.message ?: error.javaClass.simpleName,
                    true,
                    startedAt
                )
            }
        }

    private fun performTap(text: String): Boolean {
        if (text.isBlank()) return false
        val root = rootInActiveWindow ?: return false
        val matches = root.findAccessibilityNodeInfosByText(text)
        for (match in matches) {
            var candidate: AccessibilityNodeInfo? = match
            while (candidate != null) {
                if (candidate.isClickable && candidate.isEnabled) {
                    if (candidate.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
                }
                candidate = candidate.parent
            }
        }
        return false
    }

    private fun performTapPoint(x: Float, y: Float): Boolean {
        if (x !in 0f..1f || y !in 0f..1f) return false
        val metrics = resources.displayMetrics
        val path = Path().apply {
            moveTo(x * metrics.widthPixels, y * metrics.heightPixels)
            lineTo(x * metrics.widthPixels + 1f, y * metrics.heightPixels + 1f)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 90L))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    private fun performSwipe(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long
    ): Boolean {
        if (listOf(startX, startY, endX, endY).any { it !in 0f..1f } || durationMs !in 100L..2000L) return false
        val metrics = resources.displayMetrics
        val path = Path().apply {
            moveTo(startX * metrics.widthPixels, startY * metrics.heightPixels)
            lineTo(endX * metrics.widthPixels, endY * metrics.heightPixels)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    private fun performSetText(value: String): Boolean {
        if (value.isEmpty()) return false
        val focused = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        if (!focused.isEditable || !focused.isEnabled) return false
        val args = android.os.Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }
        return focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun performScroll(forward: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = findScrollable(root) ?: return false
        val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        return target.performAction(action)
    }

    private fun performGlobal(action: GlobalAccessibilityAction): Boolean = when (action) {
        GlobalAccessibilityAction.BACK -> performGlobalAction(GLOBAL_ACTION_BACK)
        GlobalAccessibilityAction.HOME -> performGlobalAction(GLOBAL_ACTION_HOME)
        GlobalAccessibilityAction.RECENTS -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        GlobalAccessibilityAction.NOTIFICATIONS -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
        GlobalAccessibilityAction.QUICK_SETTINGS -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        GlobalAccessibilityAction.LOCK_SCREEN ->
            if (android.os.Build.VERSION.SDK_INT >= 28) performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) else false
        GlobalAccessibilityAction.POWER_DIALOG -> performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)
    }

    private suspend fun awaitForegroundPackageInternal(
        expectedPackage: String,
        timeoutMs: Long
    ): AccessibilityOperationResult = withContext(Dispatchers.Main.immediate) {
        if (expectedPackage.isBlank() || timeoutMs <= 0L) {
            return@withContext operationFailure(
                AccessibilityVerification.FAILED, "FOREGROUND_VERIFY_ARGUMENT_INVALID",
                "Expected package and timeout must be valid.", false, System.currentTimeMillis()
            )
        }
        val verified = withTimeoutOrNull(timeoutMs.coerceAtMost(8000L)) {
            while (true) {
                delay(100L)
                val actualPackage = rootInActiveWindow?.packageName?.toString()
                val decision = PostconditionVerifier.verifyOpenApp(expectedPackage, actualPackage)
                if (decision.verified) return@withTimeoutOrNull decision
            }
            @Suppress("UNREACHABLE_CODE")
            null
        }
        if (verified == null) {
            AccessibilityOperationResult(
                AccessibilityVerification.UNVERIFIED,
                "FOREGROUND_PACKAGE_NOT_VERIFIED",
                "The launch request was accepted, but the expected package did not become the readable active window before timeout.",
                true,
                System.currentTimeMillis(),
                mapOf("expectedPackage" to expectedPackage)
            )
        } else {
            AccessibilityOperationResult(
                AccessibilityVerification.VERIFIED_SUCCESS,
                verified.code,
                verified.message,
                true,
                System.currentTimeMillis(),
                verified.evidence
            )
        }
    }

    private fun operationFailure(
        verification: AccessibilityVerification,
        code: String,
        message: String,
        recoverable: Boolean,
        startedAt: Long
    ) = AccessibilityOperationResult(
        verification, code, message, recoverable, System.currentTimeMillis(),
        mapOf("startedAt" to startedAt.toString())
    )

    private suspend fun observeScreenSnapshot(): Map<String, String>? {
        val snapshot = snapshotCurrentScreen() ?: return null
        val screenshot = withTimeoutOrNull(5_000L) { captureScreenshotBase64() }
        return if (screenshot != null) {
            snapshot + mapOf("screenshotBase64" to screenshot, "screenshotMimeType" to "image/jpeg")
        } else {
            snapshot + mapOf("screenshotStatus" to "unavailable")
        }
    }

    private suspend fun captureScreenshotBase64(): String? {
        if (android.os.Build.VERSION.SDK_INT < 30) return null
        return kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
            val screenshotExecutor = Executors.newSingleThreadExecutor()
            continuation.invokeOnCancellation { screenshotExecutor.shutdownNow() }
            try {
                val callback = object : AccessibilityService.TakeScreenshotCallback {
                        override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                            val hardwareBuffer = screenshot.hardwareBuffer
                            try {
                                val hardwareBitmap = Bitmap.wrapHardwareBuffer(hardwareBuffer, screenshot.colorSpace)
                                val bitmap = hardwareBitmap?.copy(Bitmap.Config.ARGB_8888, false)
                                hardwareBitmap?.recycle()
                                if (bitmap == null) {
                                    if (continuation.isActive) continuation.resume(null)
                                    return
                                }
                                val scale = minOf(1f, 768f / bitmap.width, 768f / bitmap.height)
                                val outputBitmap = if (scale < 1f) {
                                    Bitmap.createScaledBitmap(
                                        bitmap,
                                        (bitmap.width * scale).toInt().coerceAtLeast(1),
                                        (bitmap.height * scale).toInt().coerceAtLeast(1),
                                        true
                                    ).also { bitmap.recycle() }
                                } else bitmap
                                val output = ByteArrayOutputStream()
                                val compressed = outputBitmap.compress(Bitmap.CompressFormat.JPEG, 55, output)
                                outputBitmap.recycle()
                                val encoded = if (compressed) Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP) else null
                                if (continuation.isActive) continuation.resume(encoded)
                            } catch (error: Exception) {
                                Log.w("NOVA-Accessibility", "Screen image conversion failed", error)
                                if (continuation.isActive) continuation.resume(null)
                            } finally {
                                hardwareBuffer.close()
                                screenshotExecutor.shutdown()
                            }
                        }

                        override fun onFailure(errorCode: Int) {
                            Log.w("NOVA-Accessibility", "Screen capture unavailable: $errorCode")
                            screenshotExecutor.shutdown()
                            if (continuation.isActive) continuation.resume(null)
                        }
                    }
                if (android.os.Build.VERSION.SDK_INT >= 34) {
                    val windowId = rootInActiveWindow?.windowId
                    if (windowId != null) takeScreenshotOfWindow(windowId, screenshotExecutor, callback)
                    else takeScreenshot(Display.DEFAULT_DISPLAY, screenshotExecutor, callback)
                } else {
                    takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, callback)
                }
            } catch (error: Exception) {
                screenshotExecutor.shutdownNow()
                Log.w("NOVA-Accessibility", "Screen capture request failed", error)
                if (continuation.isActive) continuation.resume(null)
            }
        }
    }

    private fun snapshotCurrentScreen(): Map<String, String>? {
        val root = rootInActiveWindow ?: return null
        val lines = mutableListOf<String>()
        fun walk(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > 18 || lines.size >= 90) return
            if (!node.isVisibleToUser) return
            val label = when {
                node.isPassword -> "[password field hidden]"
                node.isEditable -> "[editable field hidden]"
                else -> node.text?.toString()?.takeIf { it.isNotBlank() }
                    ?: node.contentDescription?.toString()?.takeIf { it.isNotBlank() }
            }
            if (!label.isNullOrBlank() && label != "[password field hidden]" && label != "[editable field hidden]") {
                val bounds = Rect()
                node.getBoundsInScreen(bounds)
                val boundsText = "${bounds.left},${bounds.top},${bounds.right},${bounds.bottom}"
                val role = node.className?.toString()?.substringAfterLast('.')?.take(32).orEmpty()
                val flags = buildList {
                    if (node.isClickable) add("clickable")
                    if (node.isScrollable) add("scrollable")
                    if (node.isEnabled) add("enabled")
                }.joinToString(",")
                val id = node.viewIdResourceName?.substringAfterLast('/')?.take(48).orEmpty()
                lines += "${lines.size + 1}. [${role}; ${flags}; id=${id}; bounds=${boundsText}] ${label.take(180)}"
            }
            for (index in 0 until node.childCount) {
                val child = node.getChild(index) ?: continue
                walk(child, depth + 1)
            }
        }
        walk(root, 0)
        return mapOf(
            "package" to root.packageName?.toString().orEmpty(),
            "windowId" to root.windowId.toString(),
            "screenWidthPx" to resources.displayMetrics.widthPixels.toString(),
            "screenHeightPx" to resources.displayMetrics.heightPixels.toString(),
            "visibleControls" to lines.joinToString("\n").take(7000)
        )
    }

    private fun captureWindowSnapshot(targetText: String? = null): AccessibilityWindowSnapshot? {
        val root = rootInActiveWindow ?: return null
        val fingerprint = buildString { appendNodeFingerprint(root, this, 0) }
        val focusedNode = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?.takeIf { it.isEditable }
        val focused = focusedNode?.text?.toString()
        val focusedIdentity = focusedNode?.let { node ->
            node.viewIdResourceName ?: run {
                val rect = android.graphics.Rect()
                node.getBoundsInScreen(rect)
                "${node.className}:${rect.left},${rect.top},${rect.right},${rect.bottom}"
            }
        }
        val target = targetText?.let { findClickableTargetSnapshot(root, it) }
        return AccessibilityWindowSnapshot(
            root.windowId,
            root.packageName?.toString().orEmpty(),
            fingerprint,
            focused,
            target,
            focusedIdentity
        )
    }

    private fun findClickableTargetSnapshot(
        root: AccessibilityNodeInfo,
        text: String
    ): AccessibilityTargetSnapshot? {
        val matches = root.findAccessibilityNodeInfosByText(text)
        for (match in matches) {
            var candidate: AccessibilityNodeInfo? = match
            while (candidate != null) {
                if (candidate.isClickable && candidate.isEnabled) {
                    val rect = android.graphics.Rect()
                    candidate.getBoundsInScreen(rect)
                    return AccessibilityTargetSnapshot(
                        candidate.viewIdResourceName,
                        candidate.text?.toString(),
                        candidate.contentDescription?.toString(),
                        candidate.isChecked,
                        candidate.isSelected,
                        candidate.isEnabled,
                        candidate.isVisibleToUser,
                        "${rect.left},${rect.top},${rect.right},${rect.bottom}"
                    )
                }
                candidate = candidate.parent
            }
        }
        return null
    }

    private fun appendNodeFingerprint(
        node: AccessibilityNodeInfo,
        output: StringBuilder,
        depth: Int
    ) {
        if (depth > 24 || output.length > 12000) return
        output.append(node.viewIdResourceName.orEmpty()).append('|')
        output.append(node.text?.toString().orEmpty()).append('|')
        output.append(node.contentDescription?.toString().orEmpty()).append('|')
        output.append(node.isSelected).append('|').append(node.isFocused).append(';')
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            appendNodeFingerprint(child, output, depth + 1)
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
        runLogged("destroy floating avatar WebView", Unit) {
            (root.getChildAt(0) as? WebView)?.apply { stopLoading(); loadUrl("about:blank"); destroy() }
            Unit
        }
        runLogged("remove floating assistant window", Unit) {
            windowManager?.removeView(root)
            Unit
        }
        floatingRoot = null; windowManager = null; avatarWebView = null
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

    private inline fun <T> runLogged(operation: String, fallback: T, block: () -> T): T {
        return try {
            block()
        } catch (error: Exception) {
            Log.e("NOVA-Accessibility", operation + " failed", error)
            fallback
        }
    }

    override fun onDestroy() {
        commandDialog?.dismiss()
        commandDialog = null
        removeBubble()
        if (active === this) active = null
        super.onDestroy()
    }
}