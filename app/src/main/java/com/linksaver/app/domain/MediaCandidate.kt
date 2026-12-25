package com.linksaver.app.domain

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.Locale

/** Watermark status is only set to clear/watermarked when the page data explicitly says so. */
enum class WatermarkStatus(val label: String) {
    PLATFORM_MARKED_CLEAR("平台字段标记无水印（未做画面验证）"),
    UNKNOWN("水印状态未知"),
    PLATFORM_MARKED_WATERMARKED("平台字段标记带水印")
}

data class MediaCandidate(
    val url: String,
    val kind: MediaKind,
    val sourceField: String,
    val width: Int? = null,
    val height: Int? = null,
    val bitrateKbps: Int? = null,
    val fps: Double? = null,
    val codec: String? = null,
    val hasAudio: Boolean? = null,
    val watermark: WatermarkStatus = WatermarkStatus.UNKNOWN,
    val referer: String? = null
) {
    val shortSide: Int? get() = if (width != null && height != null) minOf(width, height) else null
    val resolutionLabel: String get() = shortSide?.let { "${it}p" } ?: "分辨率未知"
    val fileExtension: String get() {
        val ext = runCatching { URI(url).path.substringAfterLast('.', "").lowercase(Locale.ROOT) }.getOrDefault("")
        return when (ext) {
            "jpeg", "jpg", "png", "webp", "gif", "avif", "bmp", "mp4", "m4v", "mov", "webm", "mp3", "m4a", "aac", "ogg", "opus", "wav", "flac" -> ".$ext"
            else -> kind.extension
        }
    }
    val mimeType: String get() = when (fileExtension.lowercase(Locale.ROOT)) {
        ".png" -> "image/png"
        ".webp" -> "image/webp"
        ".gif" -> "image/gif"
        ".avif" -> "image/avif"
        ".bmp" -> "image/bmp"
        ".mp4", ".m4v" -> "video/mp4"
        ".mov" -> "video/quicktime"
        ".webm" -> "video/webm"
        ".mp3" -> "audio/mpeg"
        ".m4a" -> "audio/mp4"
        ".aac" -> "audio/aac"
        ".ogg", ".opus" -> "audio/ogg"
        ".wav" -> "audio/wav"
        ".flac" -> "audio/flac"
        else -> kind.mime
    }
    val detailLabel: String get() = buildList {
        if (width != null && height != null) add("${width}×${height}")
        bitrateKbps?.let { add("${it} kbps") }
        fps?.let { add("${it} FPS") }
        codec?.let { add(it) }
        add(watermark.label)
    }.joinToString(" · ")

    fun toJson(): JSONObject = JSONObject().apply {
        put("url", url); put("kind", kind.name); put("sourceField", sourceField)
        put("width", width ?: JSONObject.NULL); put("height", height ?: JSONObject.NULL)
        put("bitrateKbps", bitrateKbps ?: JSONObject.NULL); put("fps", fps ?: JSONObject.NULL)
        put("codec", codec ?: JSONObject.NULL); put("hasAudio", hasAudio ?: JSONObject.NULL)
        put("watermark", watermark.name); put("referer", referer ?: JSONObject.NULL)
    }

    companion object {
        fun fromJson(json: JSONObject): MediaCandidate? = runCatching {
            MediaCandidate(
                url = json.getString("url"),
                kind = MediaKind.valueOf(json.optString("kind", "UNKNOWN")),
                sourceField = json.optString("sourceField", "unknown"),
                width = json.optIntOrNull("width"),
                height = json.optIntOrNull("height"),
                bitrateKbps = json.optIntOrNull("bitrateKbps"),
                fps = json.optDoubleOrNull("fps"),
                codec = json.optString("codec").takeIf { it.isNotBlank() && it != "null" },
                hasAudio = json.optBooleanOrNull("hasAudio"),
                watermark = runCatching { WatermarkStatus.valueOf(json.optString("watermark", "UNKNOWN")) }.getOrDefault(WatermarkStatus.UNKNOWN),
                referer = json.optString("referer").takeIf { it.isNotBlank() && it != "null" }
            )
        }.getOrNull()

        private fun JSONObject.optIntOrNull(key: String): Int? = if (isNull(key) || !has(key)) null else optInt(key).takeIf { it > 0 }
        private fun JSONObject.optDoubleOrNull(key: String): Double? = if (isNull(key) || !has(key)) null else optDouble(key).takeIf { it > 0 }
        private fun JSONObject.optBooleanOrNull(key: String): Boolean? = if (isNull(key) || !has(key)) null else optBoolean(key)
    }
}

object CandidateRanking {
    fun rank(items: List<MediaCandidate>): List<MediaCandidate> = items.sortedWith(
        compareBy<MediaCandidate> { when (it.watermark) {
            WatermarkStatus.PLATFORM_MARKED_CLEAR -> 0
            WatermarkStatus.UNKNOWN -> 1
            WatermarkStatus.PLATFORM_MARKED_WATERMARKED -> 2
        } }
            // Prefer the page's normal playback field over a platform download field
            // when both are exposed. This is a source preference, not a watermark remover.
            .thenBy { if (it.sourceField.equals("download_addr", true) || it.sourceField.equals("downloadaddr", true)) 1 else 0 }
            .thenByDescending { it.shortSide ?: 0 }
            .thenByDescending { when (it.hasAudio) { true -> 2; null -> 1; false -> 0 } }
            .thenByDescending { it.bitrateKbps ?: 0 }
            .thenByDescending { it.fps ?: 0.0 }
            .thenBy { codecRank(it.codec) }
    )

    private fun codecRank(codec: String?): Int = when (codec?.lowercase(Locale.ROOT)) {
        "h264", "avc", "avc1" -> 0
        "h265", "hevc", "hev1", "hvc1" -> 1
        null -> 2
        else -> 3
    }
}

/**
 * Selects one automatically downloadable candidate for the one-tap workflow.
 * A Douyin /video/ page must never fall back to a poster/thumbnail image.
 */
object CandidateSelector {
    fun bestForPage(
        items: List<MediaCandidate>,
        platform: Platform?,
        pageUrl: String?
    ): MediaCandidate? {
        val eligible = items.filter {
            it.watermark != WatermarkStatus.PLATFORM_MARKED_WATERMARKED
        }
        if (platform == Platform.DOUYIN && isDouyinVideoPage(pageUrl)) {
            return CandidateRanking.rank(eligible.filter { it.kind == MediaKind.VIDEO }).firstOrNull()
        }
        return CandidateRanking.rank(eligible).firstOrNull()
    }

    private fun isDouyinVideoPage(pageUrl: String?): Boolean {
        if (pageUrl.isNullOrBlank()) return false
        val uri = runCatching { URI(pageUrl) }.getOrNull() ?: return false
        return uri.path.orEmpty().matches(Regex("^/video/\\d+/?$"))
    }
}

/** Parses only media URLs exposed in the page's normal public data/runtime state. */
object CandidateExtractor {
    private val videoAddressKeys = setOf(
        "play_addr", "playaddr", "play_addr_h264", "play_addr_bytevc1", "download_addr", "downloadaddr",
        "playapi", "play_api", "contenturl", "content_url", "videourl", "video_url", "metavideourls"
    )
    private val imageArrayKeys = setOf(
        "images", "image_list", "imagedata", "image_data", "slides", "photolist", "metaimageurls", "coverurl", "cover_url"
    )
    private val videoContextKeys = setOf("video", "bit_rate", "bitrateinfo", "bitratelist", "videolist", "videodetail")
    private val imageContextKeys = setOf("image", "images", "image_list", "imagedata", "image_data", "slides", "photolist", "metaimageurls", "coverurl", "cover_url")

    fun fromPayload(payload: String, referer: String? = null): List<MediaCandidate> {
        val root = runCatching { org.json.JSONTokener(payload).nextValue() }.getOrNull() ?: return emptyList()
        val result = mutableListOf<MediaCandidate>()
        walk(root, "root", WatermarkStatus.UNKNOWN, null, referer, result, 0)
        val deduped = result.distinctBy { it.kind.name + "|" + it.url }
        return CandidateRanking.rank(deduped)
    }

    fun fromResourceUrl(url: String, referer: String? = null): MediaCandidate? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (uri.scheme != "https" || uri.host.isNullOrBlank()) return null
        val path = uri.path.lowercase(Locale.ROOT)
        val query = uri.rawQuery.orEmpty().lowercase(Locale.ROOT)
        val kind = when {
            path.matches(Regex(".*\\.(mp4|m4v|mov|webm)(\\.\\w+)?$")) || query.contains("mime_type=video") || query.contains("type=video") -> MediaKind.VIDEO
            path.matches(Regex(".*\\.(jpg|jpeg|png|webp|gif|avif)(\\.\\w+)?$")) || query.contains("mime_type=image") || query.contains("type=image") -> MediaKind.IMAGE
            else -> return null
        }
        return MediaCandidate(url, kind, "webview-resource", watermark = WatermarkStatus.UNKNOWN, referer = referer)
    }

    private data class Meta(
        val width: Int? = null, val height: Int? = null, val bitrate: Int? = null,
        val fps: Double? = null, val codec: String? = null, val audio: Boolean? = null,
        val watermark: WatermarkStatus = WatermarkStatus.UNKNOWN
    )

    private fun walk(
        value: Any?, path: String, inherited: WatermarkStatus, meta: Meta?, referer: String?,
        out: MutableList<MediaCandidate>, depth: Int
    ) {
        if (depth > 40 || value == null || value == JSONObject.NULL) return
        when (value) {
            is JSONObject -> {
                val localMeta = mergeMeta(value, meta, inherited)
                val keys = value.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val child = value.opt(key)
                    val normalized = key.lowercase(Locale.ROOT)
                    val childPath = "$path.$key"
                    when {
                        normalized in videoAddressKeys -> addUrls(child, MediaKind.VIDEO, key, localMeta, referer, out)
                        normalized in setOf("poster", "thumbnailurl", "thumbnail_url", "coverurl", "cover_url") -> addUrls(child, MediaKind.IMAGE, key, localMeta, referer, out)
                        normalized in imageArrayKeys -> walk(child, childPath, localMeta.watermark, localMeta, referer, out, depth + 1)
                        normalized in setOf("url_list", "urllist", "url", "uri", "src", "currentsrc", "current_src", "contenturl", "content_url", "videourl", "video_url") -> {
                            val kind = when {
                                imageContextKeys.any { path.lowercase(Locale.ROOT).contains(it) } -> MediaKind.IMAGE
                                videoContextKeys.any { path.lowercase(Locale.ROOT).contains(it) } -> MediaKind.VIDEO
                                else -> MediaKind.UNKNOWN
                            }
                            if (kind != MediaKind.UNKNOWN) addUrls(child, kind, key, localMeta, referer, out)
                            else walk(child, childPath, localMeta.watermark, localMeta, referer, out, depth + 1)
                        }
                        else -> walk(child, childPath, localMeta.watermark, localMeta, referer, out, depth + 1)
                    }
                }
            }
            is JSONArray -> for (i in 0 until value.length()) walk(value.opt(i), "$path[$i]", inherited, meta, referer, out, depth + 1)
            is String -> {
                val lower = path.lowercase(Locale.ROOT)
                val kind = when {
                    imageContextKeys.any { lower.contains(it) } -> MediaKind.IMAGE
                    videoContextKeys.any { lower.contains(it) } -> MediaKind.VIDEO
                    else -> MediaKind.UNKNOWN
                }
                val inferred = if (kind != MediaKind.UNKNOWN) kind else {
                    if (lower.contains("resource") || lower.contains("currentSrc", ignoreCase = true)) {
                        fromResourceUrl(value, referer)?.kind ?: MediaKind.UNKNOWN
                    } else MediaKind.UNKNOWN
                }
                if (inferred != MediaKind.UNKNOWN && value.startsWith("https://")) {
                    out += candidate(value, inferred, path.substringAfterLast('.'), meta ?: Meta(watermark = inherited), referer)
                }
            }
        }
    }

    private fun mergeMeta(obj: JSONObject, prior: Meta?, inherited: WatermarkStatus): Meta {
        fun int(vararg keys: String): Int? = keys.firstNotNullOfOrNull { k ->
            if (!obj.has(k) || obj.isNull(k)) null else obj.opt(k).toString().toDoubleOrNull()?.toInt()?.takeIf { it > 0 }
        } ?: prior?.let { when (keys.first()) { "width" -> it.width; "height" -> it.height; "bit_rate" -> it.bitrate; else -> null } }
        fun dbl(vararg keys: String): Double? = keys.firstNotNullOfOrNull { k -> obj.opt(k)?.toString()?.toDoubleOrNull()?.takeIf { it > 0 } } ?: prior?.fps
        fun str(vararg keys: String): String? = keys.firstNotNullOfOrNull { k -> obj.optString(k).takeIf { it.isNotBlank() && it != "null" } } ?: prior?.codec
        val wm = when {
            obj.has("has_watermark") && !obj.isNull("has_watermark") -> if (obj.optBoolean("has_watermark")) WatermarkStatus.PLATFORM_MARKED_WATERMARKED else WatermarkStatus.PLATFORM_MARKED_CLEAR
            obj.has("hasWatermark") && !obj.isNull("hasWatermark") -> if (obj.optBoolean("hasWatermark")) WatermarkStatus.PLATFORM_MARKED_WATERMARKED else WatermarkStatus.PLATFORM_MARKED_CLEAR
            obj.has("is_watermarked") && !obj.isNull("is_watermarked") -> if (obj.optBoolean("is_watermarked")) WatermarkStatus.PLATFORM_MARKED_WATERMARKED else WatermarkStatus.PLATFORM_MARKED_CLEAR
            obj.has("isWatermarked") && !obj.isNull("isWatermarked") -> if (obj.optBoolean("isWatermarked")) WatermarkStatus.PLATFORM_MARKED_WATERMARKED else WatermarkStatus.PLATFORM_MARKED_CLEAR
            prior != null -> prior.watermark
            else -> inherited
        }
        val audio = when {
            obj.has("has_audio") -> obj.optBoolean("has_audio")
            obj.has("hasAudio") -> obj.optBoolean("hasAudio")
            prior != null -> prior.audio
            else -> null
        }
        return Meta(int("width", "Width"), int("height", "Height"), int("bit_rate", "bitrate", "bitRate", "BitRate"), dbl("fps", "FPS"), str("codec", "Codec"), audio, wm)
    }

    private fun addUrls(
        node: Any?, kind: MediaKind, source: String, meta: Meta, referer: String?, out: MutableList<MediaCandidate>
    ) {
        val urls = linkedSetOf<String>()
        collectUrlStrings(node, urls, 0)
        urls.filter { it.startsWith("https://") }.forEach { out += candidate(it, kind, source, meta, referer) }
    }

    private fun collectUrlStrings(node: Any?, out: MutableSet<String>, depth: Int) {
        if (depth > 12 || node == null || node == JSONObject.NULL) return
        when (node) {
            is String -> if (node.startsWith("https://")) out += node
            is JSONArray -> for (i in 0 until node.length()) collectUrlStrings(node.opt(i), out, depth + 1)
            is JSONObject -> {
                val it = node.keys()
                while (it.hasNext()) {
                    val key = it.next()
                    if (key.equals("url", true) || key.equals("uri", true) || key.equals("url_list", true) || key.equals("urlList", true) || key.equals("UrlList", true)) {
                        collectUrlStrings(node.opt(key), out, depth + 1)
                    }
                }
            }
        }
    }

    private fun candidate(url: String, kind: MediaKind, field: String, meta: Meta, referer: String?) = MediaCandidate(
        url = url, kind = kind, sourceField = field,
        width = meta.width, height = meta.height, bitrateKbps = meta.bitrate?.let { if (it > 100_000) it / 1000 else it },
        fps = meta.fps, codec = meta.codec, hasAudio = meta.audio, watermark = meta.watermark, referer = referer
    )
}
