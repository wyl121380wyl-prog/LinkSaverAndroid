package com.linksaver.app.domain

import java.net.URI
import java.util.Locale

/** Supported platform identities. Dedicated parsers are currently implemented only for Douyin. */
enum class Platform(val label: String, val domains: Set<String>) {
    DOUYIN("抖音", setOf("douyin.com", "iesdouyin.com", "v.douyin.com", "iesdouyin.com", "snssdk.com")),
    XIAOHONGSHU("小红书", setOf("xiaohongshu.com", "xhslink.com", "xhslink.cn")),
    BILIBILI("哔哩哔哩", setOf("bilibili.com", "b23.tv", "bili2233.cn")),
    WEIBO("微博", setOf("weibo.com", "weibo.cn", "weibo.com.cn", "t.cn")),
    KUAISHOU("快手", setOf("kuaishou.com", "kuaishou.cn", "gifshow.com", "chenzhongtech.com"));

    fun matches(host: String): Boolean {
        val h = host.lowercase(Locale.ROOT).trimEnd('.')
        return domains.any { d -> h == d || h.endsWith(".$d") }
    }
}

enum class MediaKind(val label: String, val mime: String, val extension: String) {
    VIDEO("视频", "video/mp4", ".mp4"),
    AUDIO("音频", "audio/mpeg", ".mp3"),
    IMAGE("图片", "image/jpeg", ".jpg"),
    UNKNOWN("媒体", "application/octet-stream", ".bin")
}

enum class LinkType { EMPTY, INVALID, DIRECT_MEDIA, PLATFORM_SHARE, UNSUPPORTED_WEB }

data class LinkAnalysis(
    val originalText: String,
    val url: String?,
    val platform: Platform?,
    val directKind: MediaKind,
    val type: LinkType,
    val message: String
)

object LinkAnalyzer {
    private val imageExt = setOf("jpg", "jpeg", "png", "webp", "gif", "avif", "bmp")
    private val videoExt = setOf("mp4", "m4v", "mov", "webm", "mkv")
    private val audioExt = setOf("mp3", "m4a", "aac", "ogg", "opus", "wav", "flac")

    fun extractUrl(text: String): String? {
        val match = Regex("(?:https?://|www\\.)[^\\s<>\\\"'“”‘’]+", RegexOption.IGNORE_CASE)
            .find(text)?.value ?: return null
        var candidate = match
        val cjkIndex = candidate.indexOfFirst { it in '\u3400'..'\u9fff' || it in '\uf900'..'\ufaff' }
        if (cjkIndex >= 0) candidate = candidate.substring(0, cjkIndex)
        candidate = candidate.trimEnd('.', ',', ';', '!', '?', ')', ']', '}', '，', '。', '！', '？', '）', '】', '；', '、')
        if (candidate.startsWith("www.", true)) candidate = "https://$candidate"
        return candidate.takeIf { it.isNotBlank() }
    }

    fun analyze(input: String): LinkAnalysis {
        val raw = input.trim()
        if (raw.isBlank()) return LinkAnalysis(raw, null, null, MediaKind.UNKNOWN, LinkType.EMPTY, "请粘贴媒体分享链接或直接媒体地址。")
        val candidate = extractUrl(raw) ?: raw
        val uri = runCatching { URI(candidate) }.getOrNull()
            ?: return invalid(raw, "链接格式不正确。")
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        val host = uri.host?.lowercase(Locale.ROOT)
        if (host.isNullOrBlank() || scheme !in setOf("http", "https") || uri.userInfo != null) {
            return invalid(raw, "请输入有效的 HTTP/HTTPS 链接。")
        }
        val platform = Platform.entries.firstOrNull { it.matches(host) }
        val ext = uri.path?.substringAfterLast('.', "")?.lowercase(Locale.ROOT).orEmpty()
        val kind = when (ext) {
            in imageExt -> MediaKind.IMAGE
            in videoExt -> MediaKind.VIDEO
            in audioExt -> MediaKind.AUDIO
            else -> MediaKind.UNKNOWN
        }
        if (scheme != "https") return LinkAnalysis(raw, uri.toASCIIString(), platform, kind, LinkType.INVALID, "为保护下载安全，首版只接受 HTTPS 链接。")
        if (kind != MediaKind.UNKNOWN) return LinkAnalysis(raw, uri.toASCIIString(), platform, kind, LinkType.DIRECT_MEDIA, "检测到媒体直链，可以下载。")
        return if (platform != null) {
            LinkAnalysis(raw, uri.toASCIIString(), platform, MediaKind.UNKNOWN, LinkType.PLATFORM_SHARE, "已识别${platform.label}分享链接，准备解析公开页面。")
        } else {
            LinkAnalysis(raw, uri.toASCIIString(), null, MediaKind.UNKNOWN, LinkType.UNSUPPORTED_WEB, "这是网页链接，暂未识别为支持的平台分享链接或媒体直链。")
        }
    }

    private fun invalid(raw: String, message: String) =
        LinkAnalysis(raw, null, null, MediaKind.UNKNOWN, LinkType.INVALID, message)
}
