package com.linksaver.app.download

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebSettings
import com.linksaver.app.domain.MediaCandidate
import com.linksaver.app.domain.MediaKind
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.InetAddress
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

internal data class StoredMediaTask(
    val id: String,
    val url: String,
    val fallbackUrls: List<String>,
    val title: String,
    val fileName: String,
    val mimeType: String,
    val kind: String,
    val referer: String?,
    val userAgent: String,
    val cookie: String?,
    val status: String,
    val progress: Int,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val localUri: String?,
    val error: String?
)

class DownloadRepository(private val context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("linksaver_downloads", Context.MODE_PRIVATE)

    data class Task(
        val id: String,
        val title: String,
        val status: String,
        val progress: Int,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val mimeType: String,
        val localUri: Uri?
    )

    fun enqueue(
        candidate: MediaCandidate,
        pageReferer: String? = candidate.referer,
        userAgentOverride: String? = null,
        suggestedFileName: String? = null
    ): String {
        validateCandidateUrl(candidate.url)
        candidate.fallbackUrls.distinct().forEach(::validateCandidateUrl)
        val suggested = suggestedFileName?.let(::safeSuggestedFileName).orEmpty()
        val title = when {
            suggested.isBlank() -> buildFileName(candidate, candidate.fileExtension)
            suggested.contains('.') -> suggested
            else -> suggested + candidate.fileExtension
        }
        val id = UUID.randomUUID().toString()
        val hostCookie = runCatching { CookieManager.getInstance().getCookie(candidate.url) }
            .getOrNull()?.takeIf { it.isNotBlank() }
        val record = JSONObject().apply {
            put("id", id)
            put("url", candidate.url)
            put("fallbackUrls", JSONArray(candidate.fallbackUrls.distinct().take(8)))
            put("title", title)
            put("fileName", title)
            put("mimeType", candidate.mimeType)
            put("kind", candidate.kind.name)
            put("referer", pageReferer?.takeIf { it.startsWith("https://") } ?: JSONObject.NULL)
            put("userAgent", userAgentOverride?.takeIf { it.isNotBlank() } ?: WebSettings.getDefaultUserAgent(appContext))
            put("cookie", hostCookie ?: JSONObject.NULL)
            put("status", STATUS_QUEUED)
            put("progress", 0)
            put("downloadedBytes", 0L)
            put("totalBytes", 0L)
            put("localUri", JSONObject.NULL)
            put("error", JSONObject.NULL)
            put("createdAt", System.currentTimeMillis())
        }
        prefs.edit().putString(TASK_PREFIX + id, record.toString()).apply()
        val ids = getIds().toMutableList().apply { add(id) }.distinct().takeLast(MAX_TASKS)
        prefs.edit().putString(KEY_IDS, JSONArray(ids).toString()).apply()
        startInternalService(id)
        return id
    }

    fun enqueueWebResult(
        url: String,
        mimeType: String?,
        contentDisposition: String?,
        referer: String,
        userAgent: String?
    ): String {
        val lowerMime = mimeType.orEmpty().substringBefore(';').trim().lowercase(Locale.ROOT)
        val pathExtension = runCatching {
            URI(url).path.substringAfterLast('.', "").lowercase(Locale.ROOT)
        }.getOrDefault("")
        val kind = when {
            lowerMime.startsWith("image/") -> MediaKind.IMAGE
            lowerMime.startsWith("audio/") -> MediaKind.AUDIO
            lowerMime.startsWith("video/") -> MediaKind.VIDEO
            pathExtension in IMAGE_EXTENSIONS -> MediaKind.IMAGE
            pathExtension in AUDIO_EXTENSIONS -> MediaKind.AUDIO
            else -> MediaKind.VIDEO
        }
        val candidate = MediaCandidate(
            url = url,
            kind = kind,
            sourceField = "hellotik-web-download",
            referer = referer
        )
        return enqueue(
            candidate = candidate,
            pageReferer = referer,
            userAgentOverride = userAgent,
            suggestedFileName = filenameFromContentDisposition(contentDisposition)
        )
    }

    fun tasks(): List<Task> = getIds().asReversed().mapNotNull { id ->
        val stored = getStoredTask(id) ?: return@mapNotNull null
        if (stored.status == STATUS_SUCCEEDED && !stored.localUri.isNullOrBlank() &&
            !isSavedFileAvailable(stored.localUri)
        ) {
            removeTaskRecord(id)
            return@mapNotNull null
        }
        Task(
            id = stored.id,
            title = stored.title,
            status = if (stored.status == STATUS_FAILED && !stored.error.isNullOrBlank()) {
                "失败：" + stored.error
            } else {
                stored.status
            },
            progress = stored.progress,
            downloadedBytes = stored.downloadedBytes,
            totalBytes = stored.totalBytes,
            mimeType = stored.mimeType,
            localUri = stored.localUri?.let(Uri::parse)
        )
    }

    fun openTask(task: Task): Boolean {
        val uri = task.localUri ?: return false
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, task.mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { appContext.startActivity(intent); true }.getOrDefault(false)
    }

    /**
     * Deletes the media file created by LinkSaver and then removes its download record.
     * The saved URI is an app-owned MediaStore item, so no broad storage permission is needed.
     */
    fun deleteTask(task: Task): Boolean {
        if (task.status != STATUS_SUCCEEDED) return false
        val uri = task.localUri ?: return false
        val deletedRows = runCatching { appContext.contentResolver.delete(uri, null, null) }
            .getOrDefault(0)
        if (deletedRows <= 0) return false

        removeTaskRecord(task.id)
        return true
    }

    /** Removes a failed download's history record without touching any device files. */
    fun deleteFailedTask(task: Task): Boolean {
        if (!task.status.startsWith("失败")) return false
        removeTaskRecord(task.id)
        return true
    }


    private fun isSavedFileAvailable(rawUri: String): Boolean {
        val uri = runCatching { Uri.parse(rawUri) }.getOrNull() ?: return false
        return runCatching {
            appContext.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
        }.getOrDefault(false)
    }

    private fun removeTaskRecord(id: String) {
        val remainingIds = getIds().filterNot { it == id }
        prefs.edit()
            .remove(TASK_PREFIX + id)
            .putString(KEY_IDS, JSONArray(remainingIds).toString())
            .apply()
    }

    internal fun nextPendingTask(): StoredMediaTask? =
        getIds().asSequence()
            .mapNotNull(::getStoredTask)
            .firstOrNull { it.status == STATUS_QUEUED || it.status == STATUS_RUNNING }

    internal fun getStoredTask(id: String): StoredMediaTask? {
        val raw = prefs.getString(TASK_PREFIX + id, null) ?: return null
        return runCatching {
            val json = JSONObject(raw)
            StoredMediaTask(
                id = json.getString("id"),
                url = json.getString("url"),
                fallbackUrls = json.optJSONArray("fallbackUrls")?.let { array ->
                    (0 until array.length()).mapNotNull { index ->
                        array.optString(index).takeIf { it.startsWith("https://", ignoreCase = true) }
                    }.distinct().take(8)
                }.orEmpty(),
                title = json.getString("title"),
                fileName = json.getString("fileName"),
                mimeType = json.optString("mimeType", "application/octet-stream"),
                kind = json.optString("kind", "VIDEO"),
                referer = json.optString("referer").takeIf { it.isNotBlank() && it != "null" },
                userAgent = json.optString("userAgent").ifBlank { "LinkSaver Android" },
                cookie = json.optString("cookie").takeIf { it.isNotBlank() && it != "null" },
                status = json.optString("status", STATUS_QUEUED),
                progress = json.optInt("progress", 0).coerceIn(0, 100),
                downloadedBytes = json.optLong("downloadedBytes", 0L),
                totalBytes = json.optLong("totalBytes", 0L),
                localUri = json.optString("localUri").takeIf { it.isNotBlank() && it != "null" },
                error = json.optString("error").takeIf { it.isNotBlank() && it != "null" }
            )
        }.getOrNull()
    }

    internal fun updateTask(
        id: String,
        status: String,
        progress: Int,
        downloadedBytes: Long,
        totalBytes: Long,
        localUri: String? = null,
        error: String? = null
    ) {
        val raw = prefs.getString(TASK_PREFIX + id, null) ?: return
        runCatching {
            val record = JSONObject(raw)
            record.put("status", status)
            record.put("progress", progress.coerceIn(0, 100))
            record.put("downloadedBytes", downloadedBytes.coerceAtLeast(0L))
            record.put("totalBytes", totalBytes.coerceAtLeast(0L))
            if (localUri != null) record.put("localUri", localUri)
            if (error != null) record.put("error", error.take(300))
            prefs.edit().putString(TASK_PREFIX + id, record.toString()).apply()
        }
    }

    internal fun updateDownloadedMetadata(id: String, mimeType: String, fileName: String) {
        val raw = prefs.getString(TASK_PREFIX + id, null) ?: return
        runCatching {
            val record = JSONObject(raw)
            record.put("mimeType", mimeType)
            record.put("fileName", fileName)
            record.put("title", fileName)
            prefs.edit().putString(TASK_PREFIX + id, record.toString()).apply()
        }
    }

    internal fun validateUrlForRedirect(raw: String) {
        validateCandidateUrl(raw)
    }

    private fun startInternalService(taskId: String) {
        val serviceIntent = Intent(appContext, MediaDownloadService::class.java)
            .setAction(MediaDownloadService.ACTION_START_QUEUE)
        runCatching {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                appContext.startForegroundService(serviceIntent)
            } else {
                appContext.startService(serviceIntent)
            }
        }.onFailure { error ->
            updateTask(taskId, STATUS_FAILED, 0, 0L, 0L, error = "无法启动下载服务：" + error.message)
        }
    }

    private fun filenameFromContentDisposition(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val encoded = Regex("""filename\*\s*=\s*UTF-8''([^;]+)""", RegexOption.IGNORE_CASE)
            .find(value)?.groupValues?.getOrNull(1)
        val plain = Regex("""filename\s*=\s*"?([^";]+)""", RegexOption.IGNORE_CASE)
            .find(value)?.groupValues?.getOrNull(1)
        val raw = encoded ?: plain ?: return null
        return runCatching { Uri.decode(raw.trim().trim('"')) }.getOrDefault(raw.trim().trim('"'))
    }

    private fun safeSuggestedFileName(value: String): String {
        val leaf = value.substringAfterLast('/').substringAfterLast('\\')
        return leaf.filter { it.isLetterOrDigit() || it in "._- " }
            .replace(' ', '_')
            .take(120)
    }

    private fun getIds(): List<String> {
        val raw = prefs.getString(KEY_IDS, "[]") ?: "[]"
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                array.optString(index).takeIf { it.isNotBlank() }
            }
        }.getOrDefault(emptyList())
    }

    private fun buildFileName(candidate: MediaCandidate, extension: String): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val kind = when (candidate.kind) {
            MediaKind.IMAGE -> "image"
            MediaKind.AUDIO -> "audio"
            else -> "video"
        }
        val safeExtension = if (extension.startsWith(".")) extension else "." + extension
        return "LinkSaver_" + kind + "_" + stamp + safeExtension
    }

    private fun validateCandidateUrl(raw: String) {
        val uri = URI(raw)
        require(uri.scheme.equals("https", true)) { "仅允许 HTTPS 媒体地址" }
        require(uri.userInfo == null) { "媒体地址无效" }
        val host = uri.host?.trim('[', ']')?.lowercase(Locale.ROOT)
            ?: throw IllegalArgumentException("媒体地址缺少主机名")
        require(host.isNotBlank()) { "媒体地址缺少主机名" }
        require(host != "localhost" && !host.endsWith(".localhost")) { "不允许下载本机地址" }
        require(!isPrivateIpLiteral(host)) { "不允许下载本机或内网 IP 地址" }
    }

    private fun isPrivateIpLiteral(host: String): Boolean {
        val lower = host.lowercase(Locale.ROOT).trim('[', ']')
        if (lower.contains(':')) {
            val address = runCatching { InetAddress.getByName(lower) }.getOrNull() ?: return true
            val bytes = address.address.map { it.toInt() and 0xff }
            if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
                address.isSiteLocalAddress || address.isMulticastAddress
            ) return true
            if (bytes.isNotEmpty() && (bytes[0] and 0xfe) == 0xfc) return true
            if (bytes.size >= 2 && bytes[0] == 0xfe && (bytes[1] and 0xc0) == 0xc0) return true
            return false
        }
        if (!lower.matches(Regex("\\d{1,3}(?:\\.\\d{1,3}){3}"))) return false
        val parts = lower.split('.').mapNotNull { it.toIntOrNull() }
        if (parts.size != 4 || parts.any { it !in 0..255 }) return true
        val a = parts[0]
        val b = parts[1]
        val c = parts[2]
        return a == 0 || a == 10 || a == 127 ||
            (a == 169 && b == 254) ||
            (a == 172 && b in 16..31) ||
            (a == 192 && (b == 168 || (b == 0 && c == 0) || (b == 0 && c == 2) || (b == 51 && c == 100))) ||
            (a == 198 && (b == 18 || b == 19 || (b == 51 && c == 100))) ||
            (a == 203 && b == 0 && c == 113) ||
            (a == 100 && b in 64..127) || a >= 224
    }

    companion object {
        internal const val STATUS_QUEUED = "等待中"
        internal const val STATUS_RUNNING = "下载中"
        internal const val STATUS_SUCCEEDED = "已完成"
        internal const val STATUS_FAILED = "失败"
        private const val KEY_IDS = "ids"
        private const val TASK_PREFIX = "task_"
        private const val MAX_TASKS = 100
        private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "avif", "heic", "heif", "tif", "tiff", "bmp")
        private val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "aac", "ogg", "opus", "wav", "flac")
    }
}

/**
 * Retains only candidate-to-task bindings that still have a repository record.
 * This clears stale "completed" card states after a saved file is deleted.
 */
internal fun retainExistingCandidateTaskIds(
    candidateTaskIds: Map<String, String>,
    existingTasks: List<DownloadRepository.Task>
): Map<String, String> {
    val existingIds = existingTasks.asSequence().map { it.id }.toSet()
    return candidateTaskIds.filterValues { taskId -> taskId in existingIds }
}
