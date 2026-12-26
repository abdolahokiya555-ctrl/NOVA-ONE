package com.novaone.agent.executor

import java.util.UUID

/**
 * Converts a small, explicit set of natural-language phone workflows into typed,
 * allowlisted actions. It intentionally does not turn arbitrary model output into
 * executable device commands.
 */
data class DeviceWorkflowPlan(
    val title: String,
    val steps: List<NovaCommand>
) {
    init {
        require(title.isNotBlank())
        require(steps.size in 1..8)
        require(steps.all { !it.requiresConfirmation })
    }
}

object DeviceWorkflowPlanner {
    private val youtubeSearchPatterns = listOf(
        Regex("""(?is)^\s*(?:افتح|فتح|دخل\s+(?:ل|الى)|شغل)\s+(?:تطبيق\s+)?(?:يوتيوب|يوتوب)\s*(?:و|ثم|وبعدها)\s*(?:ابحث|أبحث|قلب)\s*(?:عن|على)?\s+(.+?)\s*[.!؟،]*\s*$"""),
        Regex("""(?is)^\s*(?:open|launch)\s+(?:the\s+)?youtube\s+(?:and|then)\s+search\s+(?:for\s+)?(.+?)\s*[.!?]*\s*$""")
    )

    fun fromRequest(request: String): DeviceWorkflowPlan? {
        if (request.isBlank() || request.length > 500) return null
        val query = youtubeSearchPatterns.asSequence()
            .mapNotNull { it.matchEntire(request)?.groupValues?.getOrNull(1)?.trim() }
            .firstOrNull { it.isNotBlank() }
            ?.takeIf { it.length <= 160 }
            ?: return null

        val searchLabel = if (query.any { it in 'ء'..'ي' }) "بحث" else "Search"
        val steps = listOf(
            command(NovaAction.OPEN_APP, "label" to "youtube", intent = "open_youtube"),
            command(NovaAction.ACCESSIBILITY_TAP, "text" to searchLabel, intent = "open_youtube_search"),
            command(NovaAction.ACCESSIBILITY_TYPE, "text" to query, intent = "enter_search_query"),
            command(NovaAction.ACCESSIBILITY_TAP, "text" to searchLabel, intent = "submit_youtube_search")
        )
        return DeviceWorkflowPlan(
            title = "فتح YouTube والبحث عن: $query",
            steps = steps
        )
    }

    private fun command(
        action: NovaAction,
        parameter: Pair<String, String>,
        intent: String
    ) = NovaCommand(
        commandId = UUID.randomUUID().toString(),
        intent = intent,
        action = action,
        params = mapOf(parameter),
        requiresConfirmation = false
    )
}
