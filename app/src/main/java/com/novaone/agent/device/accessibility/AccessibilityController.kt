package com.novaone.agent.device.accessibility

import android.content.Context
import android.provider.Settings
import android.text.TextUtils
import com.novaone.agent.NovaAccessibilityService
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class AccessibilityController(private val context: Context) : AccessibilityGateway {
    companion object { private val commandMutex = Mutex() }

    override fun isServiceEnabled(): Boolean {
        val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val expected = "${context.packageName}/${NovaAccessibilityService::class.java.name}"
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabled)
        return splitter.any { it.equals(expected, ignoreCase = true) }
    }

    override suspend fun execute(command: AccessibilityCommand): AccessibilityOperationResult =
        commandMutex.withLock {
            if (!isServiceEnabled()) {
                return@withLock failure(AccessibilityVerification.PERMISSION_REQUIRED,
                    "ACCESSIBILITY_NOT_ENABLED",
                    "NOVA AccessibilityService is not enabled in Android Settings.", true)
            }
            NovaAccessibilityService.executeVerified(command)
                ?: failure(AccessibilityVerification.FAILED, "ACCESSIBILITY_SERVICE_UNAVAILABLE",
                    "AccessibilityService is enabled in Settings but is not currently connected.", true)
        }

    override suspend fun awaitForegroundPackage(
        packageName: String,
        timeoutMs: Long
    ): AccessibilityOperationResult = commandMutex.withLock {
        if (packageName.isBlank()) {
            return@withLock failure(AccessibilityVerification.FAILED,
                "EXPECTED_PACKAGE_MISSING", "Expected package name is blank.", false)
        }
        if (!isServiceEnabled()) {
            return@withLock failure(AccessibilityVerification.PERMISSION_REQUIRED,
                "ACCESSIBILITY_NOT_ENABLED",
                "The app launch was requested, but foreground verification requires NOVA AccessibilityService.", true)
        }
        NovaAccessibilityService.awaitForegroundPackage(packageName, timeoutMs)
            ?: failure(AccessibilityVerification.FAILED, "ACCESSIBILITY_SERVICE_UNAVAILABLE",
                "AccessibilityService is enabled in Settings but is not currently connected.", true)
    }

    private fun failure(status: AccessibilityVerification, code: String, message: String, recoverable: Boolean) =
        AccessibilityOperationResult(status, code, message, recoverable, System.currentTimeMillis())
}
