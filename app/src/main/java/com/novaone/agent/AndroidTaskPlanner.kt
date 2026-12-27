package com.novaone.agent

import android.content.Context

/**
 * Small deterministic planner for explicitly phrased device workflows.
 * It never invents app targets: app names must resolve to one installed launcher.
 */
object AndroidTaskPlanner {
    fun parse(context: Context, input: String): DeviceTaskPlan? {
        val segments = input.trim().split(
            Regex("\\s*(?:ثم|وبعدها|بعد ذلك|and then|then)\\s*", RegexOption.IGNORE_CASE)
        ).filter { it.isNotBlank() }
        if (segments.isEmpty() || segments.size > 12) return null

        val steps = mutableListOf<DeviceTaskStep>()
        for (raw in segments) {
            val part = raw.trim().removeSuffix(".").removeSuffix("!")
            val open = Regex("^(?:افتح|شغل|شغّل|open|launch|start)\\s+(?:التطبيق\\s+)?(.+)$", RegexOption.IGNORE_CASE)
                .matchEntire(part)
            val click = Regex("^(?:اضغط(?:\\s+على)?|انقر(?:\\s+على)?|click(?:\\s+on)?)\\s+(.+)$", RegexOption.IGNORE_CASE)
                .matchEntire(part)
            val type = Regex("^(?:اكتب|كتب|type)\\s+(.+)$", RegexOption.IGNORE_CASE)
                .matchEntire(part)
            val waitFor = Regex("^(?:انتظر ظهور|انتظر|wait for)\\s+(.+)$", RegexOption.IGNORE_CASE)
                .matchEntire(part)
            val expect = Regex("^(?:تأكد من ظهور|تحقق من ظهور|expect)\\s+(.+)$", RegexOption.IGNORE_CASE)
                .matchEntire(part)

            when {
                open != null -> {
                    val name = open.groupValues[1].trim()
                    val matches = InstalledAppCatalog.find(context, name)
                    if (matches.size != 1) return null
                    steps += DeviceTaskStep.LaunchApp(matches.single().packageName, matches.single().label)
                }
                click != null -> {
                    val target = click.groupValues[1].trim()
                    if (target.isBlank() || target.length > 160) return null
                    steps += DeviceTaskStep.ClickText(target)
                }
                type != null -> {
                    val value = type.groupValues[1].trim()
                    if (value.isBlank() || value.length > 4000) return null
                    steps += DeviceTaskStep.TypeText(value)
                }
                waitFor != null -> {
                    val target = waitFor.groupValues[1].trim()
                    if (target.isBlank() || target.length > 160) return null
                    steps += DeviceTaskStep.WaitForText(target)
                }
                expect != null -> {
                    val target = expect.groupValues[1].trim()
                    if (target.isBlank() || target.length > 160) return null
                    steps += DeviceTaskStep.ExpectText(target)
                }
                part.matches(Regex("^(?:انتظر قليلا|انتظر قليلاً|wait)$", RegexOption.IGNORE_CASE)) ->
                    steps += DeviceTaskStep.WaitBriefly
                part.matches(Regex("^(?:مرر|مرر للأسفل|scroll|scroll down)$", RegexOption.IGNORE_CASE)) ->
                    steps += DeviceTaskStep.ScrollForward
                part.matches(Regex("^(?:افتح إعدادات الواي فاي|افتح اعدادات الواي فاي|open wifi settings)$", RegexOption.IGNORE_CASE)) ->
                    steps += DeviceTaskStep.OpenWifiSettings
                part.matches(Regex("^(?:افتح إعدادات البلوتوث|افتح اعدادات البلوتوث|open bluetooth settings)$", RegexOption.IGNORE_CASE)) ->
                    steps += DeviceTaskStep.OpenBluetoothSettings
                part.matches(Regex("^(?:افتح الإعدادات|افتح الاعدادات|open settings)$", RegexOption.IGNORE_CASE)) ->
                    steps += DeviceTaskStep.OpenSystemSettings
                else -> return null
            }
        }
        return runCatching {
            DeviceTaskPlan("تنفيذ أمر متعدد الخطوات", steps)
        }.getOrNull()
    }

    fun describe(step: DeviceTaskStep): String = when (step) {
        is DeviceTaskStep.LaunchApp -> "فتح التطبيق: ${step.label}"
        is DeviceTaskStep.ClickText -> "الضغط على النص: «${step.exactText}»"
        is DeviceTaskStep.TypeText -> "كتابة النص: «${step.text.take(60)}»"
        is DeviceTaskStep.WaitForText -> "انتظار ظهور: «${step.exactText}»"
        is DeviceTaskStep.ExpectText -> "التحقق من ظهور: «${step.exactText}»"
        DeviceTaskStep.WaitBriefly -> "انتظار قصير"
        DeviceTaskStep.ScrollForward -> "التمرير إلى الأسفل"
        DeviceTaskStep.OpenWifiSettings -> "فتح إعدادات Wi-Fi"
        DeviceTaskStep.OpenBluetoothSettings -> "فتح إعدادات Bluetooth"
        DeviceTaskStep.OpenSystemSettings -> "فتح إعدادات الهاتف"
    }
}
