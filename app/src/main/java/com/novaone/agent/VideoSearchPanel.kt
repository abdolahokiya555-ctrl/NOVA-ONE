package com.novaone.agent

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * In-chat federated video discovery. Google Video Search indexes public results
 * from multiple providers; playback is embedded only where the provider permits it.
 */
class VideoSearchPanel(context: Context) : LinearLayout(context) {
    private val dark = 0xFF101B2D.toInt()
    private val white = 0xFFF7F9FF.toInt()
    private val accent = 0xFF8DE8D4.toInt()
    private val muted = 0xFFB2BED2.toInt()
    private val queryInput = EditText(context)
    private val browser = WebView(context)
    private var activeQuery = ""
    private var activeMode = "video"
    private var activeEngine = "google"

    init {
        orientation = VERTICAL
        setPadding(dp(9), dp(9), dp(9), dp(9))
        background = rounded(0xFF17263B.toInt(), 18)

        addView(TextView(context).apply {
            text = "بحث الفيديو الذكي"
            textSize = 15f
            setTextColor(accent)
            typeface = Typeface.DEFAULT_BOLD
        })

        val searchRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        queryInput.apply {
            hint = "قلب على فيلم، شرح، مقطع..."
            textSize = 14f
            setSingleLine(true)
            setTextColor(white)
            setHintTextColor(muted)
            background = rounded(0xFF263A54.toInt(), 13)
            setPadding(dp(10), dp(7), dp(10), dp(7))
            setOnEditorActionListener { _, _, _ ->
                search(text.toString(), "all")
                true
            }
        }
        val go = Button(context).apply {
            text = "بحث"
            textSize = 12f
            setTextColor(dark)
            typeface = Typeface.DEFAULT_BOLD
            background = rounded(accent, 13)
            setOnClickListener { search(queryInput.text.toString(), "all") }
        }
        searchRow.addView(queryInput, LayoutParams(0, dp(46), 1f))
        searchRow.addView(go, LayoutParams(dp(65), dp(46)).apply { marginStart = dp(6) })
        addView(searchRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })

        val modes = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        listOf("فيديو" to "video", "الويب" to "web", "صور" to "images", "أخبار" to "news").forEach { (label, mode) ->
            modes.addView(Button(context).apply {
                text = label
                textSize = 11f
                minHeight = dp(36)
                setTextColor(white)
                background = rounded(0xFF344D6C.toInt(), 16)
                setOnClickListener { search(queryInput.text.toString().ifBlank { activeQuery }, "all", mode) }
            }, LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(5) })
        }
        addView(modes, LayoutParams(LayoutParams.MATCH_PARENT, dp(40)).apply { topMargin = dp(5) })

        val engines = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        listOf("Google" to "google", "Bing" to "bing", "DuckDuckGo" to "duckduckgo").forEach { (label, engine) ->
            engines.addView(Button(context).apply {
                text = label
                textSize = 10f
                minHeight = dp(34)
                setTextColor(white)
                background = rounded(0xFF293B55.toInt(), 15)
                setOnClickListener { search(queryInput.text.toString().ifBlank { activeQuery }, "all", activeMode, engine) }
            }, LayoutParams(0, dp(34), 1f).apply { marginEnd = dp(5) })
        }
        addView(engines, LayoutParams(LayoutParams.MATCH_PARENT, dp(38)).apply { topMargin = dp(2) })

        val sources = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val chips = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        listOf(
            "الكل" to "all",
            "YouTube" to "youtube.com",
            "TikTok" to "tiktok.com",
            "Instagram" to "instagram.com",
            "Netflix" to "netflix.com",
            "Facebook" to "facebook.com",
            "Vimeo" to "vimeo.com",
            "Dailymotion" to "dailymotion.com",
            "Prime Video" to "primevideo.com",
            "Disney+" to "disneyplus.com",
            "Crunchyroll" to "crunchyroll.com",
            "Archive" to "archive.org"
        ).forEach { (label, source) ->
            chips.addView(Button(context).apply {
                text = label
                textSize = 10f
                minHeight = dp(36)
                setPadding(dp(8), 0, dp(8), 0)
                setTextColor(white)
                background = rounded(0xFF2A3C56.toInt(), 18)
                setOnClickListener { search(queryInput.text.toString().ifBlank { activeQuery }, source) }
            }, LayoutParams(LayoutParams.WRAP_CONTENT, dp(36)).apply { marginEnd = dp(5) })
        }
        sources.addView(chips)
        addView(sources, LayoutParams(LayoutParams.MATCH_PARENT, dp(42)).apply { topMargin = dp(6) })

        browser.apply {
            setBackgroundColor(dark)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.safeBrowsingEnabled = true
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val url = request.url
                    val host = url.host.orEmpty().lowercase()
                    if (host == "youtu.be" || host.endsWith("youtube.com")) {
                        val videoId = when {
                            host == "youtu.be" -> url.lastPathSegment
                            url.path == "/watch" -> url.getQueryParameter("v")
                            url.path?.startsWith("/shorts/") == true -> url.pathSegments.getOrNull(1)
                            url.path?.startsWith("/embed/") == true -> url.pathSegments.getOrNull(1)
                            else -> null
                        }
                        if (!videoId.isNullOrBlank() && videoId.matches(Regex("[A-Za-z0-9_-]{6,20}"))) {
                            view.loadUrl("https://www.youtube-nocookie.com/embed/$videoId?autoplay=0&rel=0")
                            return true
                        }
                    }
                    if (host == "netflix.com" || host.endsWith(".netflix.com")) {
                        Toast.makeText(context, "Netflix كيتطلب التطبيق أو المتصفح الرسمي والاشتراك ديالك.", Toast.LENGTH_LONG).show()
                    }
                    return false
                }
            }
        }
        addView(browser, LayoutParams(LayoutParams.MATCH_PARENT, dp(360)).apply { topMargin = dp(7) })
        addView(TextView(context).apply {
            text = "النتائج من فهرسة الويب العامة. تشغيل Netflix والمحتوى المحمي كيبقى عبر التطبيق الرسمي؛ بعض المواقع كتمنع العرض المضمّن."
            textSize = 10f
            setTextColor(muted)
            setPadding(dp(3), dp(6), dp(3), 0)
        })
    }

    fun search(query: String, source: String = "all", mode: String = activeMode, engine: String = activeEngine) {
        val clean = query.trim()
        if (clean.isBlank()) {
            Toast.makeText(context, "كتب موضوع البحث أولاً.", Toast.LENGTH_SHORT).show()
            return
        }
        activeQuery = clean
        activeMode = mode
        activeEngine = engine
        queryInput.setText(clean)
        val scoped = if (source == "all") clean else "$clean site:$source"
        val encoded = URLEncoder.encode(scoped, StandardCharsets.UTF_8.name())
        val destination = when (activeEngine) {
            "bing" -> when (activeMode) {
                "video" -> "https://www.bing.com/videos/search?q=$encoded"
                "images" -> "https://www.bing.com/images/search?q=$encoded"
                "news" -> "https://www.bing.com/news/search?q=$encoded"
                else -> "https://www.bing.com/search?q=$encoded"
            }
            "duckduckgo" -> when (activeMode) {
                "video" -> "https://duckduckgo.com/?q=$encoded&iax=videos&ia=videos"
                "images" -> "https://duckduckgo.com/?q=$encoded&iax=images&ia=images"
                "news" -> "https://duckduckgo.com/?q=$encoded&ia=news"
                else -> "https://duckduckgo.com/?q=$encoded&ia=web"
            }
            else -> {
                val type = when (activeMode) { "images" -> "&tbm=isch"; "news" -> "&tbm=nws"; "video" -> "&tbm=vid"; else -> "" }
                "https://www.google.com/search?igu=1$type&q=$encoded"
            }
        }
        browser.loadUrl(destination)
        if (visibility != View.VISIBLE) visibility = View.VISIBLE
    }

    fun openCurrentExternally() {
        val url = browser.url ?: return
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        fun extractMode(message: String): String = when {
            message.startsWith("بحث ويب") || message.startsWith("بحث في الويب") || message.startsWith("search web", ignoreCase = true) -> "web"
            message.startsWith("بحث صور") || message.startsWith("بحث عن صور") -> "images"
            message.startsWith("بحث أخبار") || message.startsWith("بحث عن أخبار") -> "news"
            else -> "video"
        }

        fun extractQuery(message: String): String? {
            val text = message.trim()
            val patterns = listOf(
                Regex("^(?:بحث فيديو|قلب على فيديو|قلب ليا على فيديو|بحث عن فيديو|بحث على فيديو|قلب على مقاطع|وريني فيديوهات|ابحث عن فيديو|ابحث عن فيلم|قلب على فيلم|قلب ليا على فيلم|بحث عن فيلم|بغيت نشوف فيديو|بحث ويب|بحث في الويب|بحث صور|بحث عن صور|بحث أخبار|بحث عن أخبار)\\s*[:：-]?\\s*", RegexOption.IGNORE_CASE),
                Regex("^(?:video search|search videos|find videos|search movie)\\s*[:：-]?\\s*", RegexOption.IGNORE_CASE)
            )
            for (pattern in patterns) {
                if (pattern.containsMatchIn(text)) return text.replaceFirst(pattern, "").trim().ifBlank { "أبرز الفيديوهات الرائجة" }
            }
            return null
        }
    }
}
