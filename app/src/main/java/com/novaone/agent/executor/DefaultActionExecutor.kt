package com.novaone.agent.executor

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.novaone.agent.device.accessibility.AccessibilityCommand
import com.novaone.agent.device.accessibility.AccessibilityController
import com.novaone.agent.device.accessibility.AccessibilityVerification
import com.novaone.agent.device.accessibility.GlobalAccessibilityAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class DefaultActionExecutor(context: Context, private val accessibility: AccessibilityController) : ActionExecutor {
    companion object { private val executionMutex = Mutex() }

    private val appContext = context.applicationContext
    private val packageManager: PackageManager = appContext.packageManager

    override suspend fun execute(command: NovaCommand): ActionResult =
        executionMutex.withLock { executeLocked(command) }

    private suspend fun executeLocked(command: NovaCommand): ActionResult {
        if (command.requiresConfirmation) {
            return result(command, ActionStatus.CONFIRMATION_REQUIRED, "USER_CONFIRMATION_REQUIRED",
                "This command requires explicit user confirmation before execution.", true)
        }
        return try {
            when (command.action) {
                NovaAction.OPEN_APP -> openApp(command)
                NovaAction.ACCESSIBILITY_TAP -> accessibilityAction(command, AccessibilityCommand.TapText(command.params["text"].orEmpty()))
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
        } catch (error: SecurityException) {
            result(command, ActionStatus.PERMISSION_REQUIRED, "PERMISSION_DENIED",
                error.message ?: "Android denied the requested operation.", true)
        } catch (error: Exception) {
            result(command, ActionStatus.FAILED, "EXECUTION_EXCEPTION",
                error.message ?: error.javaClass.simpleName, true)
        }
    }

    private suspend fun openApp(command: NovaCommand): ActionResult = withContext(Dispatchers.IO) {
        val packageName = command.params["package"]?.trim().orEmpty()
        val label = command.params["label"]?.trim().orEmpty()
        if (packageName.isBlank() && label.isBlank()) {
            return@withContext result(command, ActionStatus.FAILED, "APP_IDENTIFIER_MISSING",
                "Provide an app package name or launcher label.", true)
        }
        val launchIntent = if (packageName.isNotBlank()) packageManager.getLaunchIntentForPackage(packageName)
            else findLaunchIntentByLabel(label)
        if (launchIntent == null) {
            return@withContext result(command, ActionStatus.FAILED, "APP_NOT_FOUND",
                "No launchable application matched the requested identifier.", true)
        }
        try {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(launchIntent)
            result(command, ActionStatus.UNVERIFIED, "LAUNCH_REQUEST_ACCEPTED",
                "Android accepted the launch request, but the target foreground window has not yet been independently verified.",
                true, mapOf("package" to (launchIntent.component?.packageName ?: packageName.ifBlank { label })))
        } catch (error: SecurityException) {
            result(command, ActionStatus.PERMISSION_REQUIRED, "APP_LAUNCH_PERMISSION_DENIED",
                error.message ?: "Android denied launching this application.", true)
        } catch (error: Exception) {
            result(command, ActionStatus.FAILED, "APP_LAUNCH_FAILED",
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
