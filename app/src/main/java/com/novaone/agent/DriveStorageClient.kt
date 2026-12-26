package com.novaone.agent

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.min

data class DriveStoredFile(
    val id: String,
    val name: String,
    val mimeType: String,
    val size: Long?,
    val modifiedTime: String?
)

/**
 * Google Drive storage adapter for NOVA-ONE.
 *
 * Uses the narrow drive.file OAuth scope and confines list/download/delete
 * operations to the app-created NOVA-ONE folder. It is storage only: Drive
 * does not execute models, Python, or Android code.
 */
class DriveStorageClient {
    companion object {
        const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"
        private const val API = "https://www.googleapis.com/drive/v3"
        private const val UPLOAD_API = "https://www.googleapis.com/upload/drive/v3"
        private const val FOLDER_NAME = "NOVA-ONE"
        private const val FOLDER_MIME = "application/vnd.google-apps.folder"
        private const val CHUNK_SIZE = 8 * 1024 * 1024
        private const val CONNECT_TIMEOUT_MS = 30_000
        private const val READ_TIMEOUT_MS = 120_000
    }

    suspend fun ensureAppFolder(accessToken: String): String = withContext(Dispatchers.IO) {
        requireToken(accessToken)
        val query = "name = '$FOLDER_NAME' and mimeType = '$FOLDER_MIME' and trashed = false and 'root' in parents"
        val url = "$API/files?q=${queryParam(query)}&spaces=drive&pageSize=20&fields=files(id,name,mimeType,parents)"
        val existing = getJson(url, accessToken).optJSONArray("files") ?: JSONArray()
        for (i in 0 until existing.length()) {
            val item = existing.optJSONObject(i) ?: continue
            if (item.optString("name") == FOLDER_NAME &&
                item.optString("mimeType") == FOLDER_MIME &&
                item.optString("id").isNotBlank()
            ) return@withContext item.getString("id")
        }

        val metadata = JSONObject()
            .put("name", FOLDER_NAME)
            .put("mimeType", FOLDER_MIME)
            .put("parents", JSONArray().put("root"))
            .put("appProperties", JSONObject().put("novaOwner", "nova-one"))
        postJson("$API/files?fields=id,name,mimeType", accessToken, metadata).getString("id")
    }

    suspend fun listFiles(accessToken: String, folderId: String): List<DriveStoredFile> =
        withContext(Dispatchers.IO) {
            requireToken(accessToken)
            requireFolderId(folderId)
            val query = "'$folderId' in parents and trashed = false"
            val url = "$API/files?q=${queryParam(query)}&spaces=drive&pageSize=100&orderBy=modifiedTime desc&fields=files(id,name,mimeType,size,modifiedTime,parents)"
            val files = getJson(url, accessToken).optJSONArray("files") ?: JSONArray()
            buildList {
                for (i in 0 until files.length()) {
                    val item = files.optJSONObject(i) ?: continue
                    val parents = item.optJSONArray("parents") ?: JSONArray()
                    if (!containsString(parents, folderId)) continue
                    val id = item.optString("id")
                    if (id.isBlank()) continue
                    add(
                        DriveStoredFile(
                            id = id,
                            name = item.optString("name", "ملف بلا اسم"),
                            mimeType = item.optString("mimeType", "application/octet-stream"),
                            size = item.optString("size").toLongOrNull(),
                            modifiedTime = item.optString("modifiedTime").takeIf(String::isNotBlank)
                        )
                    )
                }
            }
        }

    /**
     * Uploads through Drive's resumable upload protocol in bounded chunks.
     * The app folder ID is required so files cannot accidentally land elsewhere.
     */
    suspend fun uploadFile(
        accessToken: String,
        folderId: String,
        localFile: File,
        remoteName: String = localFile.name,
        mimeType: String = "application/octet-stream"
    ): DriveStoredFile = withContext(Dispatchers.IO) {
        requireToken(accessToken)
        requireFolderId(folderId)
        require(localFile.isFile && localFile.canRead()) { "الملف المحلي غير موجود أو غير قابل للقراءة." }
        require(localFile.length() > 0L) { "لا يمكن رفع ملف فارغ." }
        require(remoteName.isNotBlank() && remoteName.length <= 180 && !remoteName.contains('/') && !remoteName.contains('\\')) {
            "اسم الملف غير صالح."
        }
        require(mimeType.isNotBlank() && mimeType.length <= 120) { "نوع الملف غير صالح." }

        val total = localFile.length()
        val metadata = JSONObject()
            .put("name", remoteName)
            .put("mimeType", mimeType)
            .put("parents", JSONArray().put(folderId))
            .put("appProperties", JSONObject().put("novaOwner", "nova-one"))

        val init = connection(
            "$UPLOAD_API/files?uploadType=resumable&fields=id,name,mimeType,size,modifiedTime,parents",
            accessToken,
            "POST"
        )
        init.doOutput = true
        init.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        init.setRequestProperty("X-Upload-Content-Type", mimeType)
        init.setRequestProperty("X-Upload-Content-Length", total.toString())
        val metadataBytes = metadata.toString().toByteArray(Charsets.UTF_8)
        init.setFixedLengthStreamingMode(metadataBytes.size)
        init.outputStream.use { it.write(metadataBytes) }
        val initCode = init.responseCode
        if (initCode !in 200..299) throw httpError(init)
        val uploadUrl = init.getHeaderField("Location")
            ?: throw IOException("Drive did not return a resumable upload URL.")
        init.disconnect()

        var offset = 0L
        var completed: JSONObject? = null
        RandomAccessFile(localFile, "r").use { input ->
            val buffer = ByteArray(CHUNK_SIZE)
            var unchangedAcknowledgements = 0
            while (offset < total && completed == null) {
                val wanted = min(CHUNK_SIZE.toLong(), total - offset).toInt()
                input.seek(offset)
                input.readFully(buffer, 0, wanted)
                val end = offset + wanted - 1
                try {
                    val chunk = connection(uploadUrl, accessToken, "PUT")
                    chunk.doOutput = true
                    chunk.setRequestProperty("Content-Type", mimeType)
                    chunk.setRequestProperty("Content-Range", "bytes $offset-$end/$total")
                    chunk.setFixedLengthStreamingMode(wanted)
                    try {
                        chunk.outputStream.use { it.write(buffer, 0, wanted) }
                        val code = chunk.responseCode
                        when {
                            code == 308 -> {
                                val acknowledged = parseAcknowledgedOffset(chunk.getHeaderField("Range"))
                                if (acknowledged != null && acknowledged >= offset) {
                                    val nextOffset = acknowledged + 1L
                                    unchangedAcknowledgements = if (nextOffset == offset) {
                                        unchangedAcknowledgements + 1
                                    } else {
                                        0
                                    }
                                    offset = nextOffset
                                } else {
                                    unchangedAcknowledgements += 1
                                }
                            }
                            code in 200..299 -> completed = readJsonBody(chunk)
                            else -> throw httpError(chunk)
                        }
                    } finally {
                        chunk.disconnect()
                    }
                } catch (error: IOException) {
                    // Probe the resumable session before retrying so a lost response
                    // cannot cause already-accepted bytes to be uploaded twice.
                    val probe = connection(uploadUrl, accessToken, "PUT")
                    probe.doOutput = true
                    probe.setRequestProperty("Content-Range", "bytes */$total")
                    probe.setFixedLengthStreamingMode(0)
                    try {
                        probe.outputStream.use { }
                        val code = probe.responseCode
                        when {
                            code == 308 -> {
                                val acknowledged = parseAcknowledgedOffset(probe.getHeaderField("Range"))
                                if (acknowledged != null && acknowledged >= offset) {
                                    offset = acknowledged + 1L
                                    unchangedAcknowledgements = 0
                                } else {
                                    unchangedAcknowledgements += 1
                                }
                            }
                            code in 200..299 -> completed = readJsonBody(probe)
                            else -> throw httpError(probe)
                        }
                    } finally {
                        probe.disconnect()
                    }
                    if (completed == null && unchangedAcknowledgements > 3) throw error
                }
                if (unchangedAcknowledgements > 3) {
                    throw IOException("لم يؤكد Google Drive استلام جزء الرفع. أعد المحاولة مع اتصال أكثر استقراراً.")
                }
            }
        }
        val result = completed ?: throw IOException("انتهى الرفع دون استجابة نهائية من Google Drive.")
        DriveStoredFile(
            id = result.getString("id"),
            name = result.optString("name", remoteName),
            mimeType = result.optString("mimeType", mimeType),
            size = result.optString("size").toLongOrNull() ?: total,
            modifiedTime = result.optString("modifiedTime").takeIf(String::isNotBlank)
        )
    }

    suspend fun downloadFile(
        accessToken: String,
        folderId: String,
        fileId: String,
        destination: File
    ): File = withContext(Dispatchers.IO) {
        requireToken(accessToken)
        requireFolderId(folderId)
        requireFileId(fileId)
        val metadata = getJson("$API/files/${pathSegment(fileId)}?fields=id,name,mimeType,parents", accessToken)
        val parents = metadata.optJSONArray("parents") ?: JSONArray()
        require(containsString(parents, folderId)) { "هذا الملف ليس داخل مجلد NOVA-ONE." }

        val parent = destination.parentFile
            ?: throw IOException("مسار التنزيل المحلي غير صالح.")
        parent.mkdirs()
        val canonicalParent = parent.canonicalFile
        val canonicalDestination = destination.canonicalFile
        require(canonicalDestination.parentFile == canonicalParent) {
            "رفض التنزيل: الملف خارج مجلد التنزيل المحدد."
        }
        val temporary = File(canonicalParent, canonicalDestination.name + ".${System.nanoTime()}.part")
        val backup = File(canonicalParent, canonicalDestination.name + ".previous")
        val download = connection("$API/files/${pathSegment(fileId)}?alt=media", accessToken, "GET")
        try {
            val code = download.responseCode
            if (code !in 200..299) throw httpError(download)
            download.inputStream.buffered().use { input ->
                temporary.outputStream().buffered().use { output -> input.copyTo(output) }
            }
            if (backup.exists() && !backup.delete()) {
                throw IOException("تعذر إزالة نسخة التنزيل الاحتياطية القديمة.")
            }
            if (canonicalDestination.exists() && !canonicalDestination.renameTo(backup)) {
                throw IOException("تعذر حفظ الملف المحلي السابق قبل الاستبدال.")
            }
            if (!temporary.renameTo(canonicalDestination)) {
                if (backup.exists()) backup.renameTo(canonicalDestination)
                throw IOException("تعذر حفظ الملف الذي تم تنزيله.")
            }
            backup.delete()
            canonicalDestination
        } catch (error: Exception) {
            temporary.delete()
            throw error
        } finally {
            download.disconnect()
        }
    }

    /**
     * Permanently deletes only a file whose parent is the NOVA-ONE app folder.
     * The UI must ask for explicit confirmation before calling this method.
     */
    suspend fun deleteFile(accessToken: String, folderId: String, fileId: String) =
        withContext(Dispatchers.IO) {
            requireToken(accessToken)
            requireFolderId(folderId)
            requireFileId(fileId)
            val metadata = getJson("$API/files/${pathSegment(fileId)}?fields=id,mimeType,parents", accessToken)
            val parents = metadata.optJSONArray("parents") ?: JSONArray()
            require(containsString(parents, folderId)) { "رفض الحذف: الملف ليس داخل مجلد NOVA-ONE." }
            require(metadata.optString("mimeType") != FOLDER_MIME) { "حذف المجلد الرئيسي غير مسموح من هذه الواجهة." }

            val request = connection("$API/files/${pathSegment(fileId)}", accessToken, "DELETE")
            try {
                val code = request.responseCode
                if (code !in 200..299 && code != HttpURLConnection.HTTP_NO_CONTENT) {
                    throw httpError(request)
                }
            } finally {
                request.disconnect()
            }
        }

    private fun getJson(url: String, token: String): JSONObject {
        val request = connection(url, token, "GET")
        return try {
            val code = request.responseCode
            if (code !in 200..299) throw httpError(request)
            readJsonBody(request)
        } finally {
            request.disconnect()
        }
    }

    private fun postJson(url: String, token: String, body: JSONObject): JSONObject {
        val request = connection(url, token, "POST")
        request.doOutput = true
        request.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        val bytes = body.toString().toByteArray(Charsets.UTF_8)
        request.setFixedLengthStreamingMode(bytes.size)
        return try {
            request.outputStream.use { it.write(bytes) }
            val code = request.responseCode
            if (code !in 200..299) throw httpError(request)
            readJsonBody(request)
        } finally {
            request.disconnect()
        }
    }

    private fun connection(url: String, token: String, method: String): HttpURLConnection {
        val request = URL(url).openConnection() as HttpURLConnection
        request.requestMethod = method
        request.connectTimeout = CONNECT_TIMEOUT_MS
        request.readTimeout = READ_TIMEOUT_MS
        request.useCaches = false
        request.setRequestProperty("Authorization", "Bearer $token")
        request.setRequestProperty("Accept", "application/json")
        return request
    }

    private fun readJsonBody(connection: HttpURLConnection): JSONObject {
        val stream = connection.inputStream
        val text = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        return JSONObject(text)
    }

    private fun httpError(connection: HttpURLConnection): IOException {
        val body = runCatching {
            (connection.errorStream ?: connection.inputStream)
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrDefault("")
        val detail = runCatching { JSONObject(body).optJSONObject("error")?.optString("message") }.getOrNull()
        val safeDetail = detail?.takeIf(String::isNotBlank)?.take(220)
        return IOException("Google Drive HTTP ${connection.responseCode}: ${safeDetail ?: "تعذر إتمام طلب التخزين."}")
    }

    private fun parseAcknowledgedOffset(range: String?): Long? {
        if (range.isNullOrBlank()) return null
        val last = Regex("bytes=0-(\\d+)", RegexOption.IGNORE_CASE).find(range)?.groupValues?.getOrNull(1)
        return last?.toLongOrNull()
    }

    private fun containsString(array: JSONArray, value: String): Boolean =
        (0 until array.length()).any { array.optString(it) == value }

    private fun requireToken(token: String) {
        require(token.isNotBlank()) { "Google Drive token is missing." }
    }

    private fun requireFolderId(id: String) {
        require(id.matches(Regex("[A-Za-z0-9_-]{10,200}"))) { "Google Drive folder ID is invalid." }
    }

    private fun requireFileId(id: String) {
        require(id.matches(Regex("[A-Za-z0-9_-]{10,200}"))) { "Google Drive file ID is invalid." }
    }

    private fun queryParam(value: String): String = URLEncoder.encode(value, "UTF-8")
    private fun pathSegment(value: String): String = URLEncoder.encode(value, "UTF-8")
}
