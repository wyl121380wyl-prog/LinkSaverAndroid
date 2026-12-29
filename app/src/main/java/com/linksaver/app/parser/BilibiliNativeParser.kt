package com.linksaver.app.parser

import com.linksaver.app.domain.LinkAnalyzer
import com.linksaver.app.domain.MediaCandidate
import com.linksaver.app.domain.MediaKind
import com.linksaver.app.domain.WatermarkStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale

/**
 * Native public-data resolver for Bilibili video and image dynamic links.
 * Video requests use the current MP4 durl format (fnval=1), so audio and video are
 * already muxed. It only exposes qualities returned by the public API and never
 * bypasses login, membership, copyright, or other platform restrictions.
 */
object BilibiliNativeParser {
    data class Result(
        val title: String,
        val author: String,
        val coverUrl: String,
        val durationMs: Long,
        val candidates: List<MediaCandidate>,
        val contentType: ContentType,
        val source: String,
        val partCount: Int = 1
    ) {
        enum class ContentType { VIDEO, IMAGES }

        val message: String
            get() = when (contentType) {
                ContentType.VIDEO -> "哔哩哔哩原生解析完成：找到 " +
                    candidates.count { it.kind == MediaKind.VIDEO } + " 个可下载清晰度" +
                    (if (candidates.any { it.kind == MediaKind.IMAGE }) "，另含封面图片。" else "。") +
                    (if (partCount > 1) "当前先提供第 1P，共 " + partCount + "P。" else "")
                ContentType.IMAGES -> "哔哩哔哩图文解析完成：找到 " +
                    candidates.count { it.kind == MediaKind.IMAGE } + " 张图片。"
            }
    }

    private data class VideoRef(val key: String, val value: String)
    private data class WbiKeys(val image: String, val sub: String)

    suspend fun parse(shareText: String): Result = withContext(Dispatchers.IO) {
        val inputUrl = LinkAnalyzer.extractUrl(shareText)
            ?: throw IOException("没有在分享文案中找到哔哩哔哩链接。")
        val resolvedUrl = resolveShareUrl(inputUrl)
        val dynamicId = extractDynamicId(resolvedUrl)
        if (dynamicId != null) parseImages(dynamicId) else {
            val videoRef = extractVideoRef(resolvedUrl)
                ?: throw IOException("没有识别到 BV/av 视频号或图文动态编号。请复制完整的 B 站视频或图文动态链接。")
            parseVideo(VideoRef(videoRef.first, videoRef.second))
        }
    }

    private fun parseVideo(ref: VideoRef): Result {
        val view = getJson(buildVideoRefUrl(ref.key to ref.value))
        ensureApiSuccess(view, "获取视频详情")
        val data = view.optJSONObject("data") ?: throw IOException("B 站视频详情缺少 data 字段。")
        val bvid = data.optString("bvid").takeIf { it.startsWith("BV") }
            ?: if (ref.key == "bvid") ref.value else ""
        val pages = data.optJSONArray("pages")
        val firstPage = pages?.optJSONObject(0)
        val cid = firstPage?.optLong("cid", 0L)?.takeIf { it > 0L }
            ?: data.optLong("cid", 0L).takeIf { it > 0L }
            ?: throw IOException("B 站视频详情没有可用的 CID。")
        if (bvid.isBlank()) throw IOException("B 站视频详情没有返回 BV 号，暂时无法请求播放地址。")

        val keys = fetchWbiKeys()
        // Start with the unauthenticated default quality. Higher public tiers are tried only
        // when the API advertises them; login-only tiers are allowed to fail independently.
        val firstPlayInfo = requestPlayInfo(bvid, cid, 32, keys)
        ensureApiSuccess(firstPlayInfo, "获取 480P 播放地址")
        val firstData = firstPlayInfo.optJSONObject("data")
            ?: throw IOException("B 站播放接口没有返回播放数据。")

        val accepted = readQualityCodes(firstData.optJSONArray("accept_quality"))
            .filter { it in SUPPORTED_PUBLIC_QUALITIES }
            .distinct()
            .sortedDescending()
            .take(MAX_QUALITY_OPTIONS)
            .toMutableList()
        if (32 !in accepted) accepted.add(32)
        val qualityData = linkedMapOf(32 to firstData)
        accepted.filter { it != 32 }.forEach { qn ->
            val result = runCatching { requestPlayInfo(bvid, cid, qn, keys) }.getOrNull()
                ?: return@forEach
            if (result.optInt("code", -1) == 0) {
                result.optJSONObject("data")?.let { qualityData[qn] = it }
            }
        }

        val candidates = mutableListOf<MediaCandidate>()
        qualityData.forEach { (requestedQuality, info) ->
            val durl = info.optJSONArray("durl") ?: return@forEach
            // Do not expose only the first segment as if it were a complete video.
            if (durl.length() != 1) return@forEach
            val segment = durl.optJSONObject(0) ?: return@forEach
            val rawUrl = segment.optString("url").ifBlank {
                segment.optJSONArray("backup_url")?.optString(0).orEmpty()
            }
            val mediaUrl = trustedMediaUrl(rawUrl) ?: return@forEach
            val actualQuality = info.optInt("quality", requestedQuality)
            val dimensions = qualityDimensions(actualQuality)
            candidates += MediaCandidate(
                url = mediaUrl,
                kind = MediaKind.VIDEO,
                sourceField = "bilibili_qn_" + actualQuality,
                width = dimensions.first,
                height = dimensions.second,
                codec = "AVC / MP4",
                hasAudio = true,
                watermark = WatermarkStatus.UNKNOWN,
                referer = BILIBILI_REFERER
            )
        }

        if (candidates.isEmpty()) {
            throw IOException(
                "已取得视频详情，但没有找到完整的单文件 MP4 播放地址。" +
                    "可能是登录/会员画质、版权限制，或接口只返回了分段资源。"
            )
        }

        val cover = trustedImageUrl(data.optString("pic")).orEmpty()
        if (cover.isNotBlank()) {
            candidates += MediaCandidate(
                url = cover,
                kind = MediaKind.IMAGE,
                sourceField = "bilibili-video-cover",
                watermark = WatermarkStatus.UNKNOWN,
                referer = BILIBILI_REFERER
            )
        }

        return Result(
            title = data.optString("title").takeUnless { it == "null" }.orEmpty(),
            author = data.optJSONObject("owner")?.optString("name").orEmpty(),
            coverUrl = cover,
            durationMs = data.optLong("duration", -1L).let { if (it > 0L) it * 1000L else -1L },
            candidates = candidates.distinctBy { it.kind.name + "|" + it.url },
            contentType = Result.ContentType.VIDEO,
            source = "x/web-interface/view + x/player/wbi/playurl",
            partCount = pages?.length()?.coerceAtLeast(1) ?: 1
        )
    }

    private fun parseImages(dynamicId: String): Result {
        val response = getJson(
            buildImageDetailUrl(dynamicId),
            referer = "https://t.bilibili.com/" + dynamicId
        )
        ensureApiSuccess(response, "获取图文动态图片")
        val candidates = extractImageCandidates(response.toString(), dynamicId)
        if (candidates.isEmpty()) {
            throw IOException("B 站动态详情已返回，但没有可用图片。可能是动态已删除、仅自己可见或触发了平台风控。")
        }
        return Result(
            title = "哔哩哔哩图文动态",
            author = "",
            coverUrl = candidates.first().url,
            durationMs = -1L,
            candidates = candidates,
            contentType = Result.ContentType.IMAGES,
            source = "x/polymer/web-dynamic/v1/detail/pic"
        )
    }

    private fun requestPlayInfo(bvid: String, cid: Long, qn: Int, keys: WbiKeys): JSONObject {
        val params = buildPlayInfoParams(bvid, cid, qn)
        val query = signWbiParams(params, keys.image, keys.sub)
        return getJson(API_ROOT + "/x/player/wbi/playurl?" + query)
    }

    private fun fetchWbiKeys(): WbiKeys {
        val nav = getJson(API_ROOT + "/x/web-interface/nav")
        val keys = extractWbiKeys(nav.toString())
        if (keys == null) {
            // /nav currently returns code=-101 for anonymous visitors in some regions,
            // but still includes data.wbi_img. Use those public signing keys when present.
            ensureApiSuccess(nav, "获取 B 站播放签名参数")
            throw IOException("B 站没有返回完整的 WBI 签名图片参数。")
        }
        return WbiKeys(keys.first, keys.second)
    }

    internal fun extractWbiKeys(body: String): Pair<String, String>? {
        val nav = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val code = nav.optInt("code", -1)
        if (code != 0 && code != -101) return null
        val wbi = nav.optJSONObject("data")?.optJSONObject("wbi_img") ?: return null
        val image = keyFromImageUrl(wbi.optString("img_url"))
        val sub = keyFromImageUrl(wbi.optString("sub_url"))
        if (image.isBlank() || sub.isBlank()) return null
        return image to sub
    }

    internal fun buildPlayInfoParams(
        bvid: String,
        cid: Long,
        qn: Int
    ): Map<String, String> = linkedMapOf(
        "bvid" to bvid,
        "cid" to cid.toString(),
        "qn" to qn.toString(),
        "fnval" to "1",
        "fnver" to "0",
        "fourk" to "0",
        "platform" to "html5"
    )

    internal fun signWbiParams(
        params: Map<String, String>,
        imageKey: String,
        subKey: String,
        timestamp: Long = System.currentTimeMillis() / 1000L
    ): String {
        val mixin = mixinKey(imageKey, subKey)
        val signed = params.toMutableMap()
        signed["wts"] = timestamp.toString()
        val query = signed.toSortedMap().entries.joinToString("&") { (key, value) ->
            val clean = value.replace(ILLEGAL_WBI_CHARACTERS, "")
            encode(key) + "=" + encode(clean)
        }
        return query + "&w_rid=" + md5(query + mixin)
    }

    internal fun mixinKey(imageKey: String, subKey: String): String {
        val raw = imageKey + subKey
        require(raw.length >= MIXIN_KEY_ENC_TAB.maxOrNull()!! + 1) { "WBI 图片密钥长度不正确。" }
        return MIXIN_KEY_ENC_TAB.joinToString("") { index -> raw[index].toString() }.take(32)
    }

    internal fun extractVideoRef(value: String): Pair<String, String>? {
        val bvid = Regex("""(?i)(BV[0-9A-Za-z]{10})""").find(value)?.groupValues?.get(1)
        if (!bvid.isNullOrBlank()) return "bvid" to bvid
        val avid = Regex("""(?i)(?:/|^|[?&])av(\d+)(?:/|$|[?&#])""").find(value)?.groupValues?.get(1)
            ?: Regex("""(?i)\bav(\d+)\b""").find(value)?.groupValues?.get(1)
        return avid?.let { "aid" to it }
    }

    internal fun extractDynamicId(value: String): String? {
        val uri = runCatching { URI(value) }.getOrNull() ?: return null
        val host = uri.host.orEmpty().lowercase(Locale.ROOT)
        val path = uri.path.orEmpty()
        val match = when {
            host == "t.bilibili.com" || host.endsWith(".t.bilibili.com") ->
                Regex("^/(\\d+)").find(path)
            else -> Regex("^/(?:opus|dynamic)/(\\d+)(?:/|$)").find(path)
        }
        return match?.groupValues?.getOrNull(1)
    }

    internal fun keyFromImageUrl(value: String): String {
        val file = runCatching { URI(value).path.substringAfterLast('/') }.getOrDefault("")
        return file.substringBeforeLast('.').takeIf { it.isNotBlank() }.orEmpty()
    }

    internal fun extractImageCandidates(body: String, dynamicId: String): List<MediaCandidate> {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        if (root.optInt("code", -1) != 0) return emptyList()
        val array = root.optJSONArray("data") ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val url = trustedImageUrl(item.optString("src")) ?: continue
                add(
                    MediaCandidate(
                        url = url,
                        kind = MediaKind.IMAGE,
                        sourceField = "bilibili-dynamic-image",
                        width = item.optInt("width").takeIf { it > 0 },
                        height = item.optInt("height").takeIf { it > 0 },
                        referer = "https://t.bilibili.com/" + dynamicId
                    )
                )
            }
        }.distinctBy { it.url }
    }

    internal fun buildVideoRefUrl(ref: Pair<String, String>): String =
        API_ROOT + "/x/web-interface/view?" + ref.first + "=" + encode(ref.second)

    internal fun buildImageDetailUrl(dynamicId: String): String {
        require(dynamicId.matches(Regex("\\d{6,30}"))) { "动态 ID 格式不正确。" }
        return API_ROOT + "/x/polymer/web-dynamic/v1/detail/pic?id=" + dynamicId
    }

    private fun resolveShareUrl(raw: String): String {
        var current = URL(raw)
        require(current.protocol.equals("https", true)) { "B 站分享链接必须使用 HTTPS。" }
        require(isAllowedBilibiliHost(current.host)) { "分享链接不是受支持的 B 站域名。" }
        if (extractVideoRef(raw) != null || extractDynamicId(raw) != null) return raw

        repeat(MAX_REDIRECTS + 1) {
            val connection = current.openConnection() as? HttpURLConnection
                ?: throw IOException("无法连接 B 站分享链接。")
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = CONNECT_TIMEOUT_MS
                connection.readTimeout = READ_TIMEOUT_MS
                connection.requestMethod = "GET"
                connection.setRequestProperty("User-Agent", USER_AGENT)
                connection.setRequestProperty("Referer", BILIBILI_REFERER)
                val code = connection.responseCode
                if (code in REDIRECT_CODES) {
                    val location = connection.getHeaderField("Location")
                        ?: throw IOException("B 站短链接重定向缺少目标地址。")
                    val next = URL(current, location)
                    require(next.protocol.equals("https", true) && isAllowedBilibiliHost(next.host)) {
                        "B 站短链接跳转到了非 B 站域名，已停止解析。"
                    }
                    current = next
                } else {
                    return current.toString()
                }
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("B 站短链接重定向次数过多。")
    }

    private fun getJson(url: String, referer: String = BILIBILI_REFERER): JSONObject {
        val connection = (URL(url).openConnection() as? HttpURLConnection)
            ?: throw IOException("无法连接 B 站接口。")
        try {
            connection.instanceFollowRedirects = true
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.requestMethod = "GET"
            connection.setRequestProperty("User-Agent", USER_AGENT)
            connection.setRequestProperty("Referer", referer)
            connection.setRequestProperty("Origin", "https://www.bilibili.com")
            connection.setRequestProperty("Accept", "application/json,text/plain,*/*")
            connection.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.use { readLimited(it, MAX_RESPONSE_BYTES) }.orEmpty()
            if (code !in 200..299) throw IOException("B 站接口 HTTP " + code + "。")
            return runCatching { JSONObject(body) }
                .getOrElse { throw IOException("B 站接口返回的不是有效 JSON。") }
        } finally {
            connection.disconnect()
        }
    }

    private fun ensureApiSuccess(json: JSONObject, action: String) {
        val code = json.optInt("code", -1)
        if (code != 0) {
            val message = json.optString("message").takeIf { it.isNotBlank() && it != "null" }
                ?: json.optString("msg").takeIf { it.isNotBlank() && it != "null" }
                ?: "接口错误 " + code
            val hint = when (code) {
                -352, 352 -> "（触发平台风控）"
                -101 -> "（该播放地址需要 B 站账号登录；普通公开画质可尝试 480P）"
                -400 -> "（请求参数不合法；请检查播放参数与 WBI 签名）"
                -404 -> "（视频或动态可能已删除、不可见或不允许公开播放）"
                else -> ""
            }
            throw IOException(action + "失败：" + message + " " + hint)
        }
    }

    private fun readQualityCodes(array: JSONArray?): List<Int> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull {
            array.optInt(it).takeIf { value -> value > 0 }
        }
    }

    private fun qualityDimensions(quality: Int): Pair<Int?, Int?> = when (quality) {
        16 -> 640 to 360
        32 -> 854 to 480
        64 -> 1280 to 720
        else -> null to null
    }

    private fun trustedMediaUrl(raw: String): String? {
        if (raw.isBlank()) return null
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        if (uri.scheme !in setOf("http", "https")) return null
        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        if (!(host.endsWith(".bilivideo.com") || host == "bilivideo.com" ||
                host.endsWith(".hdslb.com") || host == "hdslb.com")
        ) return null
        return uri.toASCIIString().replaceFirst(Regex("^http://"), "https://")
    }

    private fun trustedImageUrl(raw: String): String? {
        if (raw.isBlank()) return null
        val normalized = when {
            raw.startsWith("//") -> "https:" + raw
            raw.startsWith("http://", true) -> raw.replaceFirst(Regex("^http://", RegexOption.IGNORE_CASE), "https://")
            else -> raw
        }
        val uri = runCatching { URI(normalized) }.getOrNull() ?: return null
        if (uri.scheme != "https" || uri.host.isNullOrBlank()) return null
        val host = uri.host.lowercase(Locale.ROOT)
        if (!(host.endsWith(".hdslb.com") || host == "hdslb.com")) return null
        return uri.toASCIIString()
    }

    private fun isAllowedBilibiliHost(host: String): Boolean {
        val value = host.lowercase(Locale.ROOT).trimEnd('.')
        return value == "bilibili.com" || value.endsWith(".bilibili.com") ||
            value == "b23.tv" || value.endsWith(".b23.tv") ||
            value == "bili2233.cn" || value.endsWith(".bili2233.cn")
    }

    private fun md5(value: String): String =
        MessageDigest.getInstance("MD5")
            .digest(value.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun encode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name())

    private fun readLimited(input: java.io.InputStream, limit: Int): String {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (output.size() < limit) {
            val read = input.read(buffer, 0, minOf(buffer.size, limit - output.size()))
            if (read <= 0) break
            output.write(buffer, 0, read)
        }
        return output.toString(StandardCharsets.UTF_8.name())
    }

    private val ILLEGAL_WBI_CHARACTERS = Regex("[!'()*]")
    private val MIXIN_KEY_ENC_TAB = intArrayOf(
        46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35,
        27, 43, 5, 49, 33, 9, 42, 19, 29, 28, 14, 39, 12, 38, 41, 13,
        37, 48, 7, 16, 24, 55, 40, 61, 26, 17, 0, 1, 60, 51, 30, 4,
        22, 25, 54, 21, 56, 59, 6, 63, 57, 62, 11, 36, 20, 34, 44, 52
    )
    private val SUPPORTED_PUBLIC_QUALITIES = setOf(16, 32, 64)
    private const val MAX_QUALITY_OPTIONS = 3
    private const val API_ROOT = "https://api.bilibili.com"
    private const val BILIBILI_REFERER = "https://www.bilibili.com/"
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 15_000
    private const val MAX_RESPONSE_BYTES = 4 * 1024 * 1024
    private const val MAX_REDIRECTS = 8
    private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
}
