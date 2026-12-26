package com.novaone.agent

/**
 * Converts only explicit allow-listed router actions into a sequential task plan.
 * Unsupported actions reject the whole plan; partial execution is never returned.
 */
object DeviceTaskPlanFactory {

    fun create(
        planId: String,
        request: String,
        actions: List<String>
    ): TaskPlan? {
        if (planId.isBlank() || request.isBlank() || actions.isEmpty() || actions.size > 30) {
            return null
        }

        val steps = mutableListOf<TaskStep>()
        actions.forEachIndexed { index, rawAction ->
            val action = rawAction.trim()
            val parsed = action.split(':', limit = 3)
            val argument = parsed.getOrNull(2).orEmpty()
            val type: DeviceAction
            val value: String
            val confirmation: Boolean

            when {
                action.startsWith("a11y:click:") -> {
                    type = DeviceAction.CLICK_LABEL
                    value = argument
                    confirmation = DeviceActionRiskPolicy.requiresConfirmation(type, value)
                }
                action.startsWith("a11y:type:") -> {
                    type = DeviceAction.SET_FOCUSED_TEXT
                    value = argument
                    confirmation = false
                }
                action == "a11y:scroll:forward" -> {
                    type = DeviceAction.SCROLL_FORWARD
                    value = ""
                    confirmation = false
                }
                action == "a11y:scroll:backward" -> {
                    type = DeviceAction.SCROLL_BACKWARD
                    value = ""
                    confirmation = false
                }
                action.startsWith("a11y:swipe:") -> {
                    type = DeviceAction.SWIPE
                    value = argument
                    confirmation = false
                }
                action == "a11y:back" -> {
                    type = DeviceAction.GO_BACK
                    value = ""
                    confirmation = false
                }
                action == "a11y:ime_enter" -> {
                    type = DeviceAction.PRESS_IME_ACTION
                    value = ""
                    confirmation = false
                }
                action.startsWith("app:") ||
                    action.startsWith("app_search:") ||
                    action.startsWith("settings:") -> {
                    type = DeviceAction.LAUNCH_APP
                    value = action
                    confirmation = false
                }
                else -> return null
            }

            steps += TaskStep(
                id = "step_${index + 1}",
                title = type.name,
                action = type,
                argument = value,
                dependsOn = if (index == 0) emptyList() else listOf("step_$index"),
                successCondition = "Android state verified after action",
                timeoutMs = 15_000L,
                retryLimit = 0,
                requiresConfirmation = confirmation
            )
        }

        val plan = TaskPlan(planId, request, steps)
        return plan.takeIf { TaskPlanValidator.validate(it).isEmpty() }
    }
}
