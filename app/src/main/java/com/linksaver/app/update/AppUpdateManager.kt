package com.linksaver.app.update

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class AppReleaseInfo(
    val version: String,
    val name: String,
    val notes: String,
    val apkUrl: String,
    val pageUrl: String
)

data class UpdateDownloadProgress(
    val status: Int,
    val reason: Int,
    val downloadedBytes: Long,
    val totalBytes: Long
) {
    val isSuccessful: Boolean get() = status == DownloadManager.STATUS_SUCCESSFUL
    val isFailed: Boolean get() = status == DownloadManager.STATUS_FAILED
    val progressPercent: Int
        get() = if (totalBytes > 0L) {
            ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
        } else {
            0
        }
    val statusLabel: String
        get() = when (status) {
            DownloadManager.STATUS_PENDING -> "等待开始"
            DownloadManager.STATUS_RUNNING -> "正在下载"
            DownloadManager.STATUS_PAUSED -> "下载暂停"
            DownloadManager.STATUS_SUCCESSFUL -> "下载完成"
            DownloadManager.STATUS_FAILED -> "下载失败"
            else -> "处理中"
        }
}

class AppUpdateManager(context: Context) {
    private val appContext = context.applicationContext
    private val downloadManager =
        appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    private val preferences =
        appContext.getSharedPreferences("linksaver_updates", Context.MODE_PRIVATE)

    fun currentVersion(): String {
        @Suppress("DEPRECATION")
        return runCatching {
            appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName
                ?: "0.0.0"
        }.getOrDefault("0.0.0")
    }

    suspend fun fetchLatestRelease(): AppReleaseInfo? = withContext(Dispatchers.IO) {
        val connection = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 10000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("User-Agent", "LinkSaver-Android")
        }

        try {
            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                throw IOException("GitHub API HTTP $responseCode")
            }

            val json = connection.inputStream.bufferedReader(Charsets.UTF_8).use {
                JSONObject(it.readText())
            }
            val tag = json.optString("tag_name").trim()
            if (tag.isBlank()) throw IOException("Release 缺少 tag_name")
            val version = tag.removePrefix("v").removePrefix("V")
            val assets = json.optJSONArray("assets") ?: throw IOException("Release 没有 APK 附件")
            var apkUrl: String? = null
            for (index in 0 until assets.length()) {
                val asset = assets.optJSONObject(index) ?: continue
                val name = asset.optString("name")
                val contentType = asset.optString("content_type")
                if (name.endsWith(".apk", ignoreCase = true) ||
                    contentType == "application/vnd.android.package-archive"
                ) {
                    apkUrl = asset.optString("browser_download_url").takeIf { it.isNotBlank() }
                    if (apkUrl != null) break
                }
            }

            val downloadUrl = apkUrl ?: throw IOException("最新 Release 没有可用 APK")
            val parsedUrl = Uri.parse(downloadUrl)
            if (parsedUrl.scheme != "https" || parsedUrl.host != "github.com") {
                throw IOException("APK 下载地址不是受信任的 GitHub HTTPS 地址")
            }

            val current = currentVersion()
            if (!isNewerVersion(version, current)) {
                null
            } else {
                AppReleaseInfo(
                    version = version,
                    name = json.optString("name").ifBlank { "LinkSaver Android $version" },
                    notes = json.optString("body"),
                    apkUrl = downloadUrl,
                    pageUrl = json.optString("html_url")
                )
            }
        } finally {
            connection.disconnect()
        }
    }

    fun enqueueDownload(release: AppReleaseInfo): Long {
        val safeVersion = release.version.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val fileName = "LinkSaver-$safeVersion.apk"
        val request = DownloadManager.Request(Uri.parse(release.apkUrl))
            .setTitle("LinkSaver " + release.version)
            .setDescription("正在下载 LinkSaver 正式版更新包")
            .setMimeType(APK_MIME_TYPE)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(false)
            .setDestinationInExternalFilesDir(
                appContext,
                Environment.DIRECTORY_DOWNLOADS,
                fileName
            )

        val id = downloadManager.enqueue(request)
        preferences.edit()
            .putLong(KEY_DOWNLOAD_ID, id)
            .putString(KEY_DOWNLOAD_VERSION, release.version)
            .putString(KEY_DOWNLOAD_FILE, fileName)
            .apply()
        return id
    }

    fun pendingDownloadId(): Long? =
        if (preferences.contains(KEY_DOWNLOAD_ID)) {
            preferences.getLong(KEY_DOWNLOAD_ID, -1L).takeIf { it > 0L }
        } else {
            null
        }

    fun pendingDownloadVersion(): String? =
        preferences.getString(KEY_DOWNLOAD_VERSION, null)

    fun queryDownload(id: Long): UpdateDownloadProgress? {
        val cursor = downloadManager.query(DownloadManager.Query().setFilterById(id)) ?: return null
        cursor.use {
            if (!it.moveToFirst()) return null
            return UpdateDownloadProgress(
                status = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                reason = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)),
                downloadedBytes = it.getLong(
                    it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                ),
                totalBytes = it.getLong(
                    it.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                )
            )
        }
    }

    fun downloadedApkFile(id: Long): File? {
        if (pendingDownloadId() != id) return null
        val fileName = preferences.getString(KEY_DOWNLOAD_FILE, null) ?: return null
        val downloadDirectory =
            appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return null
        return File(downloadDirectory, fileName).takeIf { it.isFile && it.length() > 0L }
    }

    fun createInstallIntent(apkFile: File): Intent {
        require(apkFile.isFile) { "APK 文件不存在" }
        val contentUri = FileProvider.getUriForFile(
            appContext,
            appContext.packageName + ".fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, APK_MIME_TYPE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun wasReleaseDismissed(version: String): Boolean =
        preferences.getString(KEY_DISMISSED_VERSION, null) == version

    fun dismissRelease(version: String) {
        preferences.edit().putString(KEY_DISMISSED_VERSION, version).apply()
    }

    fun clearPendingDownload() {
        preferences.edit()
            .remove(KEY_DOWNLOAD_ID)
            .remove(KEY_DOWNLOAD_VERSION)
            .remove(KEY_DOWNLOAD_FILE)
            .apply()
    }

    fun clearPendingIfInstalled() {
        val targetVersion = pendingDownloadVersion() ?: return
        if (!isNewerVersion(targetVersion, currentVersion())) {
            val id = pendingDownloadId()
            val oldApk = id?.let { downloadedApkFile(it) }
            clearPendingDownload()
            oldApk?.delete()
        }
    }

    companion object {
        private const val LATEST_RELEASE_API =
            "https://api.github.com/repos/wyl121380wyl-prog/LinkSaverAndroid/releases/latest"
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        private const val KEY_DOWNLOAD_ID = "download_id"
        private const val KEY_DOWNLOAD_VERSION = "download_version"
        private const val KEY_DOWNLOAD_FILE = "download_file"
        private const val KEY_DISMISSED_VERSION = "dismissed_version"

        fun isNewerVersion(remoteVersion: String, installedVersion: String): Boolean {
            val remoteParts = versionParts(remoteVersion)
            val installedParts = versionParts(installedVersion)
            val length = maxOf(remoteParts.size, installedParts.size)
            for (index in 0 until length) {
                val remote = remoteParts.getOrElse(index) { 0 }
                val installed = installedParts.getOrElse(index) { 0 }
                if (remote != installed) return remote > installed
            }
            return false
        }

        private fun versionParts(value: String): List<Int> =
            value.trim()
                .removePrefix("v")
                .removePrefix("V")
                .substringBefore("-")
                .substringBefore("+")
                .split(".")
                .map { part -> part.toIntOrNull() ?: 0 }
    }
}
