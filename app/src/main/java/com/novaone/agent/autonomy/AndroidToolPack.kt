package com.novaone.agent.autonomy

import android.content.Context
import com.novaone.agent.GodotProjectBuilder
import com.novaone.agent.executor.ActionExecutor
import com.novaone.agent.executor.ActionStatus
import com.novaone.agent.executor.NovaAction
import com.novaone.agent.executor.NovaCommand
import java.util.UUID
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.zip.ZipInputStream

/** Real Android actions routed through NOVA's existing verified executor. */
class AndroidToolPack(private val executor: ActionExecutor, private val context: Context) {
    fun registerInto(registry: ToolRegistry) {
        registry.register(actionTool("android.launch_app", "Open an installed Android application by its visible launcher label or package name.", ToolRisk.REVERSIBLE, NovaAction.OPEN_APP, mapOf(
            "label" to "Visible app name, for example YouTube",
            "package" to "Optional Android package name"
        )))
        registry.register(actionTool(
            "android.open_url",
            "Open an HTTP or HTTPS web address in the user's default browser. The exact URL is shown for user approval before opening.",
            ToolRisk.EXTERNAL_SIDE_EFFECT,
            NovaAction.OPEN_URL,
            mapOf("url" to "A complete HTTP or HTTPS URL")
        ))
        registry.register(object : NovaTool {
            override val spec = ToolSpec(
                "browser.search",
                "Search the public web by opening a Google search results page in the default browser. NOVA can then request a screen observation to inspect visible results. The search query and destination are shown for approval.",
                ToolRisk.EXTERNAL_SIDE_EFFECT,
                mapOf("query" to "Specific web search query")
            )
            override suspend fun execute(arguments: Map<String, String>, context: ToolExecutionContext): ToolOutcome {
                val query = arguments["query"]?.trim().orEmpty()
                if (query.isBlank()) return ToolOutcome(false, false, "A search query is required.")
                val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
                val url = "https://www.google.com/search?q=$encoded"
                val result = executor.execute(NovaCommand(
                    commandId = UUID.randomUUID().toString(),
                    intent = "browser.search",
                    action = NovaAction.OPEN_URL,
                    params = mapOf("url" to url),
                    requiresConfirmation = false
                ))
                val verified = result.status == ActionStatus.VERIFIED_SUCCESS
                val accepted = verified || result.status == ActionStatus.UNVERIFIED
                return ToolOutcome(
                    accepted,
                    verified,
                    "${result.code}: ${result.message}",
                    result.evidence + mapOf("query" to query, "searchUrl" to url),
                    result.recoverable
                )
            }
        })
        registry.register(actionTool("android.tap_text", "Tap a visible accessibility control by its exact or partial displayed text.", ToolRisk.EXTERNAL_SIDE_EFFECT, NovaAction.ACCESSIBILITY_TAP, mapOf("text" to "Visible control text")))
        registry.register(actionTool("android.type_text", "Type text into the currently focused field in the foreground app.", ToolRisk.EXTERNAL_SIDE_EFFECT, NovaAction.ACCESSIBILITY_TYPE, mapOf("text" to "Text to enter")))
        registry.register(actionTool(
            "android.tap_point",
            "Tap a visible screen position using normalized x/y coordinates from the latest screen observation. Coordinates range from 0.0 to 1.0. Use only when text-based tapping cannot target the control.",
            ToolRisk.EXTERNAL_SIDE_EFFECT,
            NovaAction.ACCESSIBILITY_TAP_POINT,
            mapOf("x" to "Horizontal screen coordinate from 0.0 to 1.0", "y" to "Vertical screen coordinate from 0.0 to 1.0")
        ))
        registry.register(actionTool(
            "android.swipe",
            "Perform a short screen swipe or drag using normalized start/end coordinates from the latest screen observation. Duration must be 100-2000 ms. Use for sliders and timeline gestures.",
            ToolRisk.EXTERNAL_SIDE_EFFECT,
            NovaAction.ACCESSIBILITY_SWIPE,
            mapOf(
                "start_x" to "Start horizontal coordinate from 0.0 to 1.0",
                "start_y" to "Start vertical coordinate from 0.0 to 1.0",
                "end_x" to "End horizontal coordinate from 0.0 to 1.0",
                "end_y" to "End vertical coordinate from 0.0 to 1.0",
                "duration_ms" to "Gesture duration between 100 and 2000 milliseconds"
            )
        ))

        registry.register(actionTool("android.scroll_forward", "Scroll the current foreground screen down.", ToolRisk.REVERSIBLE, NovaAction.ACCESSIBILITY_SCROLL_FORWARD))
        registry.register(actionTool("android.scroll_backward", "Scroll the current foreground screen up.", ToolRisk.REVERSIBLE, NovaAction.ACCESSIBILITY_SCROLL_BACKWARD))
        registry.register(actionTool("android.go_back", "Navigate back in the foreground app.", ToolRisk.REVERSIBLE, NovaAction.GLOBAL_BACK))
        registry.register(actionTool("android.go_home", "Return to the Android home screen.", ToolRisk.REVERSIBLE, NovaAction.GLOBAL_HOME))
        registry.register(object : NovaTool {
            override val spec = ToolSpec(
                "godot.export_horror_starter",
                "Create and export the existing Godot 4 procedural 3D horror starter project as a ZIP in Downloads. This is a starter project, not a complete online multiplayer game.",
                ToolRisk.FILE_EXPORT
            )
            override suspend fun execute(arguments: Map<String, String>, context: ToolExecutionContext): ToolOutcome {
                val uri = withContext(Dispatchers.IO) {
                    GodotProjectBuilder.createHorrorGame(this@AndroidToolPack.context)
                }
                val entries = withContext(Dispatchers.IO) {
                    this@AndroidToolPack.context.contentResolver.openInputStream(uri)?.use { raw ->
                        ZipInputStream(raw).use { zip ->
                            val names = linkedSetOf<String>()
                            while (true) {
                                val entry = zip.nextEntry ?: break
                                names += entry.name
                                zip.closeEntry()
                            }
                            names
                        }
                    }.orEmpty()
                }
                val requiredEntries = setOf(
                    "NOVA_Haunted_House/project.godot",
                    "NOVA_Haunted_House/main.tscn",
                    "NOVA_Haunted_House/scripts/main.gd",
                    "NOVA_Haunted_House/README_AR.md"
                )
                val verified = entries.containsAll(requiredEntries)
                if (!verified) return ToolOutcome(
                    false, false,
                    "Godot ZIP is missing required project files: ${(requiredEntries - entries).joinToString()}"
                )
                return ToolOutcome(
                    success = true,
                    verified = true,
                    summary = "Godot horror starter ZIP exported and reopened successfully.",
                    evidence = mapOf("uri" to uri.toString(), "format" to "Godot 4 project ZIP", "reopened" to "true")
                )
            }
        })
        registry.register(object : NovaTool {
            override val spec = ToolSpec(
                "android.observe_screen",
                "Read visible labels, controls, and their screen bounds, and capture a downscaled screenshot of the current app window. Password and editable-field text is filtered from the accessibility tree; the image may still contain sensitive screen content and is shared with Gemini only after explicit user approval.",
                ToolRisk.PRIVATE_DATA
            )
            override suspend fun execute(arguments: Map<String, String>, context: ToolExecutionContext): ToolOutcome {
                val snapshot = com.novaone.agent.NovaAccessibilityService.observeCurrentScreen()
                    ?: return ToolOutcome(false, false, "No readable foreground screen. Enable NOVA Accessibility and open a normal app screen.")
                return ToolOutcome(
                    success = true,
                    verified = true,
                    summary = "Foreground screen observed.",
                    evidence = snapshot
                )
            }
        })
    }

    private fun actionTool(
        id: String,
        description: String,
        risk: ToolRisk,
        action: NovaAction,
        schema: Map<String, String> = emptyMap()
    ) = object : NovaTool {
        override val spec = ToolSpec(id, description, risk, schema)

        override suspend fun execute(arguments: Map<String, String>, context: ToolExecutionContext): ToolOutcome {
            val params = when (action) {
                NovaAction.OPEN_URL -> mapOf("url" to arguments["url"].orEmpty())
                NovaAction.OPEN_APP -> buildMap {
                    arguments["label"]?.trim()?.takeIf { it.isNotEmpty() }?.let { put("label", it) }
                    arguments["package"]?.trim()?.takeIf { it.isNotEmpty() }?.let { put("package", it) }
                }
                NovaAction.ACCESSIBILITY_TAP, NovaAction.ACCESSIBILITY_TYPE ->
                    mapOf("text" to arguments["text"].orEmpty())
                NovaAction.ACCESSIBILITY_TAP_POINT -> mapOf(
                    "x" to arguments["x"].orEmpty(), "y" to arguments["y"].orEmpty()
                )
                NovaAction.ACCESSIBILITY_SWIPE -> mapOf(
                    "start_x" to arguments["start_x"].orEmpty(),
                    "start_y" to arguments["start_y"].orEmpty(),
                    "end_x" to arguments["end_x"].orEmpty(),
                    "end_y" to arguments["end_y"].orEmpty(),
                    "duration_ms" to arguments["duration_ms"].orEmpty().ifBlank { "450" }
                )
                else -> emptyMap()
            }
            if (action == NovaAction.OPEN_URL && params["url"].isNullOrBlank()) {
                return ToolOutcome(false, false, "A web URL is required.")
            }
            if (action == NovaAction.OPEN_APP && params.isEmpty()) {
                return ToolOutcome(false, false, "Provide an app label or package name.")
            }
            if (action in setOf(NovaAction.ACCESSIBILITY_TAP, NovaAction.ACCESSIBILITY_TYPE) &&
                params["text"].isNullOrBlank()) {
                return ToolOutcome(false, false, "Required text argument is missing.")
            }
            if (action == NovaAction.ACCESSIBILITY_TAP_POINT) {
                val x = params["x"]?.toFloatOrNull()
                val y = params["y"]?.toFloatOrNull()
                if (x == null || y == null || x !in 0f..1f || y !in 0f..1f) {
                    return ToolOutcome(false, false, "Tap coordinates must be normalized numbers between 0.0 and 1.0.")
                }
            }
            if (action == NovaAction.ACCESSIBILITY_SWIPE) {
                val coords = listOf("start_x", "start_y", "end_x", "end_y").map { params[it]?.toFloatOrNull() }
                val duration = params["duration_ms"]?.toLongOrNull()
                if (coords.any { it == null || it !in 0f..1f } || duration == null || duration !in 100L..2000L) {
                    return ToolOutcome(false, false, "Swipe coordinates must be between 0.0 and 1.0 and duration between 100 and 2000 ms.")
                }
            }
            val command = NovaCommand(
                commandId = UUID.randomUUID().toString(),
                intent = id,
                action = action,
                params = params,
                requiresConfirmation = false
            )
            val result = executor.execute(command)
            val verified = result.status == ActionStatus.VERIFIED_SUCCESS
            val accepted = result.status == ActionStatus.VERIFIED_SUCCESS || result.status == ActionStatus.UNVERIFIED
            return ToolOutcome(
                success = accepted,
                verified = verified,
                summary = "${result.code}: ${result.message}",
                evidence = result.evidence,
                recoverable = result.recoverable
            )
        }
    }
}
