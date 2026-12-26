package com.novaone.agent

/**
 * Maps explicit user commands to allow-listed app, settings, and accessibility actions.
 * It never interprets arbitrary model output as a device command.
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

    private val youtubeSearchPatterns = listOf(
        Regex(
            "^\\s*(?:افتح|فتح|شغل|open|launch)\\s+(?:تطبيق\\s+)?(?:يوتيوب|youtube)\\s*(?:(?:ثم|و|and then|and)\\s*)?(?:ابحث عن|بحث عن|قلب على|قلب ليا على|search for)\\s+(.+)$",
            RegexOption.IGNORE_CASE
        ),
        Regex(
            "^\\s*(?:ابحث عن|بحث عن|قلب على|قلب ليا على|search for)\\s+(.+?)\\s+(?:في|ف|على|in|on)\\s+(?:يوتيوب|youtube)\\s*$",
            RegexOption.IGNORE_CASE
        )
    )

    /**
     * Converts a clearly expressed multi-step instruction into an ordered allow-listed
     * action list. If any segment is not understood, the entire chain is rejected.
     */
    fun routeSequence(message: String): List<String> {
        val youtubeQuery = youtubeSearchPatterns.firstNotNullOfOrNull { it.matchEntire(message.trim()) }
            ?.groupValues?.getOrNull(1)?.trim()?.trim('"', '\'')
        if (youtubeQuery != null) {
            if (youtubeQuery.isNotBlank() && youtubeQuery.length <= 500) {
                return listOf(
                    "app:youtube",
                    "a11y:click:Search|بحث",
                    "a11y:type:$youtubeQuery",
                    "a11y:ime_enter"
                )
            }
            return emptyList()
        }

        // Split only when a separator is followed by another recognized command.
        // This preserves ordinary words such as "and" or "then" inside typed text.
        val separators = Regex(
            "\\s*(?:ثم|وبعدها|ومن بعد|بعد ذلك|and then|then|and)\\s*(?=(?:افتح|فتح|شغل|اضغط|انقر|كليك|اكتب|كتب|مرر|اسحب|رجع|ارجع|افعل|قم|دير|open|launch|click|tap|press|type|scroll|swipe|go back|do|execute)(?:\\s|:))|\\s+و(?=(?:ابحث|قلب|اضغط|انقر|اكتب|افتح|شغل))",
            RegexOption.IGNORE_CASE
        )
        if (!separators.containsMatchIn(message)) {
            return route(message)?.let(::listOf).orEmpty()
        }

        val parts = message.trim().split(separators).map(String::trim).filter(String::isNotEmpty)
        if (parts.size !in 2..10) return emptyList()
        return parts.map { part -> route(part) ?: return emptyList() }
    }

    fun looksLikeDeviceCommand(message: String): Boolean {
        val q = normalize(message)
        val commandLead = Regex(
            "^(?:(?:عافاك|من فضلك|بغيتك|بغيت|please|can you)\\s+)*(?:افتح|فتح|تفتح|تحل|شغل|قلب|تقلب|ابحث|تبحث|اضغط|انقر|كليك|اكتب|كتب|مرر|سكرول|اسحب|رجع|ارجع|افعل|دير|شوف|open|launch|search|find|click|tap|press|type|scroll|swipe|go back|do)(?:\\s|$)"
        )
        return commandLead.containsMatchIn(q)
    }

    fun route(message: String): String? {
        val q = normalize(message)
        val original = message.trim()

        val tapPrefixes = listOf("اضغط على ", "انقر على ", "كليك على ", "click ", "tap ", "press ")
        tapPrefixes.firstOrNull { normalize(original).startsWith(normalize(it)) }?.let { prefix ->
            val target = original.substring(prefix.length).trim().trim('"', '\'', '؟', '.', '!')
            if (target.isNotBlank() && target.length <= 80) return "a11y:click:$target"
        }

        val typePrefixes = listOf(
            "اكتب في الحقل:", "اكتب فالحقل:", "كتب فالحقل:", "كتب ف الخانة:",
            "type:", "enter text:"
        )
        typePrefixes.firstOrNull { normalize(original).startsWith(normalize(it)) }?.let { prefix ->
            val value = original.substring(prefix.length).trim()
            if (value.isNotBlank() && value.length <= 500) return "a11y:type:$value"
        }

        when {
            has(q, "سكرول لتحت", "مرر لتحت", "مرر للأسفل", "scroll down", "هبط الصفحة") ->
                return "a11y:scroll:forward"
            has(q, "سكرول لفوق", "مرر لفوق", "مرر للأعلى", "scroll up", "طلع الصفحة") ->
                return "a11y:scroll:backward"
            has(q, "سحب لفوق", "اسحب لفوق", "swipe up") -> return "a11y:swipe:up"
            has(q, "سحب لتحت", "اسحب لتحت", "swipe down") -> return "a11y:swipe:down"
            has(q, "سحب لليمين", "اسحب لليمين", "swipe right") -> return "a11y:swipe:right"
            has(q, "سحب لليسار", "اسحب لليسار", "swipe left") -> return "a11y:swipe:left"
            has(q, "رجع للخلف", "ارجع للخلف", "رجوع للخلف", "go back") -> return "a11y:back"
        }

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

    private fun has(value: String, vararg terms: String) =
        terms.any { value.contains(normalize(it)) }
}
