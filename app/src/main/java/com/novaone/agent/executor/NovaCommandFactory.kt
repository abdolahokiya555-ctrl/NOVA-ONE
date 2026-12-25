package com.novaone.agent.executor

object NovaCommandFactory {
    fun fromDeviceActionSpec(commandId: String, rawAction: String): NovaCommand? {
        val action = rawAction.trim()
        val parsed = when {
            action.startsWith("launch:") -> NovaAction.OPEN_APP to mapOf("label" to action.removePrefix("launch:").trim())
            action == "wifi" -> NovaAction.OPEN_SYSTEM_PAGE to mapOf("intentAction" to android.provider.Settings.ACTION_WIFI_SETTINGS)
            action == "bluetooth" -> NovaAction.OPEN_SYSTEM_PAGE to mapOf("intentAction" to android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)
            action == "settings" -> NovaAction.OPEN_SYSTEM_PAGE to mapOf("intentAction" to android.provider.Settings.ACTION_SETTINGS)
            action == "camera" -> NovaAction.OPEN_SYSTEM_PAGE to mapOf("intentAction" to "android.media.action.IMAGE_CAPTURE")
            action.startsWith("tap:") -> NovaAction.ACCESSIBILITY_TAP to mapOf("text" to action.removePrefix("tap:").trim())
            action.startsWith("type:") -> NovaAction.ACCESSIBILITY_TYPE to mapOf("text" to action.removePrefix("type:"))
            action == "scroll_up" -> NovaAction.ACCESSIBILITY_SCROLL_BACKWARD to emptyMap()
            action == "scroll_down" -> NovaAction.ACCESSIBILITY_SCROLL_FORWARD to emptyMap()
            action == "back" -> NovaAction.GLOBAL_BACK to emptyMap()
            action == "home" -> NovaAction.GLOBAL_HOME to emptyMap()
            action == "recents" -> NovaAction.GLOBAL_RECENTS to emptyMap()
            action == "notifications" -> NovaAction.GLOBAL_NOTIFICATIONS to emptyMap()
            action == "quick_settings" -> NovaAction.GLOBAL_QUICK_SETTINGS to emptyMap()
            action == "lock_screen" -> NovaAction.GLOBAL_LOCK_SCREEN to emptyMap()
            action == "power_dialog" -> NovaAction.GLOBAL_POWER_DIALOG to emptyMap()
            else -> return null
        }
        if (parsed.second.values.any { it.isBlank() }) return null
        return NovaCommand(
            commandId = commandId,
            intent = action,
            action = parsed.first,
            params = parsed.second,
            requiresConfirmation = false
        )
    }
}
