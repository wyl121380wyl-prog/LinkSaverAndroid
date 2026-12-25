package com.linksaver.app.domain

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URI
import java.util.Locale

/**
 * Extracts Douyin's normal progressive playback sources from public page data.
 *
 * We intentionally read video.bit_rate[].play_addr (and the top-level video.play_addr
 * fallback). We do not rewrite /playwm/ URLs, strip overlays, or treat download_addr
 * as an unwatermarked source.
 */
object DouyinMediaExtractor {
    fun fromPayload(payload: String, referer: String? = null): List<MediaCandidate> {
        val root = runCatching { JSONTokener(payload).nextValue() }.getOrNull() ?: return emptyList()
        val details = mutableListOf<JSONObject>()
        collectDetails(root, details, 0)

        val output = mutableListOf<MediaCandidate>()
        details.distinctBy { it.toString() }.forEach { detail ->
            val video = detail.optJSONObject("video") ?: return@forEach
            val inheritedWatermark = watermarkOf(detail) ?: watermarkOf(video) ?: WatermarkStatus.UNKNOWN
            val width = video.optPositiveInt("width")
            val height = video.optPositiveInt("height")
            val audio = video.optNullableBoolean("has_audio") ?: video.optNullableBoolean("hasAudio")
            val codec = video.optNonBlankString("codec") ?: video.optNonBlankString("codec_type")

            // API response: video.bit_rate[] -> play_addr.url_list.
            val bitRates = video.optJSONArray("bit_rate")
                ?: video.optJSONArray("bitRate")
            if (bitRates != null) {
                for (i in 0 until bitRates.length()) {
                    val rate = bitRates.optJSONObject(i) ?: continue
                    val bitrate = rate.optPositiveLong("bit_rate")
                        ?: rate.optPositiveLong("bitRate")
                    val rateWidth = rate.optPositiveInt("width") ?: width
                    val rateHeight = rate.optPositiveInt("height") ?: height
                    val rateAudio = rate.optNullableBoolean("has_audio")
                        ?: rate.optNullableBoolean("hasAudio")
                        ?: audio
                    val rateCodec = rate.optNonBlankString("codec")
                        ?: rate.optNonBlankString("codec_type")
                        ?: codec
                    val rateWatermark = watermarkOf(rate) ?: inheritedWatermark
                    val playAddr = rate.optJSONObject("play_addr")
                        ?: rate.optJSONObject("playAddr")
                    addAddress(
                        urls = collectAddressUrls(playAddr) + collectDirectUrls(rate.opt("playApi") ?: rate.opt("play_api")),
                        source = "douyin.bit_rate.play_addr",
                        bitrate = bitrate,
                        width = rateWidth,
                        height = rateHeight,
                        codec = rateCodec,
                        audio = rateAudio,
                        watermark = rateWatermark,
                        referer = referer,
                        output = output
                    )
                }
            }

            // Base playback source is a fallback if the page does not expose variants.
            val baseAddress = video.optJSONObject("play_addr") ?: video.optJSONObject("playAddr")
            addAddress(
                urls = collectAddressUrls(baseAddress)
                    + collectDirectUrls(video.opt("playApi") ?: video.opt("play_api")),
                source = "douyin.video.play_addr",
                bitrate = video.optPositiveLong("bit_rate") ?: video.optPositiveLong("bitRate"),
                width = width,
                height = height,
                codec = codec,
                audio = audio,
                watermark = inheritedWatermark,
                referer = referer,
                output = output
            )
        }

        return CandidateRanking.rank(output.distinctBy { it.url })
    }

    private fun collectDetails(value: Any?, output: MutableList<JSONObject>, depth: Int) {
        if (depth > 40 || value == null || value == JSONObject.NULL) return
        when (value) {
            is JSONObject -> {
                value.optJSONObject("aweme_detail")?.let(output::add)
                value.optJSONObject("videoDetail")?.let(output::add)
                val keys = value.keys()
                while (keys.hasNext()) collectDetails(value.opt(keys.next()), output, depth + 1)
            }
            is JSONArray -> for (i in 0 until value.length()) collectDetails(value.opt(i), output, depth + 1)
        }
    }

    private fun collectAddressUrls(address: JSONObject?): List<String> {
        if (address == null) return emptyList()
        val result = linkedSetOf<String>()
        listOf("url_list", "urlList", "UrlList").forEach { key ->
            collectDirectUrls(address.opt(key)).forEach(result::add)
        }
        address.optString("url").takeIf { it.isNotBlank() && it != "null" }?.let(result::add)
        address.optString("uri").takeIf { it.isNotBlank() && it != "null" }?.let(result::add)
        return result.filter(::isProgressiveHttpsVideo)
    }

    private fun collectDirectUrls(value: Any?): List<String> {
        val result = linkedSetOf<String>()
        fun visit(node: Any?, depth: Int) {
            if (depth > 8 || node == null || node == JSONObject.NULL) return
            when (node) {
                is String -> if (node.startsWith("https://", true) && isProgressiveHttpsVideo(node)) result += node
                is JSONArray -> for (i in 0 until node.length()) visit(node.opt(i), depth + 1)
                is JSONObject -> {
                    listOf("url_list", "urlList", "UrlList", "url", "uri").forEach { key ->
                        if (node.has(key)) visit(node.opt(key), depth + 1)
                    }
                }
            }
        }
        visit(value, 0)
        return result.toList()
    }

    private fun isProgressiveHttpsVideo(raw: String): Boolean {
        val uri = runCatching { URI(raw) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", true) || uri.host.isNullOrBlank()) return false
        val path = uri.path.orEmpty().lowercase(Locale.ROOT)
        val query = uri.rawQuery.orEmpty().lowercase(Locale.ROOT)
        if (path.endsWith(".m3u8") || path.endsWith(".mpd") || path.endsWith(".m4s") || path.endsWith(".ts")) return false
        if (path.contains("/dash/") || query.contains("mime_type=application/vnd.apple.mpegurl")) return false
        return true
    }

    private fun addAddress(
        urls: List<String>,
        source: String,
        bitrate: Long?,
        width: Int?,
        height: Int?,
        codec: String?,
        audio: Boolean?,
        watermark: WatermarkStatus,
        referer: String?,
        output: MutableList<MediaCandidate>
    ) {
        val kbps = bitrate?.let { if (it > 100_000) (it / 1000).toInt() else it.toInt() }
        urls.distinct().forEach { url ->
            output += MediaCandidate(
                url = url,
                kind = MediaKind.VIDEO,
                sourceField = source,
                width = width,
                height = height,
                bitrateKbps = kbps,
                codec = codec,
                hasAudio = audio,
                watermark = watermark,
                referer = referer
            )
        }
    }

    private fun watermarkOf(obj: JSONObject): WatermarkStatus? = when {
        obj.has("has_watermark") && !obj.isNull("has_watermark") ->
            if (obj.optBoolean("has_watermark")) WatermarkStatus.PLATFORM_MARKED_WATERMARKED else WatermarkStatus.PLATFORM_MARKED_CLEAR
        obj.has("hasWatermark") && !obj.isNull("hasWatermark") ->
            if (obj.optBoolean("hasWatermark")) WatermarkStatus.PLATFORM_MARKED_WATERMARKED else WatermarkStatus.PLATFORM_MARKED_CLEAR
        obj.has("is_watermarked") && !obj.isNull("is_watermarked") ->
            if (obj.optBoolean("is_watermarked")) WatermarkStatus.PLATFORM_MARKED_WATERMARKED else WatermarkStatus.PLATFORM_MARKED_CLEAR
        obj.has("isWatermarked") && !obj.isNull("isWatermarked") ->
            if (obj.optBoolean("isWatermarked")) WatermarkStatus.PLATFORM_MARKED_WATERMARKED else WatermarkStatus.PLATFORM_MARKED_CLEAR
        else -> null
    }

    private fun JSONObject.optPositiveInt(key: String): Int? =
        if (!has(key) || isNull(key)) null else opt(key).toString().toDoubleOrNull()?.toInt()?.takeIf { it > 0 }

    private fun JSONObject.optPositiveLong(key: String): Long? =
        if (!has(key) || isNull(key)) null else opt(key).toString().toDoubleOrNull()?.toLong()?.takeIf { it > 0L }

    private fun JSONObject.optNullableBoolean(key: String): Boolean? =
        if (!has(key) || isNull(key)) null else optBoolean(key)

    private fun JSONObject.optNonBlankString(key: String): String? =
        optString(key).takeIf { it.isNotBlank() && it != "null" }
}
