package com.linksaver.app.download

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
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

class DownloadRepository(private val context: Context) {
    private val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    private val prefs = context.getSharedPreferences("linksaver_downloads", Context.MODE_PRIVATE)

    data class Task(
        val id: Long,
        val title: String,
        val status: String,
        val progress: Int,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val mimeType: String,
        val localUri: Uri?
    )

    fun enqueue(candidate: MediaCandidate, pageReferer: String? = candidate.referer): Long {
        validateCandidateUrl(candidate.url)
        val uri = Uri.parse(candidate.url)
        val title = buildFileName(candidate, candidate.fileExtension)
        val request = DownloadManager.Request(uri)
            .setTitle(title)
            .setDescription("LinkSaver 媒体下载")
            .setMimeType(candidate.mimeType)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(false)
            .addRequestHeader("User-Agent", WebSettings.getDefaultUserAgent(context))
            .addRequestHeader("Accept", "*/*")
        pageReferer?.takeIf { it.startsWith("https://") }?.let { request.addRequestHeader("Referer", it) }
        // The resolver clears cookies before each parse and never provides login UI.
        // Reuse only cookies the public page created in that temporary anonymous WebView session.
        CookieManager.getInstance().getCookie(candidate.url)
            ?.takeIf { it.isNotBlank() }
            ?.let { request.addRequestHeader("Cookie", it) }

        val directory = when (candidate.kind) {
            MediaKind.IMAGE -> Environment.DIRECTORY_PICTURES
            MediaKind.AUDIO -> Environment.DIRECTORY_MUSIC
            else -> Environment.DIRECTORY_MOVIES
        }
        request.setDestinationInExternalPublicDir(directory, "LinkSaver/$title")
        request.allowScanningByMediaScanner()
        val id = manager.enqueue(request)
        val ids = getIds().toMutableList().apply { add(id) }.distinct().takeLast(100)
        prefs.edit().putString(KEY_IDS, JSONArray(ids).toString()).apply()
        prefs.edit().putString("title_$id", title).putString("mime_$id", candidate.mimeType).apply()
        return id
    }

    fun tasks(): List<Task> = getIds().asReversed().mapNotNull { id ->
        val cursor = manager.query(DownloadManager.Query().setFilterById(id)) ?: return@mapNotNull null
        cursor.use { c ->
            if (!c.moveToFirst()) return@mapNotNull null
            val statusCode = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val downloaded = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            val reason = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
            val status = when (statusCode) {
                DownloadManager.STATUS_PENDING -> "等待中"
                DownloadManager.STATUS_RUNNING -> "下载中"
                DownloadManager.STATUS_PAUSED -> "已暂停"
                DownloadManager.STATUS_SUCCESSFUL -> "已完成"
                DownloadManager.STATUS_FAILED -> "失败（原因 $reason）"
                else -> "未知"
            }
            val local = runCatching { manager.getUriForDownloadedFile(id) }.getOrNull()
            Task(
                id = id,
                title = prefs.getString("title_$id", "LinkSaver 文件") ?: "LinkSaver 文件",
                status = status,
                progress = if (total > 0) ((downloaded * 100) / total).toInt().coerceIn(0, 100) else 0,
                downloadedBytes = downloaded,
                totalBytes = total,
                mimeType = prefs.getString("mime_$id", "application/octet-stream") ?: "application/octet-stream",
                localUri = local
            )
        }
    }

    fun openTask(task: Task): Boolean {
        val uri = task.localUri ?: return false
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
            setDataAndType(uri, task.mimeType)
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(intent); true }.getOrDefault(false)
    }

    private fun isPrivateIpLiteral(host: String): Boolean {
        val lower = host.lowercase(Locale.ROOT).trim('[', ']')
        if (lower.contains(':')) {
            val address = runCatching { InetAddress.getByName(lower) }.getOrNull() ?: return true
            val bytes = address.address.map { it.toInt() and 0xff }
            if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress || address.isSiteLocalAddress || address.isMulticastAddress) return true
            // IPv6 unique-local fc00::/7 and deprecated site-local fec0::/10.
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

    private fun getIds(): List<Long> {
        val raw = prefs.getString(KEY_IDS, "[]") ?: "[]"
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { array.optLong(it).takeIf { id -> id > 0 } }
        }.getOrDefault(emptyList())
    }

    private fun buildFileName(candidate: MediaCandidate, extension: String): String {
        val platform = "LinkSaver"
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val kind = when (candidate.kind) {
            MediaKind.IMAGE -> "image"
            MediaKind.AUDIO -> "audio"
            else -> "video"
        }
        return "${platform}_${kind}_$stamp$extension"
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

    companion object {
        private const val KEY_IDS = "ids"
    }
}
