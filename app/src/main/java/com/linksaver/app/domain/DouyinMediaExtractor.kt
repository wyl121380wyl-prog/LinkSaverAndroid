package com.linksaver.app.domain

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Extracts Douyin's normal progressive playback sources from public page data.
 *
 * We intentionally read video.bit_rate[].play_addr (and the top-level video.play_addr
 * fallback). We do not rewrite /playwm/ URLs, strip overlays, or treat download_addr
 * as an unwatermarked source.
 */
object DouyinMediaExtractor {
    /**
     * Public, non-sensitive work metadata used by the result card. This is display
     * information only; it is not used to invent media URLs or claim watermark status.
     */
    fun metadataFromPayload(payload: String): JSONObject? {
        val root = runCatching { JSONTokener(payload).nextValue() }.getOrNull() ?: return null
        val details = mutableListOf<JSONObject>()
        collectDetails(root, details, 0)
        val detail = details.firstOrNull() ?: return null
        val video = detail.optJSONObject("video")
        val author = detail.optJSONObject("author")
            ?: detail.optJSONObject("authorInfo")
            ?: detail.optJSONObject("author_info")
        val cover = video?.optJSONObject("origin_cover")
            ?: video?.optJSONObject("cover")
            ?: video?.optJSONObject("dynamic_cover")
        val firstImage = imageEntries(detail).firstOrNull()
        val coverUrl = firstRawUrl(cover?.opt("url_list") ?: cover?.opt("urlList") ?: cover)
            ?: firstImage?.let { image ->
                // The result-card cover must use a display image, not a download-only URL.
                firstRawUrl(
                    image.opt("url_list") ?: image.opt("urlList")
                        ?: image.opt("display_image") ?: image.opt("displayImage")
                        ?: image.opt("origin_image") ?: image.opt("originImage")
                        ?: image.opt("large_image") ?: image.opt("largeImage") ?: image
                ) ?: firstRawUrl(image.opt("download_url_list") ?: image.opt("downloadUrlList"))
            }
        val duration = video?.optPositiveLong("duration")
        return JSONObject().apply {
            put("title", detail.optString("desc").takeIf { it.isNotBlank() } ?: JSONObject.NULL)
            put("author", author?.optString("nickname")?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
            put("durationMs", duration ?: JSONObject.NULL)
            put("coverUrl", coverUrl ?: JSONObject.NULL)
        }
    }

    private fun firstRawUrl(value: Any?): String? {
        fun find(node: Any?, depth: Int): String? {
            if (depth > 8 || node == null || node == JSONObject.NULL) return null
            return when (node) {
                is String -> node.takeIf { it.startsWith("https://", true) }
                is JSONArray -> (0 until node.length()).firstNotNullOfOrNull { find(node.opt(it), depth + 1) }
                is JSONObject -> {
                    listOf("url_list", "urlList", "UrlList", "url", "uri").firstNotNullOfOrNull { key ->
                        if (node.has(key)) find(node.opt(key), depth + 1) else null
                    }
                }
                else -> null
            }
        }
        return find(value, 0)
    }

    fun isPhotoWork(payload: String): Boolean {
        val root = runCatching { JSONTokener(payload).nextValue() }.getOrNull() ?: return false
        val details = mutableListOf<JSONObject>()
        collectDetails(root, details, 0)
        return details.any { detail ->
            hasImageEntries(detail) || detail.optInt("aweme_type", -1) in setOf(2, 68, 150)
        }
    }

    fun fromPayload(payload: String, referer: String? = null): List<MediaCandidate> {
        val root = runCatching { JSONTokener(payload).nextValue() }.getOrNull() ?: return emptyList()
        val details = mutableListOf<JSONObject>()
        collectDetails(root, details, 0)

        val output = mutableListOf<MediaCandidate>()
        details.distinctBy { it.toString() }.forEach { detail ->
            val video = detail.optJSONObject("video")
            val inheritedWatermark = watermarkOf(detail)
                ?: video?.let(::watermarkOf)
                ?: WatermarkStatus.UNKNOWN

            // Photo-mode / image-note works do not necessarily contain a "video" object.
            // Use only image URLs explicitly exposed in the public image list; never
            // substitute the cover thumbnail for the actual image collection.
            imageEntries(detail).forEachIndexed { index, image ->
                // url_list / origin_image are the public display/original image sources.
                // download_url_list is a separate convenience endpoint and may carry
                // the creator/platform watermark, so it must never outrank those sources.
                val originUrls = listOf(
                    image.opt("origin_image"), image.opt("originImage"),
                    image.opt("large_image"), image.opt("largeImage")
                ).flatMap(::collectDirectImageUrls)
                val urlListUrls = listOf(
                    image.opt("url_list"), image.opt("urlList"), image.opt("UrlList")
                ).flatMap(::collectDirectImageUrls)
                val displayUrls = listOf(
                    image.opt("display_image"), image.opt("displayImage"),
                    image.opt("image_url"), image.opt("imageUrl"), image
                ).flatMap(::collectDirectImageUrls)
                val publicImageUrls = (originUrls + urlListUrls + displayUrls)
                    .distinct()
                    .sortedBy { imageUrlWatermarkRank(it) }
                val downloadUrls = collectDirectImageUrls(
                    image.opt("download_url_list") ?: image.opt("downloadUrlList")
                )
                // Do not keep download_url_list as a mirror when an original/display
                // URL exists: a later CDN failover could silently switch to a watermarked file.
                val imageUrls = (if (publicImageUrls.isNotEmpty()) publicImageUrls else downloadUrls).distinct()
                val imageUrl = imageUrls.firstOrNull()
                if (imageUrl != null) {
                    val sourceField = when {
                        originUrls.contains(imageUrl) -> "douyin.images[$index].origin_image"
                        urlListUrls.contains(imageUrl) -> "douyin.images[$index].url_list"
                        displayUrls.contains(imageUrl) -> "douyin.images[$index].display_image"
                        else -> "douyin.images[$index].download_url_list"
                    }
                    val watermark = watermarkOf(image)
                        ?: watermarkOfUrl(imageUrl)
                        ?: if (downloadUrls.contains(imageUrl) && publicImageUrls.isEmpty()) {
                            WatermarkStatus.PLATFORM_MARKED_WATERMARKED
                        } else {
                            inheritedWatermark
                        }
                    output += MediaCandidate(
                        url = imageUrl,
                        kind = MediaKind.IMAGE,
                        sourceField = sourceField,
                        width = image.optPositiveInt("width"),
                        height = image.optPositiveInt("height"),
                        watermark = watermark,
                        referer = referer,
                        fallbackUrls = imageUrls.drop(1).take(8)
                    )
                }

                // Douyin photo posts can carry a short Live Photo clip inside each image.
                // It is separate from detail.video and from the work's soundtrack.
                addImageLivePhotoCandidates(
                    image = image,
                    imageIndex = index,
                    inheritedWatermark = watermarkOf(image) ?: inheritedWatermark,
                    referer = referer,
                    output = output
                )
            }

            // Image-only works are valid parse results; continue only when a top-level video node exists.
            if (video == null) return@forEach

            // A work may expose its original soundtrack separately from the video stream.
            // This is a source-provided audio track; it is not an FFmpeg extraction of speech
            // or a claim that it contains every sound mixed into the video.
            val music = detail.optJSONObject("music")
            val musicPlayUrl = music?.opt("play_url") ?: music?.opt("playUrl")
            addAddress(
                urls = collectDirectUrls(musicPlayUrl),
                source = "douyin.music.play_url",
                bitrate = null,
                width = null,
                height = null,
                codec = null,
                audio = true,
                watermark = WatermarkStatus.UNKNOWN,
                referer = referer,
                kind = MediaKind.AUDIO,
                output = output
            )
            val width = video.optPositiveInt("width")
            val height = video.optPositiveInt("height")
            val audio = video.optNullableBoolean("has_audio") ?: video.optNullableBoolean("hasAudio")
            val codec = video.optNonBlankString("codec") ?: video.optNonBlankString("codec_type")

            // API response: video.bit_rate[] -> play_addr.url_list.
            val bitRates = video.optJSONArray("bit_rate")
                ?: video.optJSONArray("bitRate")
                ?: video.optJSONArray("bitRateList")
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
                    // Douyin and page bridges expose the same playback variant under
                    // several field names. Some SSR payloads use playAddr: [{src: URL}],
                    // while API payloads commonly use play_addr: {url_list: [...]}.
                    val playbackFields = listOf(
                        "play_addr" to rate.opt("play_addr"),
                        "playAddr" to rate.opt("playAddr"),
                        "play_addr_h264" to rate.opt("play_addr_h264"),
                        "play_addr_bytevc1" to rate.opt("play_addr_bytevc1"),
                        "play_addr_lowbr" to rate.opt("play_addr_lowbr"),
                        "play_addr_265" to rate.opt("play_addr_265"),
                        "play_addr_264" to rate.opt("play_addr_264"),
                        "playApi" to rate.opt("playApi"),
                        "play_api" to rate.opt("play_api")
                    )
                    playbackFields.forEach { (field, value) ->
                        val urls = collectDirectUrls(value)
                        if (urls.isNotEmpty()) {
                            addAddress(
                                urls = urls,
                                source = "douyin.bit_rate.$field",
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
                }
            }

            // Base playback fields are a fallback if the page does not expose variants.
            val basePlaybackFields = listOf(
                "play_addr" to video.opt("play_addr"),
                "playAddr" to video.opt("playAddr"),
                "play_addr_h264" to video.opt("play_addr_h264"),
                "play_addr_bytevc1" to video.opt("play_addr_bytevc1"),
                "play_addr_lowbr" to video.opt("play_addr_lowbr"),
                "play_addr_265" to video.opt("play_addr_265"),
                "play_addr_264" to video.opt("play_addr_264"),
                "playApi" to video.opt("playApi"),
                "play_api" to video.opt("play_api")
            )
            basePlaybackFields.forEach { (field, value) ->
                val urls = collectDirectUrls(value)
                if (urls.isNotEmpty()) {
                    addAddress(
                        urls = urls,
                        source = "douyin.video.$field",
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
            }
        }

        return CandidateRanking.rank(output.distinctBy { it.url })
    }

    private fun addImageLivePhotoCandidates(
        image: JSONObject,
        imageIndex: Int,
        inheritedWatermark: WatermarkStatus,
        referer: String?,
        output: MutableList<MediaCandidate>
    ) {
        // Different Douyin clients/page bridges expose the same Live Photo clip under
        // different names. Some fields hold a complete video object; others hold the
        // play-address object itself. Normalize these public shapes before extraction.
        val liveSources = mutableListOf<Pair<String, JSONObject>>()
        listOf(
            "video", "video_play_addr", "videoPlayAddr",
            "live_photo", "livePhoto", "live_photo_info", "livePhotoInfo",
            "video_info", "videoInfo",\n            "live_photo_video", "livePhotoVideo", "motion_photo", "motionPhoto",\n            "live_video", "liveVideo", "animated_image", "animatedImage"
        ).forEach { key ->
            val value = image.opt(key)
            val normalized = when (value) {
                is JSONObject -> value.optJSONObject("video") ?: value.optJSONObject("live_video")
                    ?: value.optJSONObject("liveVideo")
                    ?: value.optJSONObject("video_info")
                    ?: value.optJSONObject("videoInfo")
                    ?: value.optJSONObject("live_photo_video")
                    ?: value.optJSONObject("livePhotoVideo")
                    ?: value
                is JSONArray -> JSONObject().put("playAddr", value)
                is String -> JSONObject().put("playApi", value)
                else -> null
            }
            if (normalized != null) liveSources += key to normalized
        }

        liveSources.distinctBy { it.second.toString() }.forEach { (sourceName, liveVideo) ->
            val width = liveVideo.optPositiveInt("width")
            val height = liveVideo.optPositiveInt("height")
            val codec = liveVideo.optNonBlankString("codec") ?: liveVideo.optNonBlankString("codec_type")
            val hasAudio = liveVideo.optNullableBoolean("has_audio") ?: liveVideo.optNullableBoolean("hasAudio")
            val bitRates = liveVideo.optJSONArray("bit_rate")
                ?: liveVideo.optJSONArray("bitRate")
                ?: liveVideo.optJSONArray("bitRateList")

            val directAddressObject = liveVideo.takeIf {
                !it.has("cover") && !it.has("origin_cover") && !it.has("dynamic_cover") &&
                    !it.has("video") && !it.has("bit_rate") && !it.has("bitRate") &&
                    !it.has("bitRateList")
            }
            val rootFields = listOf(
                "playAddr" to liveVideo.opt("playAddr"),
                "play_addr" to liveVideo.opt("play_addr"),
                "play_addr_h264" to liveVideo.opt("play_addr_h264"),
                "play_addr_bytevc1" to liveVideo.opt("play_addr_bytevc1"),
                "play_addr_lowbr" to liveVideo.opt("play_addr_lowbr"),
                "playApi" to liveVideo.opt("playApi"),
                "play_api" to liveVideo.opt("play_api"),
                "direct" to directAddressObject
            )
            rootFields.forEach { (field, value) ->
                val urls = collectDirectUrls(value)
                if (urls.isNotEmpty()) {
                    addAddress(
                        urls = urls,
                        source = "douyin.images[$imageIndex].$sourceName.$field",
                        bitrate = liveVideo.optPositiveLong("bit_rate") ?: liveVideo.optPositiveLong("bitRate"),
                        width = width,
                        height = height,
                        codec = codec,
                        audio = hasAudio,
                        watermark = watermarkOf(liveVideo) ?: inheritedWatermark,
                        referer = referer,
                        kind = MediaKind.VIDEO,
                        output = output
                    )
                }
            }

            if (bitRates != null) {
                for (rateIndex in 0 until bitRates.length()) {
                    val rate = bitRates.optJSONObject(rateIndex) ?: continue
                    val fields = listOf(
                        "play_addr" to rate.opt("play_addr"),
                        "playAddr" to rate.opt("playAddr"),
                        "play_addr_h264" to rate.opt("play_addr_h264"),
                        "play_addr_bytevc1" to rate.opt("play_addr_bytevc1"),
                        "play_addr_lowbr" to rate.opt("play_addr_lowbr"),
                        "playApi" to rate.opt("playApi"),
                        "play_api" to rate.opt("play_api"),
                        "direct" to rate
                    )
                    fields.forEach { (field, value) ->
                        val urls = collectDirectUrls(value)
                        if (urls.isNotEmpty()) {
                            addAddress(
                                urls = urls,
                                source = "douyin.images[$imageIndex].$sourceName.bit_rate[$rateIndex].$field",
                                bitrate = rate.optPositiveLong("bit_rate") ?: rate.optPositiveLong("bitRate"),
                                width = rate.optPositiveInt("width") ?: width,
                                height = rate.optPositiveInt("height") ?: height,
                                codec = rate.optNonBlankString("codec") ?: codec,
                                audio = rate.optNullableBoolean("has_audio") ?: hasAudio,
                                watermark = watermarkOf(rate) ?: watermarkOf(liveVideo) ?: inheritedWatermark,
                                referer = referer,
                                kind = MediaKind.VIDEO,
                                output = output
                            )
                        }
                    }
                }
            }

            // Some app responses provide only a video identifier rather than a URL.
            val playAddress = liveVideo.optJSONObject("play_addr")
            val playAddrArray = liveVideo.optJSONArray("playAddr")
            val videoId = sequenceOf(
                playAddress?.optString("uri").orEmpty(),
                playAddrArray?.optJSONObject(0)?.optString("uri").orEmpty(),
                liveVideo.optString("video_id").orEmpty(),
                liveVideo.optString("videoId").orEmpty(),
                liveVideo.optString("uri").orEmpty()
            ).firstOrNull { it.matches(Regex("[A-Za-z0-9_-]{8,128}")) }

            if (videoId != null) {
                val encodedId = URLEncoder.encode(videoId, StandardCharsets.UTF_8.name())
                // Prefer the standard/default stream first. The quality-specific public
                // play URLs are retained as fallbacks in case a particular ratio is absent.
                val playbackUrls = listOf("default", "1080p", "720p", "480p").map { ratio ->
                    "https://aweme.snssdk.com/aweme/v1/play/?video_id=$encodedId&ratio=$ratio&line=0"
                }
                addAddress(
                    urls = playbackUrls,
                    source = "douyin.images[$imageIndex].$sourceName.play_addr.uri",
                    bitrate = liveVideo.optPositiveLong("bit_rate") ?: liveVideo.optPositiveLong("bitRate"),
                    width = width,
                    height = height,
                    codec = codec,
                    audio = hasAudio,
                    watermark = watermarkOf(liveVideo) ?: inheritedWatermark,
                    referer = referer,
                    kind = MediaKind.VIDEO,
                    output = output
                )
            }
        }
    }

    private fun imageEntries(detail: JSONObject): List<JSONObject> {
        // Image-note payloads have shipped with several nesting layouts. Search only
        // known image collection keys, but allow those collections to sit below wrapper
        // objects such as image_post_info.image_data or image_info.extra.
        val collectionKeys = setOf(
            "images", "image_list", "imageList", "image_data", "imageData",
            "slides", "photo_list", "photoList", "image_list_v2", "imageListV2",
            "image_post_list", "imagePostList"
        )
        val output = linkedMapOf<String, JSONObject>()
        fun visit(node: Any?, depth: Int) {
            if (depth > 10 || node == null || node == JSONObject.NULL) return
            when (node) {
                is JSONObject -> {
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val child = node.opt(key)
                        if (key in collectionKeys && child is JSONArray) {
                            for (index in 0 until child.length()) {
                                val item = when (val value = child.opt(index)) {
                                    is JSONObject -> value
                                    is String -> JSONObject().put("url", value)
                                    else -> null
                                }
                                if (item != null) output.putIfAbsent(item.toString(), item)
                            }
                        }
                        if (child is JSONObject || child is JSONArray) visit(child, depth + 1)
                    }
                }
                is JSONArray -> for (index in 0 until node.length()) visit(node.opt(index), depth + 1)
            }
        }
        visit(detail, 0)

        if (output.isNotEmpty()) return output.values.toList()
        return listOfNotNull(
            detail.optJSONObject("images"),
            detail.optJSONObject("image_list"),
            detail.optJSONObject("imageList")
        )
    }

    private fun hasImageEntries(detail: JSONObject): Boolean =
        imageEntries(detail).isNotEmpty() ||
            (detail.optInt("aweme_type", -1) in setOf(2, 68, 150))

    private fun collectDirectImageUrls(value: Any?): List<String> {
        val result = linkedSetOf<String>()
        fun visit(node: Any?, depth: Int) {
            if (depth > 8 || node == null || node == JSONObject.NULL) return
            when (node) {
                is String -> {
                    val uri = runCatching { java.net.URI(node) }.getOrNull()
                    if (uri != null && uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()) {
                        result += node
                    }
                }
                is JSONArray -> for (i in 0 until node.length()) visit(node.opt(i), depth + 1)
                is JSONObject -> {
                    listOf(
                        "url_list", "urlList", "UrlList", "url", "uri", "src",
                        "display_image", "displayImage", "origin_image", "originImage",
                        "large_image", "largeImage", "image_url", "imageUrl",
                        "url_default", "urlDefault", "url_pre", "urlPre",\n                        "url_ori", "urlOri", "origin_url", "originUrl", "image_url_list", "imageUrlList"
                    ).forEach { key ->
                        if (node.has(key)) visit(node.opt(key), depth + 1)
                    }
                }
            }
        }
        visit(value, 0)
        return result.toList()
    }

    private fun collectDetails(value: Any?, output: MutableList<JSONObject>, depth: Int) {
        if (depth > 40 || value == null || value == JSONObject.NULL) return
        when (value) {
            is JSONObject -> {
                value.optJSONObject("aweme_detail")?.let(output::add)
                value.optJSONObject("videoDetail")?.let(output::add)
                // SSR share pages may expose videoInfoRes.item_list[0] directly,
                // without wrapping the work in "aweme_detail".
                val hasMediaNode = value.optJSONObject("video") != null ||
                    value.optJSONArray("images") != null ||
                    value.optJSONArray("image_list") != null ||
                    value.optJSONArray("imageList") != null ||
                    value.optJSONArray("image_data") != null ||
                    value.optJSONArray("imageData") != null ||
                    value.optJSONArray("slides") != null ||
                    value.optJSONArray("photo_list") != null ||
                    value.optJSONArray("photoList") != null ||
                    listOf("image_post_info", "imagePostInfo", "image_info", "imageInfo")
                        .mapNotNull(value::optJSONObject)
                        .any { container ->
                            listOf("images", "image_list", "imageList", "image_data", "imageData", "slides")
                                .any { container.optJSONArray(it) != null }
                        } ||
                    value.optInt("aweme_type", -1) in setOf(2, 68, 150)
                if (hasMediaNode && (value.has("aweme_id") || value.has("item_id") || value.has("desc"))) {
                    output.add(value)
                }
                val keys = value.keys()
                while (keys.hasNext()) collectDetails(value.opt(keys.next()), output, depth + 1)
            }
            is JSONArray -> for (i in 0 until value.length()) collectDetails(value.opt(i), output, depth + 1)
        }
    }


    private fun collectDirectUrls(value: Any?): List<String> {
        val result = linkedSetOf<String>()
        fun visit(node: Any?, depth: Int) {
            if (depth > 8 || node == null || node == JSONObject.NULL) return
            when (node) {
                is String -> if (node.startsWith("https://", true) && isProgressiveHttpsVideo(node)) result += node
                is JSONArray -> for (i in 0 until node.length()) visit(node.opt(i), depth + 1)
                is JSONObject -> {
                    listOf("url_list", "urlList", "UrlList", "url", "uri", "src", "source").forEach { key ->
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
        kind: MediaKind = MediaKind.VIDEO,
        output: MutableList<MediaCandidate>
    ) {
        val kbps = bitrate?.let { if (it > 100_000) (it / 1000).toInt() else it.toInt() }
        val distinctUrls = urls.distinct()
        val primaryUrl = distinctUrls.firstOrNull() ?: return
        // A failover URL is the same quality candidate, so only retain a watermark
        // label when every mirror carries compatible explicit evidence.
        val watermarkSignals = distinctUrls.map { watermarkOfUrl(it) ?: watermark }.distinct()
        val effectiveWatermark = watermarkSignals.singleOrNull() ?: WatermarkStatus.UNKNOWN
        output += MediaCandidate(
            url = primaryUrl,
            kind = kind,
            sourceField = source,
            width = width,
            height = height,
            bitrateKbps = kbps,
            codec = codec,
            hasAudio = audio,
            watermark = effectiveWatermark,
            referer = referer,
            fallbackUrls = distinctUrls.drop(1).take(8)
        )
    }

    /**
     * URL markers are useful negative evidence, not proof of a clean image.
     * Never infer "no watermark" from the absence of a marker.
     */
    private fun imageUrlWatermarkRank(raw: String): Int = when (watermarkOfUrl(raw)) {
        WatermarkStatus.PLATFORM_MARKED_CLEAR -> 0
        null, WatermarkStatus.UNKNOWN -> 1
        WatermarkStatus.PLATFORM_MARKED_WATERMARKED -> 2
    }

    private fun watermarkOfUrl(raw: String): WatermarkStatus? {
        val lower = raw.lowercase(Locale.ROOT)
        return when {
            listOf("playwm", "tplv-dy-water", "dy-water", "owner_watermark", "watermark_image", "watermark=1")
                .any(lower::contains) -> WatermarkStatus.PLATFORM_MARKED_WATERMARKED
            lower.contains("watermark=0") -> WatermarkStatus.PLATFORM_MARKED_CLEAR
            else -> null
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
