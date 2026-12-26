package com.linksaver.app.parser

import com.linksaver.app.domain.DouyinMediaExtractor
import com.linksaver.app.domain.LinkAnalyzer
import com.linksaver.app.domain.MediaCandidate
import com.linksaver.app.domain.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Native, HTTP-only Douyin resolver.
 *
 * It never creates a WebView, launches a browser, or opens a visitor page.
 * It resolves the share URL, requests a public detail endpoint, extracts normal
 * playback addresses, and checks that returned candidates contain video bytes.
 *
 * The endpoint is public and may be unavailable for some works, networks or regions.
 * We do not log in, forge signatures, bypass verification, or claim unknown sources
 * are watermark-free.
 */
object DouyinNativeParser {
    data class Result(
        val awemeId: String,
        val title: String,
        val author: String,
        val coverUrl: String,
        val durationMs: Long,
        val candidates: List<MediaCandidate>,
        val detailEndpoint: String
    ) {
        val videoCount: Int get() = candidates.count { it.kind == MediaKind.VIDEO }
        val audioCount: Int get() = candidates.count { it.kind == MediaKind.AUDIO }

        val message: String
            get() = "原生解析完成：找到 $videoCount 个可验证视频档位、$audioCount 个音频资源。结果由 LinkSaver 直接展示，没有打开抖音访客页。"
    }

    suspend fun parse(shareText: String): Result {
        val resolved = withContext(Dispatchers.IO) { resolveShareText(shareText) }
        val fetched = withContext(Dispatchers.IO) { fetchDetail(resolved.awemeId) }

        val metadata = DouyinMediaExtractor.metadataFromPayload(fetched.body) ?: JSONObject()
        val extracted = DouyinMediaExtractor.fromPayload(
            fetched.body,
            "https://www.douyin.com/"
        )
        val videoCandidates = extracted
            .filter { it.kind == MediaKind.VIDEO }
            .take(MAX_VIDEO_CANDIDATES)

        val probed = coroutineScope {
            val semaphore = Semaphore(MAX_PARALLEL_PROBES)
            videoCandidates.map { candidate ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        DouyinMediaProbe.verify(
                            candidate = candidate,
                            referer = "https://www.douyin.com/",
                            userAgent = MOBILE_USER_AGENT
                        )
                    }
                }
            }.awaitAll()
        }

        val verifiedVideos = probed.mapNotNull { it.candidate }
        val audioCandidates = extracted.filter { it.kind == MediaKind.AUDIO }
        val finalCandidates = (verifiedVideos + audioCandidates)
            .distinctBy { it.kind.name + "|" + it.url }

        if (verifiedVideos.isEmpty()) {
            val failed = probed.mapNotNull { it.failure }.distinct().take(4)
            throw IOException(
                "已取得作品详情，但抖音没有返回可验证的视频直链" +
                    (if (failed.isNotEmpty()) "（${failed.joinToString("、")}）" else "") +
                    "。LinkSaver 不会改为打开访客页面。"
            )
        }

        return Result(
            awemeId = resolved.awemeId,
            title = metadata.optString("title").takeUnless { it == "null" }.orEmpty(),
            author = metadata.optString("author").takeUnless { it == "null" }.orEmpty(),
            coverUrl = metadata.optString("coverUrl").takeIf { it.startsWith("https://") }.orEmpty(),
            durationMs = if (metadata.isNull("durationMs")) -1L else metadata.optLong("durationMs", -1L),
            candidates = finalCandidates,
            detailEndpoint = fetched.endpoint
        )
    }

    private data class ResolvedShare(val awemeId: String, val finalUrl: String)
    private data class DetailPayload(val body: String, val endpoint: String)

    private fun resolveShareText(shareText: String): ResolvedShare {
        val shareUrl = LinkAnalyzer.extractUrl(shareText)
            ?: throw IOException("没有从分享文案中找到抖音链接。")
        val start = runCatching { URL(shareUrl) }.getOrElse {
            throw IOException("分享链接格式不正确。")
        }
        require(start.protocol.equals("https", true)) { "只允许 HTTPS 分享链接。" }
        require(isAllowedDouyinHost(start.host)) { "这不是受支持的抖音分享域名。" }

        var current = start
        repeat(MAX_REDIRECTS + 1) {
            val connection = (current.openConnection() as? HttpURLConnection)
                ?: throw IOException("无法连接抖音分享地址。")
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = CONNECT_TIMEOUT_MS
                connection.readTimeout = READ_TIMEOUT_MS
                connection.requestMethod = "GET"
                connection.setRequestProperty("User-Agent", MOBILE_USER_AGENT)
                connection.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8")
                connection.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                val status = connection.responseCode
                if (status in REDIRECT_CODES) {
                    val location = connection.getHeaderField("Location")
                        ?: throw IOException("抖音短链返回重定向，但没有目标地址。")
                    val next = URL(current, location)
                    require(next.protocol.equals("https", true) && isAllowedDouyinHost(next.host)) {
                        "抖音短链跳转到了非抖音域名，已停止解析。"
                    }
                    current = next
                } else {
                    val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                    val body = stream?.use { readLimited(it, MAX_SHARE_BODY_BYTES) }.orEmpty()
                    val finalUrl = connection.url.toString()
                    val id = extractAwemeIdFromUrl(finalUrl)
                        ?: extractAwemeIdFromText(body)
                        ?: throw IOException(
                            "抖音分享链接已打开，但没有在跳转地址或公开页面数据中找到作品 ID。"
                        )
                    return ResolvedShare(id, finalUrl)
                }
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("抖音分享链接重定向次数过多，未能取得作品 ID。")
    }

    private fun fetchDetail(awemeId: String): DetailPayload {
        val failures = mutableListOf<String>()
        // Try the common video aid first, then the alternate aid used by photo/live works.
        for (aid in listOf("392139", "6383")) {
            val endpoint = buildDetailUrl(awemeId, aid)
            val connection = (URL(endpoint).openConnection() as? HttpURLConnection)
                ?: continue
            try {
                connection.instanceFollowRedirects = true
                connection.connectTimeout = CONNECT_TIMEOUT_MS
                connection.readTimeout = DETAIL_TIMEOUT_MS
                connection.requestMethod = "GET"
                connection.setRequestProperty("User-Agent", MOBILE_USER_AGENT)
                connection.setRequestProperty("Accept", "application/json, text/plain, */*")
                connection.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                connection.setRequestProperty("Referer", "https://www.douyin.com/")
                val status = connection.responseCode
                if (status !in 200..299) {
                    failures += "aid=$aid HTTP $status"
                    continue
                }
                val body = connection.inputStream.use { readLimited(it, MAX_DETAIL_BODY_BYTES) }
                if (body.isBlank()) {
                    failures += "aid=$aid 返回空数据"
                    continue
                }
                val json = runCatching { JSONObject(body) }.getOrNull()
                if (json == null) {
                    failures += "aid=$aid 返回的不是 JSON"
                    continue
                }
                val statusCode = json.optInt("status_code", Int.MIN_VALUE)
                if (statusCode != 0) {
                    failures += "aid=$aid status_code=$statusCode"
                    continue
                }
                val detail = json.optJSONObject("aweme_detail")
                if (detail == null) {
                    failures += "aid=$aid 没有 aweme_detail"
                    continue
                }
                val returnedId = detail.optString("aweme_id")
                if (returnedId.isNotBlank() && returnedId != "null" && returnedId != awemeId) {
                    failures += "aid=$aid 返回的作品 ID 不匹配"
                    continue
                }
                return DetailPayload(body, endpoint)
            } catch (error: Exception) {
                failures += "aid=$aid ${error.javaClass.simpleName}"
            } finally {
                connection.disconnect()
            }
        }
        throw IOException(
            "抖音公开详情接口暂时不可用：${failures.distinct().joinToString("；")}。LinkSaver 不会跳转访客页。"
        )
    }

    internal fun buildDetailUrl(awemeId: String, aid: String): String {
        require(awemeId.matches(Regex("\\d{10,30}"))) { "作品 ID 格式不正确。" }
        val encodedId = URLEncoder.encode(awemeId, StandardCharsets.UTF_8.name())
        return "https://api.amemv.com/aweme/v1/aweme/detail/" +
            "?aweme_id=$encodedId&aid=$aid&device_platform=web&version_code=190500&version_name=19.5.0"
    }

    internal fun extractAwemeIdFromUrl(value: String): String? {
        val uri = runCatching { URI(value) }.getOrNull() ?: return null
        uri.rawQuery?.let { query ->
            val match = Regex("(?:^|&)(?:modal_id|aweme_id|item_id|vid|id)=(\\d{10,30})(?:&|$)")
                .find(query)
            if (match != null) return match.groupValues[1]
        }
        val pathMatch = Regex("/(?:share/video|share/slides|video|note)/(\\d{10,30})(?:/|$)")
            .find(uri.path.orEmpty())
        return pathMatch?.groupValues?.get(1)
    }

    internal fun extractAwemeIdFromText(value: String): String? {
        val route = Regex("/(?:share/video|share/slides|video|note)/(\\d{10,30})(?:/|[?#\\s]|$)")
            .find(value)
        if (route != null) return route.groupValues[1]
        val query = Regex("(?:modal_id|aweme_id|item_id|vid)[\"'=:\\s]+(\\d{10,30})")
            .find(value)
        if (query != null) return query.groupValues[1]
        return null
    }

    private fun isAllowedDouyinHost(host: String): Boolean {
        val value = host.lowercase(Locale.ROOT).trimEnd('.')
        return value == "douyin.com" || value.endsWith(".douyin.com") ||
            value == "iesdouyin.com" || value.endsWith(".iesdouyin.com") ||
            value == "snssdk.com" || value.endsWith(".snssdk.com") ||
            value == "amemv.com" || value.endsWith(".amemv.com")
    }

    private fun readLimited(input: java.io.InputStream, maxBytes: Int): String {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (output.size() < maxBytes) {
            val remaining = maxBytes - output.size()
            val read = input.read(buffer, 0, minOf(buffer.size, remaining))
            if (read <= 0) break
            output.write(buffer, 0, read)
        }
        return output.toString(StandardCharsets.UTF_8.name())
    }

    private const val MOBILE_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/123.0.0.0 Mobile Safari/537.36"
    private const val MAX_REDIRECTS = 8
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 10_000
    private const val DETAIL_TIMEOUT_MS = 15_000
    private const val MAX_SHARE_BODY_BYTES = 512 * 1024
    private const val MAX_DETAIL_BODY_BYTES = 4 * 1024 * 1024
    private const val MAX_VIDEO_CANDIDATES = 12
    private const val MAX_PARALLEL_PROBES = 4
    private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
}
