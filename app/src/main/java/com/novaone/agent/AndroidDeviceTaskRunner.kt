package com.novaone.agent

import android.content.Context
import android.provider.Settings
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
 * Android executor. The static path follows a reviewed plan. The dynamic path
 * executes one action, observes the app again, asks the local model for one
 * next action, validates it, and repeats. A single cancellation flag covers
 * the entire loop.
 */
class AndroidDeviceTaskRunner(private val context: Context) {
    @Volatile private var cancelled = false

    fun cancel() { cancelled = true }

    suspend fun execute(plan: DeviceTaskPlan): DeviceTaskResult =
        executeInternal(plan, null, resetCancellation = true)

    suspend fun executeDynamic(
        reviewedPlan: DeviceTaskPlan,
        userGoal: String,
        model: LocalLlmRuntime,
        onProgress: (String) -> Unit = {}
    ): DeviceTaskResult = withContext(Dispatchers.Main) {
        require(userGoal.isNotBlank())
        cancelled = false
        var expectedPackage: String? =
            (reviewedPlan.steps.firstOrNull() as? DeviceTaskStep.LaunchApp)?.packageName
        var currentStep = reviewedPlan.steps.first()
        var previousStep: DeviceTaskStep? = null
        val completedActions = mutableListOf<String>()
        val candidateHints = reviewedPlan.steps.drop(1).map(AndroidTaskPlanner::describe)
        val repeated = mutableMapOf<String, Int>()
        var completed = 0

        while (completed < 12) {
            if (cancelled) {
                return@withContext DeviceTaskResult(completed, completed, completed, "توقف التنفيذ بطلب المستخدم.")
            }

            onProgress("تنفيذ: ${AndroidTaskPlanner.describe(currentStep)}")
            val stepResult = executeInternal(
                DeviceTaskPlan("خطوة وكيل ديناميكي", listOf(currentStep)),
                expectedPackage,
                resetCancellation = false
            )
            if (stepResult.stoppedAt != null) {
                return@withContext DeviceTaskResult(
                    completed,
                    completed + 1,
                    completed,
                    stepResult.message
                )
            }
            completed += stepResult.completed
            completedActions += AndroidTaskPlanner.describe(currentStep)
            previousStep = currentStep
            if (currentStep is DeviceTaskStep.LaunchApp) {
                expectedPackage = currentStep.packageName
            }

            if (cancelled) {
                return@withContext DeviceTaskResult(completed, completed, completed, "توقف التنفيذ بطلب المستخدم.")
            }

            delay(450)
            onProgress("تمت ملاحظة النتيجة. الوكيل يعيد التخطيط انطلاقاً من الشاشة الحالية...")
            val observation = ScreenVisionEngine.inspect(context, expectedPackage, model)
            if (expectedPackage != null && observation.packageName != expectedPackage) {
                return@withContext DeviceTaskResult(
                    completed,
                    completed,
                    completed,
                    "توقفت الحماية لأن التطبيق النشط تغيّر أو تعذر التحقق منه."
                )
            }
            if (cancelled) {
                return@withContext DeviceTaskResult(completed, completed, completed, "توقف التنفيذ بطلب المستخدم.")
            }

            val rawDecision = model.proposeNextDeviceDecision(
                userGoal = userGoal,
                observation = observation,
                completedActions = completedActions,
                candidateHints = candidateHints
            )
            val decision = AiDeviceTaskPlanner.parseNextDecision(
                raw = rawDecision,
                observation = observation,
                userGoal = userGoal,
                previousStep = previousStep
            )

            when (decision) {
                NextDeviceDecision.Done -> {
                    return@withContext DeviceTaskResult(
                        completed,
                        completed,
                        null,
                        "أكدت ملاحظة الشاشة أن المهمة اكتملت."
                    )
                }
                is NextDeviceDecision.NeedsUser -> {
                    return@withContext DeviceTaskResult(
                        completed,
                        completed,
                        completed,
                        "توقّف الوكيل وطلب تدخلك: ${decision.message}"
                    )
                }
                is NextDeviceDecision.Next -> {
                    val signature = AndroidTaskPlanner.describe(decision.step)
                    val count = (repeated[signature] ?: 0) + 1
                    repeated[signature] = count
                    if (count > 2) {
                        return@withContext DeviceTaskResult(
                            completed,
                            completed,
                            completed,
                            "أوقفت الحلقة لتجنب تكرار الإجراء نفسه بلا تقدم."
                        )
                    }
                    if (decision.step is DeviceTaskStep.LaunchApp ||
                        decision.step is DeviceTaskStep.OpenWifiSettings ||
                        decision.step is DeviceTaskStep.OpenBluetoothSettings ||
                        decision.step is DeviceTaskStep.OpenSystemSettings) {
                        return@withContext DeviceTaskResult(
                            completed,
                            completed,
                            completed,
                            "توقفت المهمة لأن النموذج طلب تغيير سياق التطبيق بعد بدء التنفيذ."
                        )
                    }
                    currentStep = decision.step
                    if (decision.reason.isNotBlank()) {
                        onProgress("الخطوة التالية: ${decision.reason}")
                    }
                }
            }
        }

        DeviceTaskResult(
            completed,
            completed,
            completed,
            "وصل الوكيل إلى الحد الآمن البالغ 12 خطوة. راجع النتيجة قبل متابعة المهمة."
        )
    }

    private suspend fun executeInternal(
        plan: DeviceTaskPlan,
        initialExpectedPackage: String?,
        resetCancellation: Boolean
    ): DeviceTaskResult = withContext(Dispatchers.Main) {
        if (resetCancellation) cancelled = false
        var completed = 0
        var expectedPackage: String? = initialExpectedPackage

        for ((index, step) in plan.steps.withIndex()) {
            if (cancelled) {
                return@withContext DeviceTaskResult(completed, plan.steps.size, index, "توقف التنفيذ بطلب المستخدم.")
            }
            val result = when (step) {
                is DeviceTaskStep.LaunchApp -> {
                    expectedPackage = step.packageName
                    if (AndroidDeviceBridge.openApp(context, step.packageName)) "SUCCESS" else "تعذر فتح ${step.label}."
                }
                is DeviceTaskStep.ClickText -> {
                    val action = AndroidDeviceBridge.clickVisibleText(step.exactText, true, expectedPackage)
                    if (action != NovaAccessibilityService.ActionResult.SUCCESS) action.name
                    else {
                        delay(350)
                        val observation = ScreenVisionEngine.inspect(context, expectedPackage)
                        if (expectedPackage != null && observation.packageName != expectedPackage) "WRONG_APP_AFTER_CLICK"
                        else "SUCCESS"
                    }
                }
                is DeviceTaskStep.TypeText -> {
                    val action = AndroidDeviceBridge.typeIntoFocusedField(step.text, true, expectedPackage)
                    if (action != NovaAccessibilityService.ActionResult.SUCCESS) action.name
                    else {
                        delay(250)
                        val observation = ScreenVisionEngine.inspect(context, expectedPackage)
                        if (expectedPackage != null && observation.packageName != expectedPackage) "WRONG_APP_AFTER_TYPE"
                        else "SUCCESS"
                    }
                }
                is DeviceTaskStep.WaitForText -> {
                    val found = withTimeoutOrNull(12_000) {
                        var matched = false
                        while (!matched) {
                            if (cancelled) return@withTimeoutOrNull false
                            if (AndroidDeviceBridge.hasVisibleExactText(step.exactText, expectedPackage)) {
                                matched = true
                            } else {
                                val observation = ScreenVisionEngine.inspect(context, expectedPackage)
                                matched = observation.containsExactText(step.exactText, expectedPackage)
                                if (!matched) delay(700)
                            }
                        }
                        matched
                    } ?: false
                    if (found) "SUCCESS" else "تعذر العثور على النص المطلوب عبر شجرة الواجهة أو OCR خلال 12 ثانية."
                }
                is DeviceTaskStep.ExpectText -> {
                    val observation = ScreenVisionEngine.inspect(context, expectedPackage)
                    if (observation.containsExactText(step.exactText, expectedPackage)) "SUCCESS"
                    else "النص المتوقع غير ظاهر في الواجهة أو الصورة: ${step.exactText}"
                }
                DeviceTaskStep.WaitBriefly -> {
                    delay(800)
                    "SUCCESS"
                }
                DeviceTaskStep.ScrollForward -> {
                    val action = AndroidDeviceBridge.scrollForward(true, expectedPackage)
                    if (action != NovaAccessibilityService.ActionResult.SUCCESS) action.name else "SUCCESS"
                }
                DeviceTaskStep.OpenWifiSettings -> runCatching {
                    context.startActivity(android.content.Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    "SUCCESS"
                }.getOrElse { "تعذر فتح إعدادات Wi-Fi." }
                DeviceTaskStep.OpenBluetoothSettings -> runCatching {
                    context.startActivity(android.content.Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    "SUCCESS"
                }.getOrElse { "تعذر فتح إعدادات Bluetooth." }
                DeviceTaskStep.OpenSystemSettings -> runCatching {
                    context.startActivity(android.content.Intent(Settings.ACTION_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    "SUCCESS"
                }.getOrElse { "تعذر فتح الإعدادات." }
            }

            if (result != "SUCCESS") {
                return@withContext DeviceTaskResult(
                    completed,
                    plan.steps.size,
                    index,
                    "توقف عند الخطوة ${index + 1}: $result"
                )
            }
            completed++
            if (step is DeviceTaskStep.LaunchApp) delay(1_200)
        }
        DeviceTaskResult(completed, plan.steps.size, null, "اكتملت جميع الخطوات.")
    }
}
