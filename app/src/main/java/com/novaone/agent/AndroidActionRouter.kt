package com.novaone.agent

/**
 * Converts explicit natural-language requests into a small allow-list of
 * Android actions. This class is pure Kotlin so routing can be unit-tested.
 * It never sends messages, makes calls, changes account settings, or purchases.
 */
object AndroidActionRouter {
    private val appCommands = mapOf(
        "youtube" to listOf("youtube", "يوتيوب"),
        "whatsapp" to listOf("whatsapp", "واتساب", "واتس اب"),
        "instagram" to listOf("instagram", "انستغرام", "انستجرام"),
        "tiktok" to listOf("tiktok", "تيك توك"),
        "telegram" to listOf("telegram", "تيليغرام", "تلغرام"),
        "chrome" to listOf("chrome", "كروم", "المتصفح")
    )

    fun route(message: String): String? {
        val q = normalize(message)
        val openVerb = listOf("افتح", "فتح", "شغل", "launch", "open", "بغي نمشي", "دخل ل")
        if (openVerb.none(q::contains)) return null

        appCommands.forEach { (action, terms) ->
            if (terms.any(q::contains)) return "app:$action"
        }

        return when {
            has(q, "wifi", "wi-fi", "واي فاي", "الويفي") -> "settings:wifi"
            has(q, "bluetooth", "بلوتوث") -> "settings:bluetooth"
            has(q, "الكاميرا", "camera") -> "app:camera"
            has(q, "الاعدادات", "اعدادات الهاتف", "settings") -> "settings:main"
            has(q, "الصوت", "sound", "الصوتيات") -> "settings:sound"
            has(q, "الشاشة", "display", "سطوع") -> "settings:display"
            has(q, "الهاتف", "dialer", "الاتصال") -> "app:dialer"
            else -> {
                val target = openVerb.firstOrNull(q::contains)
                    ?.let { q.substringAfter(it).trim() }
                    ?.removePrefix("تطبيق ")
                    ?.removePrefix("برنامج ")
                    ?.trim()
                if (!target.isNullOrBlank() && target.length <= 40 &&
                    target.any { it.isLetterOrDigit() }) "app_search:$target" else null
            }
        }
    }

    private fun normalize(value: String): String = value.lowercase()
        .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
        .replace('ى', 'ي').replace(Regex("\\s+"), " ").trim()

    private fun has(value: String, vararg terms: String) = terms.any(value::contains)
}
