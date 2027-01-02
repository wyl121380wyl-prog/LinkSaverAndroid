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
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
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
 * No WebView, browser activity, or visitor-page UI is launched. Public page HTML may
 * be fetched in the background only as a data fallback; it is never rendered.
 *
 * The parser tries current public web detail, legacy iteminfo, and legacy app detail
 * response shapes. It does not forge private API signatures or bypass verification.
 */
object DouyinNativeParser {
    data class Result(
        val awemeId: String,
        val title: String,
        val author: String,
        val coverUrl: String,
        val durationMs: Long,
        val candidates: List<MediaCandidate>,
        val detailEndpoint: String,
        val isPhotoWork: Boolean
    ) {
        val videoCount: Int get() = candidates.count { it.kind == MediaKind.VIDEO }
        val audioCount: Int get() = candidates.count { it.kind == MediaKind.AUDIO }
        val imageCount: Int get() = candidates.count { it.kind == MediaKind.IMAGE }

        val message: String
            get() = "原生解析完成：找到 $videoCount 个可验证视频档位、$imageCount 张图文图片、$audioCount 个音频资源。结果直接显示在 LinkSaver。"
    }

    private data class HttpResult(
        val status: Int,
        val finalUrl: String,
        val contentType: String?,
        val body: String,
        val location: String?
    )

    private data class ShareResolution(
        val awemeId: String,
        val finalUrl: String,
        val pageHtml: String,
        val isPhotoPage: Boolean
    )

    private data class DetailPayload(val body: String, val endpoint: String)

    private data class DetailAttempt(val label: String, val url: String, val userAgent: String)

    suspend fun parse(shareText: String): Result {
        val resolved = withContext(Dispatchers.IO) { resolveShareText(shareText) }
        val pageHtml = withContext(Dispatchers.IO) {
            if (resolved.pageHtml.isNotBlank()) resolved.pageHtml
            else fetchSharePageHtml(resolved.awemeId, resolved.isPhotoPage)
        }
        val fetched = withContext(Dispatchers.IO) {
            fetchDetail(resolved.awemeId, pageHtml, resolved.isPhotoPage)
        }

        val metadata = DouyinMediaExtractor.metadataFromPayload(fetched.body) ?: JSONObject()
        val workReferer = if (resolved.isPhotoPage) {
            "https://www.douyin.com/note/${resolved.awemeId}"
        } else {
            "https://www.douyin.com/video/${resolved.awemeId}"
        }
        val extracted = DouyinMediaExtractor.fromPayload(
            fetched.body,
            workReferer
        )
        val videoCandidates = extracted
            .filter { it.kind == MediaKind.VIDEO }
            .distinctBy { it.url }
            .take(MAX_VIDEO_CANDIDATES)

        val probed = coroutineScope {
            val semaphore = Semaphore(MAX_PARALLEL_PROBES)
            videoCandidates.map { candidate ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        DouyinMediaProbe.verifyWithFallbacks(
                            candidate = candidate,
                            referer = workReferer,
                            userAgent = DESKTOP_USER_AGENT
                        )
                    }
                }
            }.awaitAll()
        }

        val verifiedVideos = probed.mapNotNull { it.candidate }
        val audioCandidates = extracted.filter { it.kind == MediaKind.AUDIO }
        val imageCandidates = extracted.filter { it.kind == MediaKind.IMAGE }
            .distinctBy { it.url }
            .take(MAX_IMAGE_CANDIDATES)
        val probedImages = coroutineScope {
            val semaphore = Semaphore(MAX_PARALLEL_PROBES)
            imageCandidates.map { candidate ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        DouyinMediaProbe.verifyImageWithFallbacks(
                            candidate = candidate,
                            referer = workReferer,
                            userAgent = DESKTOP_USER_AGENT
                        )
                    }
                }
            }.awaitAll()
        }
        val verifiedImages = probedImages.mapNotNull { it.candidate }
        val finalCandidates = (verifiedVideos + verifiedImages + audioCandidates)
            .distinctBy { it.kind.name + "|" + it.url }

        if (finalCandidates.isEmpty()) {
            val failed = (probed.mapNotNull { it.failure } + probedImages.mapNotNull { it.failure })
                .distinct().take(8)
            val reason = when {
                videoCandidates.isEmpty() && imageCandidates.isEmpty() ->
                    "响应中没有提取到可公开访问的视频、图集图片或动态图片资源字段。"
                imageCandidates.isNotEmpty() && verifiedImages.isEmpty() ->
                    "提取到 ${imageCandidates.size} 个图片地址，但图片内容检查全部失败。"
                videoCandidates.isNotEmpty() && verifiedVideos.isEmpty() ->
                    "视频地址探测未通过。"
                else -> "媒体地址探测未通过。"
            } + failed.takeIf { it.isNotEmpty() }?.joinToString("；", prefix = "探测详情：").orEmpty()
            throw IOException(
                "详情已取得，但没有可用的公开媒体资源。$reason" +
                    "（作品 ID：${resolved.awemeId}；详情源：${fetched.endpoint}）"
            )
        }

        return Result(
            awemeId = resolved.awemeId,
            title = metadata.optString("title").takeUnless { it == "null" }.orEmpty(),
            author = metadata.optString("author").takeUnless { it == "null" }.orEmpty(),
            coverUrl = metadata.optString("coverUrl").takeIf { it.startsWith("https://") }.orEmpty(),
            durationMs = if (metadata.isNull("durationMs")) -1L else metadata.optLong("durationMs", -1L),
            candidates = finalCandidates,
            detailEndpoint = fetched.endpoint,
            isPhotoWork = resolved.isPhotoPage || DouyinMediaExtractor.isPhotoWork(fetched.body)
        )
    }

    private fun resolveShareText(shareText: String): ShareResolution {
        val shareUrl = LinkAnalyzer.extractUrl(shareText)
            ?: throw IOException("链接识别阶段失败：分享文案中没有找到有效的抖音 URL。")
        val start = runCatching { URL(shareUrl) }.getOrElse {
            throw IOException("链接识别阶段失败：URL 格式不正确。")
        }
        require(start.protocol.equals("https", true)) { "链接识别阶段失败：只允许 HTTPS 分享链接。" }
        require(isAllowedDouyinHost(start.host)) { "链接识别阶段失败：分享域名不是抖音域名。" }

        val directId = extractAwemeIdFromUrl(shareUrl)
        if (directId != null && start.host.lowercase(Locale.ROOT) != "v.douyin.com") {
            return ShareResolution(
                awemeId = directId,
                finalUrl = shareUrl,
                pageHtml = "",
                isPhotoPage = isPhotoPageUrl(shareUrl)
            )
        }

        val errors = mutableListOf<String>()
        for (userAgent in listOf(DESKTOP_USER_AGENT, MOBILE_USER_AGENT)) {
            var current = start
            try {
                repeat(MAX_REDIRECTS + 1) {
                    val response = request(
                        url = current.toString(),
                        userAgent = userAgent,
                        referer = "https://v.douyin.com/",
                        followRedirects = false,
                        timeoutMs = SHARE_TIMEOUT_MS,
                        maxBodyBytes = MAX_SHARE_BODY_BYTES
                    )
                    if (response.status in REDIRECT_CODES) {
                        val location = response.location
                            ?: throw IOException("HTTP ${response.status} 缺少 Location")
                        val next = URL(current, location)
                        require(
                            next.protocol.equals("https", true) &&
                                isAllowedDouyinHost(next.host)
                        ) { "短链跳转到了非抖音域名，已停止解析" }
                        current = next
                    } else {
                        val id = extractAwemeIdFromUrl(response.finalUrl)
                            ?: extractAwemeIdFromText(response.body)
                            ?: extractAwemeIdFromHtml(response.body)
                        if (id != null) {
                            val photoPage = isPhotoPageUrl(response.finalUrl) ||
                                isPhotoPageUrl(current.toString()) ||
                                bodyIndicatesPhotoPage(response.body, id)
                            return ShareResolution(
                                awemeId = id,
                                finalUrl = response.finalUrl,
                                pageHtml = response.body,
                                isPhotoPage = photoPage
                            )
                        }
                        errors += "${userAgentLabel(userAgent)} HTTP ${response.status}，未发现作品 ID，正文 ${response.body.length} 字符${verificationHint(response.body)}"
                        throw IOException("响应中没有作品 ID")
                    }
                }
                errors += "${userAgentLabel(userAgent)} 重定向超过 ${MAX_REDIRECTS} 次"
            } catch (error: Exception) {
                val detail = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
                errors += "${userAgentLabel(userAgent)} $detail"
            }
        }
        throw IOException(
            "短链接解析阶段失败：${errors.distinct().joinToString("；")}。请确认分享链接有效；本次没有打开抖音访客页面。"
        )
    }

    private fun fetchSharePageHtml(awemeId: String, preferPhotoPage: Boolean): String {
        val errors = mutableListOf<String>()
        for (pageUrl in buildSharePageUrls(awemeId, preferPhotoPage)) {
            try {
                val response = request(
                    url = pageUrl,
                    userAgent = DESKTOP_USER_AGENT,
                    referer = if (preferPhotoPage) "https://www.douyin.com/note/$awemeId" else "https://www.douyin.com/video/$awemeId",
                    followRedirects = true,
                    timeoutMs = DETAIL_TIMEOUT_MS,
                    maxBodyBytes = MAX_SHARE_BODY_BYTES
                )
                if (response.status in 200..299 && response.body.isNotBlank()) {
                    return response.body
                }
                errors += "${URL(pageUrl).host} HTTP ${response.status}"
            } catch (error: Exception) {
                errors += "${URL(pageUrl).host} ${error.javaClass.simpleName}"
            }
        }
        // HTML is only a public-data fallback. No private request signatures are generated.
        return ""
    }

    private fun fetchDetail(awemeId: String, pageHtml: String, preferPhotoPage: Boolean): DetailPayload {
        val dytk = extractDytk(pageHtml)
        val encodedId = URLEncoder.encode(awemeId, StandardCharsets.UTF_8.name())
        val attempts = buildList {
            add(
                DetailAttempt(
                    "web-detail",
                    "https://www.douyin.com/aweme/v1/web/aweme/detail/?aweme_id=$encodedId&aid=6383&device_platform=webapp",
                    DESKTOP_USER_AGENT
                )
            )
            if (dytk.isNotBlank()) {
                add(
                    DetailAttempt(
                        "legacy-iteminfo-dytk",
                        "https://www.iesdouyin.com/web/api/v2/aweme/iteminfo/?item_ids=$encodedId&dytk=${URLEncoder.encode(dytk, StandardCharsets.UTF_8.name())}",
                        MOBILE_USER_AGENT
                    )
                )
            }
            add(
                DetailAttempt(
                    "legacy-iteminfo",
                    "https://www.iesdouyin.com/web/api/v2/aweme/iteminfo/?item_ids=$encodedId",
                    MOBILE_USER_AGENT
                )
            )
            add(
                DetailAttempt(
                    "app-detail-aid6383",
                    "https://api.amemv.com/aweme/v1/aweme/detail/?aweme_id=$encodedId&aid=6383&device_platform=android&version_code=190500&version_name=19.5.0",
                    MOBILE_USER_AGENT
                )
            )
            add(
                DetailAttempt(
                    "app-detail-aid392139",
                    "https://api.amemv.com/aweme/v1/aweme/detail/?aweme_id=$encodedId&aid=392139&device_platform=web&version_code=190500&version_name=19.5.0",
                    MOBILE_USER_AGENT
                )
            )
        }

        val failures = mutableListOf<String>()
        for (attempt in attempts) {
            try {
                val response = request(
                    url = attempt.url,
                    userAgent = attempt.userAgent,
                    referer = if (preferPhotoPage) "https://www.douyin.com/note/$awemeId" else "https://www.douyin.com/video/$awemeId",
                    followRedirects = true,
                    timeoutMs = DETAIL_TIMEOUT_MS,
                    maxBodyBytes = MAX_DETAIL_BODY_BYTES
                )
                if (response.status !in 200..299) {
                    failures += "${attempt.label}=HTTP${response.status}${verificationHint(response.body)}"
                    continue
                }
                val payload = response.body.takeIf { isValidDetailPayload(it, awemeId) }
                if (payload != null) {
                    return DetailPayload(payload, attempt.label)
                }
                failures += "${attempt.label}=空包/JSON结构不匹配(${response.body.length}字符)"
            } catch (error: Exception) {
                failures += "${attempt.label}=${error.javaClass.simpleName}"
            }
        }

        // Gallery posts can render on /note/ and /share/slides/ rather than /video/.
        // Inspect the first resolved page, then try the matching public share-page route.
        // We do not synthesize a_bogus / private request signatures for slidesinfo.
        if (pageHtml.isNotBlank()) {
            for ((index, payload) in extractEmbeddedJsonPayloads(pageHtml).withIndex()) {
                if (isValidDetailPayload(payload, awemeId)) {
                    return DetailPayload(payload, "resolved-share-page-ssr-$index")
                }
            }
        }

        val alternateHtmlSources = mutableListOf<Pair<String, String>>()
        val alternatePhotoPreference = !preferPhotoPage
        val alternatePageUrls = buildSharePageUrls(awemeId, alternatePhotoPreference)
        for (pageUrl in alternatePageUrls) {
            try {
                val response = request(
                    url = pageUrl,
                    userAgent = DESKTOP_USER_AGENT,
                    referer = if (preferPhotoPage) "https://www.douyin.com/note/$awemeId" else "https://www.douyin.com/video/$awemeId",
                    followRedirects = true,
                    timeoutMs = SHARE_TIMEOUT_MS,
                    maxBodyBytes = MAX_SHARE_BODY_BYTES
                )
                if (response.status in 200..299 && response.body.isNotBlank() &&
                    alternateHtmlSources.none { it.second == response.body }
                ) {
                    alternateHtmlSources += pageUrl to response.body
                } else {
                    failures += "${URL(pageUrl).host}=HTTP${response.status}/空页面"
                }
            } catch (error: Exception) {
                failures += "${URL(pageUrl).host}=${error.javaClass.simpleName}"
            }
        }
        var ssrIndex = 0
        for ((source, html) in alternateHtmlSources) {
            for (payload in extractEmbeddedJsonPayloads(html)) {
                if (isValidDetailPayload(payload, awemeId)) {
                    return DetailPayload(payload, "$source-ssr-$ssrIndex")
                }
                ssrIndex++
            }
        }
        failures += if (pageHtml.isBlank() && alternateHtmlSources.isEmpty()) {
            "share-page-html=不可用"
        } else {
            "share-page-ssr=未包含匹配作品详情"
        }

        throw IOException(
            "作品详情解析阶段失败：${failures.distinct().joinToString("；")}。作品 ID：$awemeId。本次没有打开访客页面。"
        )
    }

    private fun request(
        url: String,
        userAgent: String,
        referer: String,
        followRedirects: Boolean,
        timeoutMs: Int,
        maxBodyBytes: Int
    ): HttpResult {
        val connection = (URL(url).openConnection() as? HttpURLConnection)
            ?: throw IOException("不支持的网络协议")
        try {
            connection.instanceFollowRedirects = followRedirects
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = timeoutMs
            connection.requestMethod = "GET"
            connection.setRequestProperty("User-Agent", userAgent)
            connection.setRequestProperty(
                "Accept",
                "application/json,text/plain,text/html,application/xhtml+xml,*/*;q=0.8"
            )
            connection.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            connection.setRequestProperty("Referer", referer)
            connection.setRequestProperty("Origin", "https://www.douyin.com")
            val status = connection.responseCode
            val stream = if (status in 200..299 || status in REDIRECT_CODES) {
                runCatching { connection.inputStream }.getOrNull()
            } else {
                connection.errorStream
            }
            val body = stream?.use { readLimited(it, maxBodyBytes) }.orEmpty()
            return HttpResult(
                status = status,
                finalUrl = connection.url.toString(),
                contentType = connection.contentType,
                body = body,
                location = connection.getHeaderField("Location")
            )
        } finally {
            connection.disconnect()
        }
    }

    internal fun isValidDetailPayload(body: String, expectedId: String): Boolean {
        val root = runCatching { JSONTokener(body).nextValue() }.getOrNull() ?: return false
        val top = root as? JSONObject
        val statusCode = top?.let {
            if (it.has("status_code") && !it.isNull("status_code")) it.optInt("status_code", Int.MIN_VALUE)
            else Int.MIN_VALUE
        } ?: Int.MIN_VALUE
        if (statusCode != Int.MIN_VALUE && statusCode != 0) return false

        val matchingWork = containsMatchingWork(root, expectedId, 0)
        if (!matchingWork) return false

        val normalized = root.toString()
        // A detail payload without any direct media URL is not a usable parse result.
        // Reject it so the parser continues to the public page SSR fallbacks.
        val candidates = DouyinMediaExtractor.fromPayload(normalized)
        return candidates.isNotEmpty()
    }

    private fun containsMatchingWork(value: Any?, expectedId: String, depth: Int): Boolean {
        if (depth > 40 || value == null || value == JSONObject.NULL) return false
        return when (value) {
            is JSONObject -> {
                val id = sequenceOf("aweme_id", "item_id", "itemId", "group_id")
                    .map { value.optString(it) }
                    .firstOrNull { it.isNotBlank() && it != "null" }
                val hasMediaNode = value.has("video") || value.has("images") ||
                    value.has("image_list") || value.has("imageList") ||
                    value.has("image_data") || value.has("imageData") ||
                    value.has("slides") || value.has("photo_list") || value.has("photoList") ||
                    hasImagePostCollection(value) || value.optInt("aweme_type", -1) in setOf(2, 68, 150)
                (id == expectedId && hasMediaNode) ||
                    value.keys().asSequence().any { key ->
                        containsMatchingWork(value.opt(key), expectedId, depth + 1)
                    }
            }
            is JSONArray -> (0 until value.length()).any {
                containsMatchingWork(value.opt(it), expectedId, depth + 1)
            }
            else -> false
        }
    }

    private fun extractEmbeddedJsonPayloads(html: String): List<String> {
        if (html.isBlank()) return emptyList()
        val markers = listOf(
            "_ROUTER_DATA",
            "__ROUTER_DATA__",
            "RENDER_DATA",
            "SIGI_STATE",
            "__NEXT_DATA__",
            "videoInfoRes",
            "item_list",
            "itemInfo",
            "item_info",
            "slidesInfo",
            "slidesinfo"
        )
        val found = linkedSetOf<String>()
        markers.forEach { marker ->
            var from = 0
            while (from < html.length) {
                val at = html.indexOf(marker, from, ignoreCase = true)
                if (at < 0) break
                val startObject = html.indexOf('{', at + marker.length)
                val startArray = html.indexOf('[', at + marker.length)
                val start = listOf(startObject, startArray).filter { it >= 0 }.minOrNull()
                if (start != null) {
                    balancedJsonAt(html, start)?.let(found::add)
                }
                from = at + marker.length
            }
        }
        return found.toList()
    }

    private fun balancedJsonAt(text: String, start: Int): String? {
        if (start !in text.indices) return null
        val opening = text[start]
        if (opening != '{' && opening != '[') return null
        val stack = ArrayDeque<Char>()
        var inString = false
        var escaped = false
        for (index in start until text.length) {
            val char = text[index]
            if (inString) {
                if (escaped) escaped = false
                else if (char == '\\') escaped = true
                else if (char == '"') inString = false
                continue
            }
            when (char) {
                '"' -> inString = true
                '{' -> stack.addLast('}')
                '[' -> stack.addLast(']')
                '}', ']' -> {
                    if (stack.isEmpty() || stack.removeLast() != char) return null
                    if (stack.isEmpty()) return text.substring(start, index + 1)
                }
            }
        }
        return null
    }

    private fun hasImagePostCollection(value: JSONObject): Boolean {
        val containers = listOf("image_post_info", "imagePostInfo", "image_info", "imageInfo")
            .mapNotNull(value::optJSONObject)
        return containers.any { container ->
            listOf("images", "image_list", "imageList", "image_data", "imageData")
                .any { container.optJSONArray(it) != null }
        }
    }

    /**
     * Douyin share text often labels gallery posts as "图文作品", while the
     * resolved URL can still point at a generic video route. Keep this signal
     * separate from media extraction so the app does not mistake a photo post
     * carrying a motion clip for an ordinary video.
     */
    internal fun isPhotoShareText(shareText: String): Boolean {
        val normalized = shareText.lowercase(Locale.ROOT)
        return listOf(
            "图文作品", "图片作品", "动态图片", "实况照片",
            "live photo", "livephoto", "photo mode", "图集作品", "多图作品"
        ).any { marker -> normalized.contains(marker) }
    }

    internal fun isPhotoPageUrl(raw: String): Boolean {
        val path = runCatching { URI(raw).path.orEmpty().lowercase(Locale.ROOT) }.getOrDefault("")
        return path.contains("/note/") || path.contains("/slides/") ||
            path.contains("/share/slides/")
    }

    private fun bodyIndicatesPhotoPage(body: String, awemeId: String): Boolean =
        Regex("""(?i)/(?:note|slides|share/slides)/${Regex.escape(awemeId)}(?:[/?"'#]|$)""")
            .containsMatchIn(body)

    internal fun buildSharePageUrls(awemeId: String, preferPhotoPage: Boolean): List<String> {
        require(awemeId.matches(Regex("\\d{8,30}"))) { "作品 ID 格式不正确。" }
        val photo = listOf(
            "https://www.iesdouyin.com/share/slides/$awemeId/",
            "https://www.douyin.com/note/$awemeId",
            "https://www.douyin.com/share/slides/$awemeId/"
        )
        val video = listOf(
            "https://www.iesdouyin.com/share/video/$awemeId/",
            "https://www.douyin.com/video/$awemeId/"
        )
        return (if (preferPhotoPage) photo + video else video + photo).distinct()
    }

    internal fun extractAwemeIdFromUrl(value: String): String? {
        val uri = runCatching { URI(value) }.getOrNull() ?: return extractAwemeIdFromText(value)
        uri.rawQuery?.let { query ->
            val match = Regex("(?:^|&)(?:modal_id|aweme_id|item_id|itemId|vid|id)=(\\d{8,30})(?:&|$)")
                .find(query)
            if (match != null) return match.groupValues[1]
        }
        return extractAwemeIdFromText(uri.path.orEmpty())
    }

    internal fun extractAwemeIdFromText(value: String): String? {
        val patterns = listOf(
            Regex("/(?:share/)?(?:video|note|slides)/(\\d{8,30})(?:/|[?#\\s]|$)"),
            Regex("""(?:modal_id|aweme_id|item_id|itemId|group_id|vid)["'=:\s]+(\d{8,30})"""),
            Regex("""["']itemId["']\s*:\s*["']?(\d{8,30})""")
        )
        return patterns.firstNotNullOfOrNull { pattern ->
            pattern.find(value)?.groupValues?.getOrNull(1)
        }
    }

    private fun extractAwemeIdFromHtml(value: String): String? = extractAwemeIdFromText(value)

    private fun extractDytk(html: String): String =
        Regex("""dytk\s*[:=]\s*["']([^"']+)["']""")
            .find(html)
            ?.groupValues
            ?.getOrNull(1)
            .orEmpty()

    private fun verificationHint(body: String): String {
        val text = body.lowercase(Locale.ROOT)
        return when {
            "verify" in text || "captcha" in text || "验证码" in body || "验证" in body -> "(疑似验证页)"
            "argussecurityplugin" in text -> "(接口风控拒绝)"
            else -> ""
        }
    }

    private fun userAgentLabel(value: String): String =
        if (value == DESKTOP_USER_AGENT) "桌面UA" else "移动UA"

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

    internal fun buildWebDetailUrl(awemeId: String): String {
        require(awemeId.matches(Regex("\\d{8,30}"))) { "作品 ID 格式不正确。" }
        return "https://www.douyin.com/aweme/v1/web/aweme/detail/" +
            "?aweme_id=$awemeId&aid=6383&device_platform=webapp"
    }

    internal fun buildItemInfoUrl(awemeId: String, dytk: String? = null): String {
        require(awemeId.matches(Regex("\\d{8,30}"))) { "作品 ID 格式不正确。" }
        val suffix = dytk?.takeIf { it.isNotBlank() }?.let {
            "&dytk=${URLEncoder.encode(it, StandardCharsets.UTF_8.name())}"
        }.orEmpty()
        return "https://www.iesdouyin.com/web/api/v2/aweme/iteminfo/?item_ids=$awemeId$suffix"
    }

    internal fun buildAppDetailUrl(awemeId: String, aid: String): String {
        require(awemeId.matches(Regex("\\d{8,30}"))) { "作品 ID 格式不正确。" }
        val encodedId = URLEncoder.encode(awemeId, StandardCharsets.UTF_8.name())
        return "https://api.amemv.com/aweme/v1/aweme/detail/" +
            "?aweme_id=$encodedId&aid=$aid&device_platform=android&version_code=190500&version_name=19.5.0"
    }

    const val DOWNLOAD_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private const val DESKTOP_USER_AGENT = DOWNLOAD_USER_AGENT
    private const val MOBILE_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13; 2210132C Build/TKQ1.220829.002) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/123.0.0.0 Mobile Safari/537.36"
    private const val MAX_REDIRECTS = 8
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val SHARE_TIMEOUT_MS = 12_000
    private const val DETAIL_TIMEOUT_MS = 15_000
    private const val MAX_SHARE_BODY_BYTES = 768 * 1024
    private const val MAX_DETAIL_BODY_BYTES = 5 * 1024 * 1024
    private const val MAX_VIDEO_CANDIDATES = 12
    private const val MAX_IMAGE_CANDIDATES = 80
    private const val MAX_PARALLEL_PROBES = 4
    private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
}
