package com.novaone.agent

import android.content.Context
import android.provider.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext

sealed class DeviceTaskStep {
    data class LaunchApp(val packageName: String, val label: String) : DeviceTaskStep()
    data class ClickText(val exactText: String) : DeviceTaskStep()
    data class TypeText(val text: String) : DeviceTaskStep()
    data class WaitForText(val exactText: String) : DeviceTaskStep()
    data class ExpectText(val exactText: String) : DeviceTaskStep()
    object WaitBriefly : DeviceTaskStep()
    object ScrollForward : DeviceTaskStep()
    object OpenWifiSettings : DeviceTaskStep()
    object OpenBluetoothSettings : DeviceTaskStep()
    object OpenSystemSettings : DeviceTaskStep()
}

data class DeviceTaskPlan(val title: String, val steps: List<DeviceTaskStep>) {
    init {
        require(title.isNotBlank() && title.length <= 120)
        require(steps.isNotEmpty() && steps.size <= 12)
    }
}

data class DeviceTaskResult(
    val completed: Int,
    val total: Int,
    val stoppedAt: Int?,
    val message: String
)

/**
 * Sequential task executor. Caller must obtain one explicit confirmation
 * for the displayed plan before invoking execute(). Each UI mutation is
 * independently revalidated by Android/Accessibility and never auto-retried.
 */
class AndroidDeviceTaskRunner(private val context: Context) {
    @Volatile private var cancelled = false

    fun cancel() { cancelled = true }

    suspend fun execute(plan: DeviceTaskPlan): DeviceTaskResult = withContext(Dispatchers.Main) {
        cancelled = false
        var completed = 0
        var expectedPackage: String? = null
        for ((index, step) in plan.steps.withIndex()) {
            if (cancelled) return@withContext DeviceTaskResult(completed, plan.steps.size, index, "توقف التنفيذ بطلب المستخدم.")
            val result = when (step) {
                is DeviceTaskStep.LaunchApp -> {
                    expectedPackage = step.packageName
                    if (AndroidDeviceBridge.openApp(context, step.packageName)) "تم إرسال أمر فتح ${step.label}."
                    else "تعذر فتح ${step.label}."
                }
                is DeviceTaskStep.ClickText ->
                    AndroidDeviceBridge.clickVisibleText(step.exactText, true, expectedPackage).name
                is DeviceTaskStep.TypeText ->
                    AndroidDeviceBridge.typeIntoFocusedField(step.text, true, expectedPackage).name
                is DeviceTaskStep.WaitForText -> {
                    val found = withTimeoutOrNull(8_000) {
                        while (!AndroidDeviceBridge.hasVisibleExactText(step.exactText, expectedPackage)) {
                            if (cancelled) return@withTimeoutOrNull false
                            delay(250)
                        }
                        true
                    } ?: false
                    if (found) "SUCCESS" else "تعذر العثور على النص المطلوب خلال 8 ثوانٍ."
                }
                is DeviceTaskStep.ExpectText ->
                    if (AndroidDeviceBridge.hasVisibleExactText(step.exactText, expectedPackage)) "SUCCESS"
                    else "النص المتوقع غير ظاهر: ${step.exactText}"
                DeviceTaskStep.WaitBriefly -> {
                    delay(800)
                    "SUCCESS"
                }
                DeviceTaskStep.ScrollForward ->
                    AndroidDeviceBridge.scrollForward(true, expectedPackage).name
                DeviceTaskStep.OpenWifiSettings -> {
                    context.startActivity(android.content.Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    "تم فتح إعدادات Wi-Fi."
                }
                DeviceTaskStep.OpenBluetoothSettings -> {
                    context.startActivity(android.content.Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    "تم فتح إعدادات Bluetooth."
                }
                DeviceTaskStep.OpenSystemSettings -> {
                    context.startActivity(android.content.Intent(Settings.ACTION_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    "تم فتح الإعدادات."
                }
            }
            if (result != "SUCCESS" && step !is DeviceTaskStep.LaunchApp &&
                step !is DeviceTaskStep.OpenWifiSettings && step !is DeviceTaskStep.OpenBluetoothSettings &&
                step !is DeviceTaskStep.OpenSystemSettings) {
                return@withContext DeviceTaskResult(completed, plan.steps.size, index, "توقف عند الخطوة ${index + 1}: $result")
            }
            if (result.startsWith("تعذر")) {
                return@withContext DeviceTaskResult(completed, plan.steps.size, index, result)
            }
            completed++
            if (step is DeviceTaskStep.LaunchApp) delay(1_200)
        }
        DeviceTaskResult(completed, plan.steps.size, null, "اكتملت جميع الخطوات.")
    }
}
