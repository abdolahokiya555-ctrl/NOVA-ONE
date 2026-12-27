package com.novaone.agent.autonomy

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object WorkspacePathPolicy {
    fun resolve(root: File, rawPath: String): File? {
        val normalized = rawPath.trim().replace('\\', '/')
        if (normalized.isBlank() || normalized.startsWith("/") || normalized.contains(':')) return null
        val rootFile = runCatching { root.canonicalFile }.getOrNull() ?: return null
        val candidate = runCatching { File(rootFile, normalized).canonicalFile }.getOrNull() ?: return null
        return candidate.takeIf { isInside(rootFile, it) }
    }

    fun isInside(root: File, file: File): Boolean {
        val rootPath = runCatching { root.canonicalPath }.getOrNull() ?: return false
        val path = runCatching { file.canonicalPath }.getOrNull() ?: return false
        return path == rootPath || path.startsWith(rootPath + File.separator)
    }
}

/**
 * Real, app-private project workspace. All paths are confined to filesDir/nova_workspace.
 * User files outside this workspace are never read or modified by these tools.
 */
class WorkspaceToolPack(context: Context) {
    private val appContext = context.applicationContext
    private val root = File(appContext.filesDir, "nova_workspace").apply { mkdirs() }
    private val maxTextBytes = 1_000_000L
    private val maxReadChunkBytes = 24_000
    private val maxEntries = 300

    fun registerInto(registry: ToolRegistry) {
        registry.register(object : NovaTool {
            override val spec = ToolSpec(
                "workspace.list_files",
                "List files in NOVA's private project workspace. Use this to inspect project structure before editing.",
                ToolRisk.READ_ONLY,
                mapOf("directory" to "Optional relative directory; omit for workspace root")
            )
            override suspend fun execute(arguments: Map<String, String>, context: ToolExecutionContext): ToolOutcome =
                withContext(Dispatchers.IO) {
                    val dir = resolve(arguments["directory"].orEmpty().ifBlank { "." })
                        ?: return@withContext ToolOutcome(false, false, "Invalid workspace directory.")
                    if (!dir.exists() || !dir.isDirectory) return@withContext ToolOutcome(false, false, "Directory does not exist.")
                    val items = dir.walkTopDown().filter { it != dir && it.isFile }
                        .filter { safeInside(it) }.take(maxEntries).map {
                            it.relativeTo(root).invariantSeparatorsPath + " (" + it.length() + " bytes)"
                        }.toList()
                    ToolOutcome(
                        true, true,
                        if (items.isEmpty()) "Workspace directory is empty." else "Workspace files listed.",
                        mapOf("directory" to dir.relativeTo(root).invariantSeparatorsPath, "files" to items.joinToString("\n"))
                    )
                }
        })

        registry.register(object : NovaTool {
            override val spec = ToolSpec(
                "workspace.read_file",
                "Read a bounded UTF-8 line range from a text file in NOVA's private project workspace. File contents are shared with the configured AI model, so user approval is required.",
                ToolRisk.PRIVATE_DATA,
                mapOf(
                    "path" to "Workspace-relative file path",
                    "start_line" to "Optional 1-based first line for large files",
                    "end_line" to "Optional 1-based last line; keep the requested range small"
                )
            )
            override suspend fun execute(arguments: Map<String, String>, context: ToolExecutionContext): ToolOutcome =
                withContext(Dispatchers.IO) {
                    val file = resolve(arguments["path"].orEmpty())
                        ?: return@withContext ToolOutcome(false, false, "Invalid workspace file path.")
                    if (!file.isFile || !safeInside(file)) return@withContext ToolOutcome(false, false, "Workspace file does not exist.")
                    if (file.length() > maxTextBytes) return@withContext ToolOutcome(false, false, "File is too large for text inspection (1 MB limit).")
                    val bytes = file.readBytes()
                    if (bytes.any { it == 0.toByte() }) return@withContext ToolOutcome(false, false, "Binary files cannot be read as text.")
                    val allLines = bytes.toString(Charsets.UTF_8).lineSequence().toList()
                    val startLine = arguments["start_line"]?.toIntOrNull() ?: 1
                    val endLine = arguments["end_line"]?.toIntOrNull() ?: allLines.size
                    if (startLine < 1 || endLine < startLine || startLine > allLines.size) {
                        return@withContext ToolOutcome(false, false, "Invalid line range. Lines are 1-based and must be within the file.")
                    }
                    val selectedLines = allLines.drop(startLine - 1).take((endLine - startLine + 1).coerceAtMost(500))
                    val text = selectedLines.joinToString("\n")
                    val chunkBytes = text.toByteArray(Charsets.UTF_8).size
                    if (chunkBytes > maxReadChunkBytes) {
                        return@withContext ToolOutcome(false, false, "Requested text chunk is too large. Read a smaller line range (maximum 24 KB per call).")
                    }
                    ToolOutcome(true, true, "Workspace text file range read.", mapOf(
                        "path" to file.relativeTo(root).invariantSeparatorsPath,
                        "content" to text,
                        "startLine" to startLine.toString(),
                        "endLine" to (startLine + selectedLines.size - 1).toString(),
                        "totalLines" to allLines.size.toString(),
                        "bytes" to chunkBytes.toString()
                    ))
                }
        })

        registry.register(object : NovaTool {
            override val spec = ToolSpec(
                "workspace.create_file",
                "Create a new UTF-8 text or source-code file inside NOVA's private project workspace. Existing files are never overwritten.",
                ToolRisk.REVERSIBLE,
                mapOf("path" to "Workspace-relative path including filename", "content" to "Complete UTF-8 file contents")
            )
            override suspend fun execute(arguments: Map<String, String>, context: ToolExecutionContext): ToolOutcome =
                withContext(Dispatchers.IO) {
                    val file = resolve(arguments["path"].orEmpty())
                        ?: return@withContext ToolOutcome(false, false, "Invalid workspace file path.")
                    val text = arguments["content"].orEmpty()
                    if (text.toByteArray(Charsets.UTF_8).size > maxTextBytes) {
                        return@withContext ToolOutcome(false, false, "Text file exceeds the 1 MB limit.")
                    }
                    if (file.exists()) return@withContext ToolOutcome(false, false, "File already exists; use workspace.replace_text for a deliberate edit.")
                    if (!file.parentFile?.mkdirs().let { it == true || file.parentFile?.isDirectory == true }) {
                        return@withContext ToolOutcome(false, false, "Could not create the parent directory.")
                    }
                    if (!file.createNewFile()) return@withContext ToolOutcome(false, false, "Could not create the file.")
                    try {
                        file.writeText(text, Charsets.UTF_8)
                        val verified = file.isFile && file.readText(Charsets.UTF_8) == text
                        if (!verified) {
                            file.delete()
                            return@withContext ToolOutcome(false, false, "File was written but read-back verification failed.")
                        }
                        ToolOutcome(true, true, "New workspace file created and read-back verified.", mapOf(
                            "path" to file.relativeTo(root).invariantSeparatorsPath,
                            "bytes" to file.length().toString()
                        ))
                    } catch (error: Exception) {
                        file.delete()
                        ToolOutcome(false, false, "File creation failed: ${error.message ?: error.javaClass.simpleName}", recoverable = true)
                    }
                }
        })

        registry.register(object : NovaTool {
            override val spec = ToolSpec(
                "workspace.replace_text",
                "Replace one exact, unique text occurrence in a UTF-8 file inside NOVA's private workspace. The old and new text must be supplied explicitly; user approval is required.",
                ToolRisk.DESTRUCTIVE,
                mapOf(
                    "path" to "Workspace-relative file path",
                    "expected_text" to "Exact existing text to replace; must occur exactly once",
                    "replacement_text" to "Replacement text"
                )
            )
            override suspend fun execute(arguments: Map<String, String>, context: ToolExecutionContext): ToolOutcome =
                withContext(Dispatchers.IO) {
                    val file = resolve(arguments["path"].orEmpty())
                        ?: return@withContext ToolOutcome(false, false, "Invalid workspace file path.")
                    if (!file.isFile || !safeInside(file)) return@withContext ToolOutcome(false, false, "Workspace file does not exist.")
                    if (file.length() > maxTextBytes) return@withContext ToolOutcome(false, false, "File exceeds the 1 MB editing limit.")
                    val oldText = arguments["expected_text"] ?: return@withContext ToolOutcome(false, false, "expected_text is required.")
                    val newText = arguments["replacement_text"] ?: return@withContext ToolOutcome(false, false, "replacement_text is required.")
                    if (oldText.isEmpty()) return@withContext ToolOutcome(false, false, "Empty search text is not allowed.")
                    val original = file.readText(Charsets.UTF_8)
                    val first = original.indexOf(oldText)
                    if (first < 0 || original.indexOf(oldText, first + oldText.length) >= 0) {
                        return@withContext ToolOutcome(false, false, "Expected text must occur exactly once; no changes were made.")
                    }
                    val updated = original.replaceRange(first, first + oldText.length, newText)
                    if (updated.toByteArray(Charsets.UTF_8).size > maxTextBytes) {
                        return@withContext ToolOutcome(false, false, "Edited file exceeds the 1 MB limit.")
                    }
                    val temp = File(file.parentFile, file.name + ".nova-tmp")
                    try {
                        temp.writeText(updated, Charsets.UTF_8)
                        if (temp.readText(Charsets.UTF_8) != updated || !temp.renameTo(file)) {
                            temp.delete()
                            return@withContext ToolOutcome(false, false, "Atomic file replacement failed; original file was preserved.")
                        }
                        ToolOutcome(true, true, "Unique text occurrence replaced and verified.", mapOf(
                            "path" to file.relativeTo(root).invariantSeparatorsPath,
                            "bytes" to file.length().toString()
                        ))
                    } catch (error: Exception) {
                        temp.delete()
                        ToolOutcome(false, false, "File edit failed: ${error.message ?: error.javaClass.simpleName}", recoverable = true)
                    }
                }
        })

        registry.register(object : NovaTool {
            override val spec = ToolSpec(
                "workspace.copy_file",
                "Copy a user-imported or existing workspace asset into a project folder without modifying the source. Supports binary assets up to 100 MB; the destination must not already exist.",
                ToolRisk.REVERSIBLE,
                mapOf("source" to "Existing workspace-relative source file", "destination" to "New workspace-relative destination path")
            )
            override suspend fun execute(arguments: Map<String, String>, context: ToolExecutionContext): ToolOutcome =
                withContext(Dispatchers.IO) {
                    val source = resolve(arguments["source"].orEmpty())
                        ?: return@withContext ToolOutcome(false, false, "Invalid source path.")
                    val destination = resolve(arguments["destination"].orEmpty())
                        ?: return@withContext ToolOutcome(false, false, "Invalid destination path.")
                    if (!source.isFile || !safeInside(source)) return@withContext ToolOutcome(false, false, "Source file does not exist.")
                    if (destination.exists()) return@withContext ToolOutcome(false, false, "Destination already exists; no file was overwritten.")
                    if (source.length() > 100L * 1024L * 1024L) return@withContext ToolOutcome(false, false, "Binary asset copy limit is 100 MB.")
                    if (!destination.parentFile?.mkdirs().let { it == true || destination.parentFile?.isDirectory == true }) {
                        return@withContext ToolOutcome(false, false, "Could not create destination folder.")
                    }
                    try {
                        source.inputStream().use { input ->
                            destination.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
                        }
                        val sourceHash = sha256(source)
                        val destinationHash = sha256(destination)
                        val verified = source.length() == destination.length() && sourceHash == destinationHash
                        if (!verified) {
                            destination.delete()
                            return@withContext ToolOutcome(false, false, "Copied asset failed SHA-256 verification.")
                        }
                        ToolOutcome(true, true, "Asset copied and SHA-256 verified.", mapOf(
                            "source" to source.relativeTo(root).invariantSeparatorsPath,
                            "destination" to destination.relativeTo(root).invariantSeparatorsPath,
                            "bytes" to destination.length().toString(),
                            "sha256" to destinationHash
                        ))
                    } catch (error: Exception) {
                        destination.delete()
                        ToolOutcome(false, false, "Asset copy failed: ${error.message ?: error.javaClass.simpleName}", recoverable = true)
                    }
                }
        })

        registry.register(object : NovaTool {
            override val spec = ToolSpec(
                "godot.validate_project",
                "Statically validate a Godot 4 project in the private workspace: project.godot, configured main scene, and every res:// reference in that scene. This does not claim the Godot engine has imported or run the project.",
                ToolRisk.READ_ONLY,
                mapOf("directory" to "Workspace-relative Godot project directory containing project.godot")
            )
            override suspend fun execute(arguments: Map<String, String>, context: ToolExecutionContext): ToolOutcome =
                withContext(Dispatchers.IO) {
                    val dir = resolve(arguments["directory"].orEmpty())
                        ?: return@withContext ToolOutcome(false, false, "Invalid Godot project directory.")
                    if (!dir.isDirectory || !safeInside(dir)) return@withContext ToolOutcome(false, false, "Godot project directory does not exist.")
                    val project = File(dir, "project.godot")
                    if (!project.isFile) return@withContext ToolOutcome(false, false, "project.godot is missing.")
                    if (project.length() > maxTextBytes) return@withContext ToolOutcome(false, false, "project.godot is too large to validate.")
                    val projectText = project.readText(Charsets.UTF_8)
                    val mainSceneLine = projectText.lineSequence().firstOrNull { it.trim().startsWith("run/main_scene") }
                    val mainSceneRef = mainSceneLine?.substringAfter('=')?.trim()?.trim('"').orEmpty()
                    if (!mainSceneRef.startsWith("res://")) {
                        return@withContext ToolOutcome(false, false, "project.godot must configure run/main_scene with a res:// path.")
                    }
                    val sceneRelative = mainSceneRef.removePrefix("res://")
                    val scene = File(dir, sceneRelative).canonicalFile
                    if (!safeInside(scene) || !scene.isFile) {
                        return@withContext ToolOutcome(false, false, "Configured main scene is missing or escapes the project directory.")
                    }
                    if (scene.length() > maxTextBytes) return@withContext ToolOutcome(false, false, "Main scene is too large to validate.")
                    val sceneText = scene.readText(Charsets.UTF_8)
                    val refs = Regex("""res://([A-Za-z0-9_./-]+)""").findAll(sceneText)
                        .map { it.groupValues[1] }.toSet()
                    val missing = refs.filter { ref ->
                        val target = runCatching { File(dir, ref).canonicalFile }.getOrNull()
                        target == null || !safeInside(target) || !target.isFile
                    }
                    val scripts = dir.walkTopDown().filter { it.isFile && it.extension.equals("gd", true) && safeInside(it) }
                        .take(maxEntries + 1).count()
                    if (missing.isNotEmpty()) {
                        return@withContext ToolOutcome(false, false, "Godot scene has unresolved res:// references: ${missing.joinToString()}")
                    }
                    ToolOutcome(true, true, "Static Godot project validation passed. Engine import and runtime execution were not performed.", mapOf(
                        "validationScope" to "project settings, main scene, scene resource references",
                        "engineImport" to "not_performed",
                        "mainScene" to mainSceneRef,
                        "resolvedReferences" to refs.size.toString(),
                        "gdscriptFiles" to scripts.toString()
                    ))
                }
        })

        registry.register(object : NovaTool {
            override val spec = ToolSpec(
                "workspace.export_zip",
                "Package the private NOVA workspace or one project subdirectory into a ZIP in Downloads. Export requires its own explicit approval.",
                ToolRisk.FILE_EXPORT,
                mapOf("directory" to "Optional workspace-relative directory to export; omit for all workspace files")
            )
            override suspend fun execute(arguments: Map<String, String>, context: ToolExecutionContext): ToolOutcome =
                withContext(Dispatchers.IO) {
                    if (Build.VERSION.SDK_INT < 29) return@withContext ToolOutcome(false, false, "ZIP export to Downloads requires Android 10 or newer.")
                    val dir = resolve(arguments["directory"].orEmpty().ifBlank { "." })
                        ?: return@withContext ToolOutcome(false, false, "Invalid export directory.")
                    if (!dir.isDirectory || !safeInside(dir)) return@withContext ToolOutcome(false, false, "Export directory does not exist.")
                    val files = dir.walkTopDown().filter { it.isFile && safeInside(it) }.take(maxEntries + 1).toList()
                    if (files.size > maxEntries) return@withContext ToolOutcome(false, false, "Project exceeds the 300-file export limit.")
                    if (files.isEmpty()) return@withContext ToolOutcome(false, false, "Nothing to export.")
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, "NOVA_Workspace_${System.currentTimeMillis()}.zip")
                        put(MediaStore.MediaColumns.MIME_TYPE, "application/zip")
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/NOVA-ONE")
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                    val uri = appContext.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: return@withContext ToolOutcome(false, false, "Could not create ZIP in Downloads.")
                    try {
                        appContext.contentResolver.openOutputStream(uri)?.use { raw ->
                            ZipOutputStream(raw).use { zip ->
                                files.forEach { file ->
                                    val relative = file.relativeTo(dir).invariantSeparatorsPath
                                    zip.putNextEntry(ZipEntry(relative))
                                    file.inputStream().use { it.copyTo(zip) }
                                    zip.closeEntry()
                                }
                            }
                        } ?: error("Could not open ZIP output stream.")
                        val names = appContext.contentResolver.openInputStream(uri)?.use { raw ->
                            ZipInputStream(raw).use { zip ->
                                buildList {
                                    while (true) {
                                        val entry = zip.nextEntry ?: break
                                        add(entry.name)
                                        zip.closeEntry()
                                    }
                                }
                            }
                        }.orEmpty()
                        val expected = files.map { it.relativeTo(dir).invariantSeparatorsPath }.toSet()
                        if (!names.toSet().containsAll(expected)) error("ZIP verification found missing project files.")
                        appContext.contentResolver.update(uri, ContentValues().apply {
                            put(MediaStore.MediaColumns.IS_PENDING, 0)
                        }, null, null)
                        ToolOutcome(true, true, "Workspace ZIP exported and all ${expected.size} files verified.", mapOf(
                            "uri" to uri.toString(),
                            "files" to expected.joinToString("\n"),
                            "count" to expected.size.toString()
                        ))
                    } catch (error: Exception) {
                        appContext.contentResolver.delete(uri, null, null)
                        ToolOutcome(false, false, "ZIP export failed: ${error.message ?: error.javaClass.simpleName}", recoverable = true)
                    }
                }
        })
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun resolve(rawPath: String): File? = WorkspacePathPolicy.resolve(root, rawPath)

    private fun safeInside(file: File): Boolean = WorkspacePathPolicy.isInside(root, file)
}
