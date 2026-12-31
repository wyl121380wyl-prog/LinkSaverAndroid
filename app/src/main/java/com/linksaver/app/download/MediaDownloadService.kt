package com.linksaver.app.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.webkit.CookieManager
import java.net.URI
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.os.SystemClock
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import com.linksaver.app.domain.MediaKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection

class MediaDownloadService : Service() {
    private lateinit var repository: DownloadRepository
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val running = AtomicBoolean(false)
    private var queueChanged = false

    override fun onCreate() {
        super.onCreate()
        repository = DownloadRepository(applicationContext)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForeground(buildNotification("准备下载媒体文件", 0L, 0L, true))
        synchronized(lock) {
            queueChanged = true
            if (running.compareAndSet(false, true)) {
                serviceScope.launch { drainQueue() }
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startAsForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private suspend fun drainQueue() {
        while (true) {
            val task = repository.nextPendingTask()
            if (task == null) {
                val shouldStop = synchronized(lock) {
                    if (queueChanged) {
                        queueChanged = false
                        false
                    } else {
                        running.set(false)
                        true
                    }
                }
                if (shouldStop) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return
                }
                continue
            }

            synchronized(lock) { queueChanged = false }
            repository.updateTask(
                task.id,
                DownloadRepository.STATUS_RUNNING,
                task.progress,
                task.downloadedBytes,
                task.totalBytes
            )
            updateNotification(task.title, task.downloadedBytes, task.totalBytes, task.totalBytes <= 0L)

            try {
                download(task)
            } catch (error: Exception) {
                val message = error.message ?: error.javaClass.simpleName
                repository.updateTask(
                    task.id,
                    DownloadRepository.STATUS_FAILED,
                    task.progress,
                    task.downloadedBytes,
                    task.totalBytes,
                    error = message
                )
                updateNotification(task.title, task.downloadedBytes, task.totalBytes, false, "下载失败：" + message)
                delay(900L)
            }
        }
    }

    private suspend fun download(task: StoredMediaTask) {
        val candidateUrls = (listOf(task.url) + task.fallbackUrls).distinct().take(9)
        val failures = mutableListOf<String>()

        for ((index, candidateUrl) in candidateUrls.withIndex()) {
            if (index > 0) {
                repository.updateTask(task.id, DownloadRepository.STATUS_RUNNING, 0, 0L, 0L)
                updateNotification(task.title, 0L, 0L, true, "主地址不可用，正在尝试备用媒体地址（${index}/${candidateUrls.lastIndex}）")
            }
            try {
                downloadFromUrl(task, candidateUrl)
                return
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val host = runCatching { URL(candidateUrl).host }.getOrDefault("unknown")
                failures += "$host：${error.message ?: error.javaClass.simpleName}"
            }
        }

        throw IOException(
            "主媒体地址及 ${(candidateUrls.size - 1).coerceAtLeast(0)} 个备用地址均不可用：" +
                failures.joinToString("；").take(220)
        )
    }

    private suspend fun downloadFromUrl(task: StoredMediaTask, initialUrl: String) {
        var currentUrl = initialUrl
        val originalHost = URL(initialUrl).host.lowercase()
        var activeConnection: HttpsURLConnection? = null
        var completeRangeLength: Long? = null
        var redirects = 0

        while (true) {
            repository.validateUrlForRedirect(currentUrl)
            val nextConnection = URL(currentUrl).openConnection() as? HttpsURLConnection
                ?: throw IOException("媒体地址必须使用 HTTPS")
            nextConnection.connectTimeout = CONNECT_TIMEOUT_MS
            nextConnection.readTimeout = READ_TIMEOUT_MS
            nextConnection.instanceFollowRedirects = false
            nextConnection.useCaches = false
            nextConnection.requestMethod = "GET"
            nextConnection.setRequestProperty("User-Agent", task.userAgent)
            val taskKind = runCatching { MediaKind.valueOf(task.kind) }.getOrDefault(MediaKind.UNKNOWN)
            nextConnection.setRequestProperty(
                "Accept",
                when (taskKind) {
                    MediaKind.IMAGE -> "image/avif,image/webp,image/apng,image/*,*/*;q=0.8"
                    MediaKind.VIDEO -> "video/*,application/octet-stream;q=0.9,*/*;q=0.8"
                    MediaKind.AUDIO -> "audio/*,application/octet-stream;q=0.9,*/*;q=0.8"
                    MediaKind.UNKNOWN -> "*/*"
                }
            )
            nextConnection.setRequestProperty("Accept-Encoding", "identity")
            task.referer?.let { referer ->
                nextConnection.setRequestProperty("Referer", referer)
                val origin = runCatching {
                    URI(referer).let { "${it.scheme}://${it.authority}" }
                }.getOrNull()
                if (!origin.isNullOrBlank()) nextConnection.setRequestProperty("Origin", origin)
            }
            // Query the WebView cookie jar for each mirror/redirect host instead of
            // reusing a cookie captured for a different CDN hostname.
            val currentHostCookie = runCatching { CookieManager.getInstance().getCookie(currentUrl) }
                .getOrNull()?.takeIf { it.isNotBlank() }
            val cookie = currentHostCookie ?: if (URL(currentUrl).host.equals(originalHost, true)) task.cookie else null
            cookie?.let { nextConnection.setRequestProperty("Cookie", it) }

            val response = nextConnection.responseCode
            if (response in REDIRECT_CODES) {
                val location = nextConnection.getHeaderField("Location")
                nextConnection.disconnect()
                redirects += 1
                if (redirects > MAX_REDIRECTS || location.isNullOrBlank()) {
                    throw IOException("媒体地址重定向次数过多或缺少目标地址")
                }
                currentUrl = URL(URL(currentUrl), location).toString()
                continue
            }
            if (response !in 200..299) {
                val detail = nextConnection.errorStream?.bufferedReader()?.use {
                    it.readText().take(180)
                }.orEmpty()
                nextConnection.disconnect()
                throw IOException(DownloadHttpErrors.message(response, detail))
            }
            if (response == 206) {
                completeRangeLength = MediaResponseValidator.completeContentRangeLength(
                    nextConnection.getHeaderField("Content-Range"),
                    nextConnection.contentLengthLong
                )
                if (completeRangeLength == null) {
                    nextConnection.disconnect()
                    throw IOException("服务器只返回了部分媒体内容（HTTP 206），Content-Range 不是从头到尾的完整文件")
                }
            }
            activeConnection = nextConnection
            break
        }

        val connection = activeConnection ?: throw IOException("无法建立媒体连接")
        try {
            val rawMime = connection.contentType?.substringBefore(';')?.trim()
                ?.takeIf { it.isNotBlank() }
            val input = connection.inputStream.buffered()
            val prefix = ByteArray(32)
            var prefixSize = 0
            input.mark(64)
            while (prefixSize < prefix.size) {
                val count = input.read(prefix, prefixSize, prefix.size - prefixSize)
                if (count <= 0) break
                prefixSize += count
            }
            input.reset()
            try {
                val kind = runCatching { MediaKind.valueOf(task.kind) }
                    .getOrElse { throw IOException("下载任务媒体类型无效") }
                MediaResponseValidator.validate(kind, rawMime, prefix.copyOf(prefixSize))
            } catch (error: Exception) {
                runCatching { input.close() }
                throw error
            }

            val mime = MediaResponseValidator.sniffMime(prefix.copyOf(prefixSize))
                ?: rawMime ?: task.mimeType
            val fileName = fileNameForMime(task.fileName, mime)
            val total = (completeRangeLength ?: connection.contentLengthLong).coerceAtLeast(0L)
            val destination = createDestination(task, mime, fileName)
            try {
                var downloaded = 0L
                var lastUpdate = SystemClock.elapsedRealtime()
                input.use { mediaInput ->
                    destination.output.buffered().use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 8)
                        while (true) {
                            val count = mediaInput.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            downloaded += count
                            val now = SystemClock.elapsedRealtime()
                            if (downloaded % PROGRESS_BYTES < count.toLong() ||
                                now - lastUpdate >= PROGRESS_INTERVAL_MS
                            ) {
                                lastUpdate = now
                                val percent = if (total > 0L) {
                                    ((downloaded * 100L) / total).toInt().coerceIn(0, 99)
                                } else 0
                                repository.updateTask(
                                    task.id,
                                    DownloadRepository.STATUS_RUNNING,
                                    percent,
                                    downloaded,
                                    total
                                )
                                updateNotification(task.title, downloaded, total, total <= 0L)
                            }
                        }
                    }
                }
                if (total > 0L && downloaded != total) {
                    throw IOException("媒体文件未完整下载：实际收到 $downloaded 字节，预期 $total 字节")
                }
                destination.finish()
                repository.updateDownloadedMetadata(task.id, mime, fileName)
                repository.updateTask(
                    task.id,
                    DownloadRepository.STATUS_SUCCEEDED,
                    100,
                    downloaded,
                    if (total > 0L) total else downloaded,
                    localUri = destination.uri.toString()
                )
                postCompletionNotification(task.title, task.id)
                updateNotification(
                    task.title,
                    downloaded,
                    if (total > 0L) total else downloaded,
                    false,
                    "下载完成"
                )
            } catch (error: Exception) {
                destination.rollback()
                throw error
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun fileNameForMime(original: String, mimeType: String): String {
        val extension = when (mimeType.substringBefore(';').trim().lowercase()) {
            "image/jpeg", "image/jpg" -> ".jpg"
            "image/png" -> ".png"
            "image/webp" -> ".webp"
            "image/gif" -> ".gif"
            "image/avif" -> ".avif"
            "image/heic", "image/heif" -> ".heic"
            "image/tiff" -> ".tiff"
            "image/bmp" -> ".bmp"
            else -> return original
        }
        val currentExtension = original.substringAfterLast('.', "").lowercase()
        if (currentExtension == extension.removePrefix(".")) return original
        val base = original.substringBeforeLast('.', original)
        return base + extension
    }

    private fun createDestination(task: StoredMediaTask, mimeType: String, fileName: String): Destination {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = when (task.kind) {
                "IMAGE" -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                "AUDIO" -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                else -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            }
            val directory = when (task.kind) {
                "IMAGE" -> Environment.DIRECTORY_PICTURES
                "AUDIO" -> Environment.DIRECTORY_MUSIC
                else -> Environment.DIRECTORY_MOVIES
            } + "/LinkSaver"
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, directory)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val contentUri = contentResolver.insert(collection, values)
                ?: throw IOException("无法创建媒体库文件")
            val output = contentResolver.openOutputStream(contentUri, "w")
                ?: run {
                    contentResolver.delete(contentUri, null, null)
                    throw IOException("无法打开媒体库输出流")
                }
            return Destination(
                uri = contentUri,
                output = output,
                finish = {
                    val ready = ContentValues().apply {
                        put(MediaStore.MediaColumns.IS_PENDING, 0)
                    }
                    contentResolver.update(contentUri, ready, null, null)
                },
                rollback = { contentResolver.delete(contentUri, null, null) }
            )
        }

        val root = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: throw IOException("设备没有可用的外部存储目录")
        val directory = File(root, "LinkSaver")
        if (!directory.exists() && !directory.mkdirs()) throw IOException("无法创建下载目录")
        val file = uniqueFile(directory, fileName)
        val output = FileOutputStream(file)
        val contentUri = FileProvider.getUriForFile(
            this,
            packageName + ".fileprovider",
            file
        )
        return Destination(
            uri = contentUri,
            output = output,
            finish = { },
            rollback = { file.delete() }
        )
    }

    private fun uniqueFile(directory: File, requestedName: String): File {
        val base = requestedName.substringBeforeLast('.', requestedName)
        val extension = requestedName.substringAfterLast('.', "")
            .let { if (it.isBlank()) "" else "." + it }
        var file = File(directory, requestedName)
        var suffix = 1
        while (file.exists()) {
            file = File(directory, base + "_" + suffix + extension)
            suffix += 1
        }
        return file
    }

    private data class Destination(
        val uri: Uri,
        val output: OutputStream,
        val finish: () -> Unit,
        val rollback: () -> Unit
    )

    private fun updateNotification(
        title: String,
        downloaded: Long,
        total: Long,
        indeterminate: Boolean,
        message: String? = null
    ) {
        val percent = if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else 0
        val text = message ?: if (total > 0L) {
            percent.toString() + "% · " + formatBytes(downloaded) + " / " + formatBytes(total)
        } else {
            "已下载 " + formatBytes(downloaded)
        }
        val notification = buildNotification(title, downloaded, total, indeterminate, text)
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
            .notify(NOTIFICATION_ID, notification)
    }

    private fun buildNotification(
        title: String,
        downloaded: Long,
        total: Long,
        indeterminate: Boolean,
        text: String? = null
    ): Notification {
        val percent = if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else 0
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(if (title.isBlank()) "LinkSaver 媒体下载" else title)
            .setContentText(text ?: "LinkSaver 正在下载媒体文件")
            .setProgress(100, percent, indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .build()
    }


    private fun postCompletionNotification(title: String, taskId: String) {
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("LinkSaver 下载完成")
            .setContentText(title)
            .setAutoCancel(true)
            .setOngoing(false)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()
        val notificationId = COMPLETION_NOTIFICATION_BASE + (taskId.hashCode() and 0x0fff)
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
            .notify(notificationId, notification)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "LinkSaver 媒体下载",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "显示 LinkSaver 内置下载引擎的任务进度"
            }
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(channel)
        }
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024L * 1024L ->
            String.format("%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
        bytes >= 1024L * 1024L ->
            String.format("%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L ->
            String.format("%.1f KB", bytes / 1024.0)
        else -> bytes.toString() + " B"
    }

    companion object {
        const val ACTION_START_QUEUE = "com.linksaver.app.download.START_QUEUE"
        private const val CHANNEL_ID = "linksaver_media_downloads"
        private const val NOTIFICATION_ID = 4201
        private const val COMPLETION_NOTIFICATION_BASE = 4300
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 45_000
        private const val MAX_REDIRECTS = 8
        private const val PROGRESS_INTERVAL_MS = 500L
        private const val PROGRESS_BYTES = 256L * 1024L
        private val REDIRECT_CODES = setOf(
            HttpURLConnection.HTTP_MOVED_PERM,
            HttpURLConnection.HTTP_MOVED_TEMP,
            HttpURLConnection.HTTP_SEE_OTHER,
            307,
            308
        )
    }
}
