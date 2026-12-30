package com.linksaver.app.parser

import com.linksaver.app.domain.CandidateRanking
import com.linksaver.app.domain.MediaCandidate
import com.linksaver.app.domain.MediaKind
import com.linksaver.app.domain.Platform
import com.linksaver.app.domain.WatermarkStatus
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URI
import java.util.Locale

/**
 * Reads only the response body returned by HelloTik's own user-triggered /api/parse
 * request. It does not create or sign the request and does not bypass site controls.
 */
object HelloTikResultExtractor {
    private data class Meta(
        val width: Int? = null,
        val height: Int? = null,
        val bitrateKbps: Int? = null,
        val fps: Double? = null,
        val codec: String? = null,
        val hasAudio: Boolean? = null
    )

    fun extract(payload: String, referer: String = "https://www.hellotik.app/", platform: Platform? = null): List<MediaCandidate> {
        val root = runCatching { JSONTokener(payload).nextValue() }.getOrNull() ?: return emptyList()
        val output = linkedMapOf<String, MediaCandidate>()
        walk(root, "root", Meta(), referer, platform, output, 0)
        return CandidateRanking.rank(output.values.toList())
    }

    private fun walk(
        node: Any?,
        path: String,
        inherited: Meta,
        referer: String,
        platform: Platform?,
        output: MutableMap<String, MediaCandidate>,
        depth: Int
    ) {
        if (depth > 42 || node == null || node == JSONObject.NULL) return
        when (node) {
            is JSONObject -> {
                val local = mergeMeta(node, inherited)
                val keys = node.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    walk(node.opt(key), "$path.$key", local, referer, platform, output, depth + 1)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    walk(node.opt(i), "$path[$i]", inherited, referer, platform, output, depth + 1)
                }
            }
            is String -> {
                val raw = node.trim()
                if (raw.startsWith("{") || raw.startsWith("[")) {
                    val nested = runCatching { JSONTokener(raw).nextValue() }.getOrNull()
                    if (nested is JSONObject || nested is JSONArray) {
                        walk(nested, path, inherited, referer, platform, output, depth + 1)
                        return
                    }
                }
                if (!raw.startsWith("https://", ignoreCase = true)) return
                val kind = inferKind(path, raw, platform) ?: return
                if (kind == MediaKind.VIDEO && isSegmentedStream(raw)) return
                val candidate = MediaCandidate(
                    url = raw,
                    kind = kind,
                    sourceField = "hellotik:$path",
                    width = inherited.width,
                    height = inherited.height,
                    bitrateKbps = inherited.bitrateKbps,
                    fps = inherited.fps,
                    codec = inherited.codec,
                    hasAudio = inherited.hasAudio,
                    watermark = WatermarkStatus.UNKNOWN,
                    referer = referer
                )
                output.putIfAbsent("${kind.name}|$raw", candidate)
            }
        }
    }

    private fun inferKind(path: String, rawUrl: String, platform: Platform?): MediaKind? {
        val p = path.lowercase(Locale.ROOT)
        val uri = runCatching { URI(rawUrl) }.getOrNull()
        val ext = uri?.path?.substringAfterLast('.', "")?.lowercase(Locale.ROOT).orEmpty()
        val imageMarkers = when (platform) {
            Platform.XIAOHONGSHU -> listOf("image", "images", "imageinfo", "image_list", "imagelist", "imageurl", "image_url", "pic", "pics", "url_default", "urldefault", "url_ori", "urlori", "origin_url", "originurl", "livephoto", "live_photo")
            Platform.KUAISHOU -> listOf("cover", "poster", "thumbnail", "thumb", "image", "img", "photo_cover", "photocover", "coverurl", "cover_url", "headurl", "head_url")
            Platform.WEIBO -> listOf("pic", "image", "pic_infos", "photo", "thumbnail")
            Platform.BILIBILI -> listOf("pic", "image", "images", "draw")
            else -> listOf("pic", "image", "cover", "poster", "photo", "thumbnail")
        }
        val videoMarkers = when (platform) {
            Platform.XIAOHONGSHU -> listOf("video", "videoinfo", "video_info", "playurl", "play_url", "stream", "master_url", "masterurl", "livevideo")
            Platform.KUAISHOU -> listOf("video", "videourl", "video_url", "playurl", "play_url", "mainmv", "main_mv", "manifest", "adaptation", "h264", "hevc")
            Platform.WEIBO -> listOf("video", "media_info", "stream_url", "stream_url_hd", "mp4_hd_url", "playurl")
            Platform.BILIBILI -> listOf("video", "durl", "dash", "baseurl", "base_url")
            else -> listOf("video", "videos", "play_addr", "playurl", "video_fullinfo")
        }
        return when {
            imageMarkers.any { p.contains(it) } -> MediaKind.IMAGE
            videoMarkers.any { p.contains(it) } -> MediaKind.VIDEO
            ext in setOf("jpg", "jpeg", "png", "webp", "gif", "avif", "bmp") -> MediaKind.IMAGE
            ext in setOf("mp3", "m4a", "aac", "ogg", "opus", "wav", "flac") -> MediaKind.AUDIO
            ext in setOf("mp4", "m4v", "mov", "webm") -> MediaKind.VIDEO
            else -> null
        }
    }
    private fun isSegmentedStream(raw: String): Boolean {
        val uri = runCatching { URI(raw) }.getOrNull() ?: return true
        val path = uri.path.orEmpty().lowercase(Locale.ROOT)
        val query = uri.rawQuery.orEmpty().lowercase(Locale.ROOT)
        return path.endsWith(".m3u8") || path.endsWith(".mpd") ||
            path.endsWith(".m4s") || path.endsWith(".ts") ||
            path.contains("/dash/") ||
            query.contains("mime_type=application/vnd.apple.mpegurl")
    }

    private fun mergeMeta(obj: JSONObject, inherited: Meta): Meta {
        fun int(keys: List<String>, fallback: Int?): Int? =
            keys.firstNotNullOfOrNull { key ->
                if (!obj.has(key) || obj.isNull(key)) null
                else obj.opt(key).toString().toDoubleOrNull()?.toInt()?.takeIf { it > 0 }
            } ?: fallback

        fun longRate(keys: List<String>): Int? =
            keys.firstNotNullOfOrNull { key ->
                if (!obj.has(key) || obj.isNull(key)) null
                else obj.opt(key).toString().toDoubleOrNull()?.toLong()?.takeIf { it > 0L }
                    ?.let { if (it > 100_000L) (it / 1000L).toInt() else it.toInt() }
            } ?: inherited.bitrateKbps

        fun string(keys: List<String>, fallback: String?): String? =
            keys.firstNotNullOfOrNull { key ->
                obj.optString(key).takeIf { it.isNotBlank() && it != "null" }
            } ?: fallback

        val audio = listOf("has_audio", "hasAudio", "audio")
            .firstNotNullOfOrNull { key ->
                if (obj.has(key) && !obj.isNull(key) &&
                    (obj.opt(key) is Boolean || obj.opt(key).toString() in setOf("0", "1", "true", "false"))
                ) obj.optBoolean(key) else null
            } ?: inherited.hasAudio

        return Meta(
            width = int(listOf("width", "video_width", "w"), inherited.width),
            height = int(listOf("height", "video_height", "h"), inherited.height),
            bitrateKbps = longRate(listOf("bitrate", "bit_rate", "bitRate", "br")),
            fps = obj.opt("fps")?.toString()?.toDoubleOrNull()?.takeIf { it > 0 } ?: inherited.fps,
            codec = string(listOf("codec", "codec_type"), inherited.codec),
            hasAudio = audio
        )
    }
}
