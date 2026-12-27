package com.novaone.agent.executor

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import com.novaone.agent.device.accessibility.AccessibilityCommand
import com.novaone.agent.device.accessibility.AccessibilityController
import com.novaone.agent.device.accessibility.AccessibilityVerification
import com.novaone.agent.device.accessibility.GlobalAccessibilityAction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class DefaultActionExecutor(
    context: Context,
    private val accessibility: AccessibilityController,
    private val telemetry: ExecutionTelemetrySink = FileExecutionTelemetrySink(context.applicationContext)
) : ActionExecutor {
    companion object { private val executionMutex = Mutex() }

    private val appContext = context.applicationContext
    private val packageManager: PackageManager = appContext.packageManager

    override suspend fun execute(command: NovaCommand): ActionResult =
        executionMutex.withLock {
            val startedAt = System.currentTimeMillis()
            val result = executeLocked(command)
            val completedAt = System.currentTimeMillis()
            val source = if (command.action == NovaAction.OPEN_APP || command.action == NovaAction.OPEN_URL || command.action == NovaAction.OPEN_SYSTEM_PAGE)
                "ANDROID_INTENT" else "ACCESSIBILITY"
            try {
                telemetry.record(
                    ExecutionTelemetryEvent(
                        command.commandId,
                        command.action,
                        source,
                        result.status,
                        result.code,
                        startedAt,
                        completedAt
                    )
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                ExecutionTelemetryFailureLogger.log(error)
            }
            result
        }

    private suspend fun executeLocked(command: NovaCommand): ActionResult {
        if (command.requiresConfirmation) {
            return result(command, ActionStatus.CONFIRMATION_REQUIRED, "USER_CONFIRMATION_REQUIRED",
                "This command requires explicit user confirmation before execution.", true)
        }
        return try {
            when (command.action) {
                NovaAction.OPEN_APP -> openApp(command)
                NovaAction.OPEN_URL -> openUrl(command)
                NovaAction.OPEN_SYSTEM_PAGE -> openSystemPage(command)
                NovaAction.ACCESSIBILITY_TAP -> accessibilityAction(command, AccessibilityCommand.TapText(command.params["text"].orEmpty()))
                NovaAction.ACCESSIBILITY_TAP_POINT -> accessibilityAction(command, AccessibilityCommand.TapPoint(command.params["x"]?.toFloatOrNull() ?: -1f, command.params["y"]?.toFloatOrNull() ?: -1f))
                NovaAction.ACCESSIBILITY_SWIPE -> accessibilityAction(command, AccessibilityCommand.Swipe(
                    command.params["start_x"]?.toFloatOrNull() ?: -1f,
                    command.params["start_y"]?.toFloatOrNull() ?: -1f,
                    command.params["end_x"]?.toFloatOrNull() ?: -1f,
                    command.params["end_y"]?.toFloatOrNull() ?: -1f,
                    command.params["duration_ms"]?.toLongOrNull() ?: 450L
                ))
                NovaAction.ACCESSIBILITY_TYPE -> accessibilityAction(command, AccessibilityCommand.SetFocusedText(command.params["text"].orEmpty()))
                NovaAction.ACCESSIBILITY_SCROLL_FORWARD -> accessibilityAction(command, AccessibilityCommand.Scroll(true))
                NovaAction.ACCESSIBILITY_SCROLL_BACKWARD -> accessibilityAction(command, AccessibilityCommand.Scroll(false))
                NovaAction.GLOBAL_BACK -> globalAction(command, GlobalAccessibilityAction.BACK)
                NovaAction.GLOBAL_HOME -> globalAction(command, GlobalAccessibilityAction.HOME)
                NovaAction.GLOBAL_RECENTS -> globalAction(command, GlobalAccessibilityAction.RECENTS)
                NovaAction.GLOBAL_NOTIFICATIONS -> globalAction(command, GlobalAccessibilityAction.NOTIFICATIONS)
                NovaAction.GLOBAL_QUICK_SETTINGS -> globalAction(command, GlobalAccessibilityAction.QUICK_SETTINGS)
                NovaAction.GLOBAL_LOCK_SCREEN -> globalAction(command, GlobalAccessibilityAction.LOCK_SCREEN)
                NovaAction.GLOBAL_POWER_DIALOG -> globalAction(command, GlobalAccessibilityAction.POWER_DIALOG)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: SecurityException) {
            result(command, ActionStatus.PERMISSION_REQUIRED, "PERMISSION_DENIED",
                error.message ?: "Android denied the requested operation.", true)
        } catch (error: Exception) {
            result(command, ActionStatus.FAILED, "EXECUTION_EXCEPTION",
                error.message ?: error.javaClass.simpleName, true)
        }
    }

    private suspend fun openApp(command: NovaCommand): ActionResult {
        val launch = withContext(Dispatchers.IO) {
            val packageName = command.params["package"]?.trim().orEmpty()
            val label = command.params["label"]?.trim().orEmpty()
            if (packageName.isBlank() && label.isBlank()) {
                return@withContext null to result(
                    command, ActionStatus.FAILED, "APP_IDENTIFIER_MISSING",
                    "Provide an app package name or launcher label.", true
                )
            }
            val intent = if (packageName.isNotBlank()) packageManager.getLaunchIntentForPackage(packageName)
                else findLaunchIntentByLabel(label)
            if (intent == null) {
                return@withContext null to result(
                    command, ActionStatus.FAILED, "APP_NOT_FOUND",
                    "No launchable application matched the requested identifier.", true
                )
            }
            val expectedPackage = intent.component?.packageName ?: packageName
            if (expectedPackage.isBlank()) {
                return@withContext null to result(
                    command, ActionStatus.FAILED, "APP_PACKAGE_UNRESOLVED",
                    "The launch intent did not expose a target package.", true
                )
            }
            try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                appContext.startActivity(intent)
                expectedPackage to null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: SecurityException) {
                null to result(command, ActionStatus.PERMISSION_REQUIRED, "APP_LAUNCH_PERMISSION_DENIED",
                    error.message ?: "Android denied launching this application.", true)
            } catch (error: Exception) {
                null to result(command, ActionStatus.FAILED, "APP_LAUNCH_FAILED",
                    error.message ?: error.javaClass.simpleName, true)
            }
        }
        val expectedPackage = launch.first
        val immediateFailure = launch.second
        if (immediateFailure != null) return immediateFailure
        if (expectedPackage == null) {
            return result(command, ActionStatus.FAILED, "APP_PACKAGE_UNRESOLVED",
                "The requested application package could not be resolved.", true)
        }
        val verification = accessibility.awaitForegroundPackage(expectedPackage, 2500L)
        val status = when (verification.verification) {
            AccessibilityVerification.VERIFIED_SUCCESS -> ActionStatus.VERIFIED_SUCCESS
            AccessibilityVerification.UNVERIFIED -> ActionStatus.UNVERIFIED
            AccessibilityVerification.FAILED -> ActionStatus.FAILED
            AccessibilityVerification.PERMISSION_REQUIRED -> ActionStatus.PERMISSION_REQUIRED
        }
        return ActionResult(
            command.commandId,
            status,
            verification.code,
            if (status == ActionStatus.PERMISSION_REQUIRED)
                "Launch was requested, but foreground verification requires Accessibility permission. ${verification.message}"
            else verification.message,
            verification.recoverable,
            verification.timestamp,
            verification.evidence + mapOf("launchRequestedPackage" to expectedPackage)
        )
    }

    private suspend fun openUrl(command: NovaCommand): ActionResult = withContext(Dispatchers.IO) {
        val raw = command.params["url"]?.trim().orEmpty()
        val uri = runCatching { Uri.parse(raw) }.getOrNull()
        if (uri == null || uri.scheme !in setOf("https", "http") || uri.host.isNullOrBlank()) {
            return@withContext result(command, ActionStatus.FAILED, "URL_NOT_ALLOWED",
                "Only valid HTTP or HTTPS web addresses can be opened.", false)
        }
        val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val expectedPackage = packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName
        if (expectedPackage.isNullOrBlank()) {
            return@withContext result(command, ActionStatus.FAILED, "BROWSER_NOT_FOUND",
                "Android could not find an app to open this web address.", true)
        }
        try {
            appContext.startActivity(intent)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return@withContext result(command, ActionStatus.FAILED, "URL_LAUNCH_FAILED",
                error.message ?: error.javaClass.simpleName, true)
        }
        val verification = accessibility.awaitForegroundPackage(expectedPackage, 3500L)
        val status = when (verification.verification) {
            AccessibilityVerification.VERIFIED_SUCCESS -> ActionStatus.VERIFIED_SUCCESS
            AccessibilityVerification.UNVERIFIED -> ActionStatus.UNVERIFIED
            AccessibilityVerification.FAILED -> ActionStatus.FAILED
            AccessibilityVerification.PERMISSION_REQUIRED -> ActionStatus.PERMISSION_REQUIRED
        }
        ActionResult(
            command.commandId, status, verification.code, verification.message,
            verification.recoverable,
            verification.timestamp,
            verification.evidence + mapOf("openedUrl" to uri.toString(), "browserPackage" to expectedPackage)
        )
    }

    private suspend fun openSystemPage(command: NovaCommand): ActionResult = withContext(Dispatchers.IO) {
        val action = command.params["intentAction"].orEmpty()
        val allowed = setOf(
            android.provider.Settings.ACTION_SETTINGS,
            android.provider.Settings.ACTION_WIFI_SETTINGS,
            android.provider.Settings.ACTION_BLUETOOTH_SETTINGS,
            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS,
            "android.media.action.IMAGE_CAPTURE"
        )
        if (action !in allowed) {
            return@withContext result(command, ActionStatus.FAILED, "SYSTEM_PAGE_NOT_ALLOWED",
                "The requested Android settings page is not on the allowlist.", false)
        }
        try {
            appContext.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            result(command, ActionStatus.UNVERIFIED, "SYSTEM_PAGE_LAUNCH_ACCEPTED",
                "Android accepted the system-page launch request; the destination screen has not been independently verified.",
                true, mapOf("intentAction" to action))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: SecurityException) {
            result(command, ActionStatus.PERMISSION_REQUIRED, "SYSTEM_PAGE_PERMISSION_DENIED",
                error.message ?: "Android denied opening the system page.", true)
        } catch (error: Exception) {
            result(command, ActionStatus.FAILED, "SYSTEM_PAGE_LAUNCH_FAILED",
                error.message ?: error.javaClass.simpleName, true)
        }
    }

    private fun findLaunchIntentByLabel(label: String): Intent? {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val matches = packageManager.queryIntentActivities(launcher, PackageManager.MATCH_DEFAULT_ONLY)
        val match = matches.firstOrNull { it.loadLabel(packageManager).toString().equals(label, true) }
            ?: matches.firstOrNull { it.loadLabel(packageManager).toString().contains(label, true) }
            ?: return null
        return packageManager.getLaunchIntentForPackage(match.activityInfo.packageName)
    }

    private suspend fun accessibilityAction(command: NovaCommand, action: AccessibilityCommand): ActionResult {
        val valid = when (action) {
            is AccessibilityCommand.TapText -> action.text.isNotBlank()
            is AccessibilityCommand.TapPoint -> action.x in 0f..1f && action.y in 0f..1f
            is AccessibilityCommand.Swipe -> listOf(action.startX, action.startY, action.endX, action.endY).all { it in 0f..1f } && action.durationMs in 100L..2000L
            is AccessibilityCommand.SetFocusedText -> action.text.isNotEmpty()
            is AccessibilityCommand.Scroll, is AccessibilityCommand.GlobalAction -> true
        }
        if (!valid) return result(command, ActionStatus.FAILED, "ACTION_PARAMETER_INVALID",
            "The requested accessibility action is missing a required parameter.", true)
        val operation = accessibility.execute(action)
        val status = when (operation.verification) {
            AccessibilityVerification.VERIFIED_SUCCESS -> ActionStatus.VERIFIED_SUCCESS
            AccessibilityVerification.UNVERIFIED -> ActionStatus.UNVERIFIED
            AccessibilityVerification.FAILED -> ActionStatus.FAILED
            AccessibilityVerification.PERMISSION_REQUIRED -> ActionStatus.PERMISSION_REQUIRED
        }
        return ActionResult(command.commandId, status, operation.code, operation.message,
            operation.recoverable, operation.timestamp, operation.evidence)
    }

    private suspend fun globalAction(command: NovaCommand, action: GlobalAccessibilityAction) =
        accessibilityAction(command, AccessibilityCommand.GlobalAction(action))

    private fun result(command: NovaCommand, status: ActionStatus, code: String, message: String,
                       recoverable: Boolean, evidence: Map<String, String> = emptyMap()) =
        ActionResult(command.commandId, status, code, message, recoverable, System.currentTimeMillis(), evidence)
}
