package com.novaone.agent.autonomy

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/** Consent is collected in Android UI; the model cannot approve its own side effects. */
class ActivityToolConsentGate(private val activity: Activity) : ToolConsentGate {
    override suspend fun approve(spec: ToolSpec, call: ToolCall, goal: String): ConsentDecision =
        withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine<ConsentDecision> { continuation ->
                val dialog = AlertDialog.Builder(activity)
                    .setTitle("NOVA • تأكيد الإجراء")
                    .setMessage(
                        "NOVA باغية تنفذ الإجراء التالي:\n\n${spec.description}\n\n" +
                            "الهدف: $goal\n\nالبيانات المرسلة للأداة: ${call.arguments}\n\nاختيار السماح طوال المهمة يوافق على نفس فئة الصلاحية لباقي خطوات هذه المهمة فقط."
                    )
                    .setNegativeButton("رفض") { _, _ ->
                        if (continuation.isActive) continuation.resume(ConsentDecision.DENY)
                    }
                    .setNeutralButton("السماح مرة واحدة") { _, _ ->
                        if (continuation.isActive) continuation.resume(ConsentDecision.ALLOW_ONCE)
                    }
                    .setPositiveButton("السماح طوال المهمة") { _, _ ->
                        if (continuation.isActive) continuation.resume(ConsentDecision.ALLOW_FOR_TASK)
                    }
                    .setOnCancelListener {
                        if (continuation.isActive) continuation.resume(ConsentDecision.DENY)
                    }
                    .create()
                continuation.invokeOnCancellation {
                    Handler(Looper.getMainLooper()).post { dialog.dismiss() }
                }
                if (activity.isFinishing || activity.isDestroyed) {
                    continuation.resume(ConsentDecision.DENY)
                } else {
                    dialog.show()
                }
            }
        }
}
