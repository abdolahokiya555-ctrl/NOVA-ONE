package com.novaone.agent

import android.content.Context
import android.content.Intent
import android.provider.Settings

/**
 * Narrow Android replacement for OpenSky's desktop-native input layer.
 *
 * Call mutating methods only from a visible, user-confirmed NOVA-ONE flow.
 * Android permission screens remain controlled by the operating system.
 */
object AndroidDeviceBridge {

    fun isAccessibilityEnabled(context: Context): Boolean {
        val expected = "${context.packageName}/${NovaAccessibilityService::class.java.name}"
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
    }

    fun openApp(context: Context, packageName: String): Boolean {
        if (packageName.isBlank() || packageName.length > 255) return false
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(launchIntent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun openAccessibilitySettings(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    fun activePackageName(): String? = NovaAccessibilityService.instance?.activePackageName()

    fun visibleTextSnapshot(expectedPackage: String? = null): List<ScreenTextElement> =\n        NovaAccessibilityService.instance?.visibleTextSnapshot(expectedPackage).orEmpty()\n\n    fun hasVisibleExactText(text: String, expectedPackage: String? = null): Boolean =
        NovaAccessibilityService.instance?.hasVisibleExactText(text, expectedPackage) == true

    fun clickVisibleText(
        text: String,
        userConfirmed: Boolean,
        expectedPackage: String? = null
    ): NovaAccessibilityService.ActionResult =
        NovaAccessibilityService.instance?.clickExactVisibleText(text, userConfirmed, expectedPackage)
            ?: NovaAccessibilityService.ActionResult.NO_ACTIVE_WINDOW

    fun typeIntoFocusedField(
        value: String,
        userConfirmed: Boolean,
        expectedPackage: String? = null
    ): NovaAccessibilityService.ActionResult =
        NovaAccessibilityService.instance?.setFocusedText(value, userConfirmed, expectedPackage)
            ?: NovaAccessibilityService.ActionResult.NO_ACTIVE_WINDOW

    fun scrollForward(userConfirmed: Boolean, expectedPackage: String? = null): NovaAccessibilityService.ActionResult =
        NovaAccessibilityService.instance?.scrollForward(userConfirmed, expectedPackage)
            ?: NovaAccessibilityService.ActionResult.NO_ACTIVE_WINDOW
}
