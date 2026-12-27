package com.novaone.agent

/**
 * Deliberately narrow deterministic command parser.
 * It proposes app-launch requests only; MainActivity must ask for confirmation.
 */
object AndroidCommandRouter {
    data class OpenAppRequest(val appName: String)

    private val openPatterns = listOf(
        Regex("^(?:افتح|شغل|شغّل|حل)\\s+(?:التطبيق\\s+)?(.+)$", RegexOption.IGNORE_CASE),
        Regex("^(?:open|launch|start)\\s+(?:the\\s+)?(?:app\\s+)?(.+)$", RegexOption.IGNORE_CASE)
    )

    fun parseOpenApp(input: String): OpenAppRequest? {
        val command = input.trim().removeSuffix(".").removeSuffix("!")
        val match = openPatterns.firstNotNullOfOrNull { it.matchEntire(command) } ?: return null
        val name = match.groupValues.getOrNull(1)?.trim().orEmpty()
        if (name.isBlank() || name.length > 80) return null
        return OpenAppRequest(name)
    }
}
