package com.novaone.agent

/**
 * Small, privacy-preserving representation of visible screen text.
 * Coordinates are normalized to a 0..1000 display grid.
 */
data class ScreenTextElement(
    val text: String,
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
    val source: String
)

data class ScreenObservation(
    val packageName: String?,
    val capturedAtMillis: Long,
    val screenshotAvailable: Boolean,
    val elements: List<ScreenTextElement>,
    val visualDescription: String? = null
) {
    fun containsExactText(expected: String, expectedPackage: String? = null): Boolean {
        if (expectedPackage != null && packageName != expectedPackage) return false
        val needle = normalize(expected)
        if (needle.isEmpty()) return false
        return elements.any { normalize(it.text) == needle }
    }

    fun visibleTextSummary(maxItems: Int = 80): String =
        elements.asSequence()
            .map { it.text.trim().replace(Regex("\\s+"), " ") }
            .filter { it.isNotBlank() }
            .distinct()
            .take(maxItems.coerceIn(1, 120))
            .joinToString("\n")

    companion object {
        internal fun normalize(value: String): String =
            value.trim().replace(Regex("\\s+"), " ").lowercase()
    }
}
