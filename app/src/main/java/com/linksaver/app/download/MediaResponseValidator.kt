package com.linksaver.app.download

import com.linksaver.app.domain.MediaKind
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Rejects successful HTTP responses that are not actually the media type requested.
 * CDN status codes alone are not enough: some endpoints return JSON/HTML error bodies
 * with HTTP 200, or a different stream type under a playback URL.
 */
internal object MediaResponseValidator {
    /**
     * Accept HTTP 206 only when the server has actually returned the entire object
     * from byte zero. A partial range must not be saved as a complete media file.
     */
    internal fun completeContentRangeLength(contentRange: String?, contentLength: Long): Long? {
        val match = Regex("""(?i)^bytes\s+0-(\d+)/(\d+)$""")
            .matchEntire(contentRange.orEmpty().trim()) ?: return null
        val end = match.groupValues[1].toLongOrNull() ?: return null
        val total = match.groupValues[2].toLongOrNull() ?: return null
        if (total <= 0L || end + 1L != total) return null
        if (contentLength >= 0L && contentLength != total) return null
        return total
    }

    /** Prefer the actual byte signature over an extension guessed from a signed URL. */
    internal fun sniffMime(prefix: ByteArray): String? {
        if (prefix.size >= 3 && prefix[0] == 0xFF.toByte() &&
            prefix[1] == 0xD8.toByte() && prefix[2] == 0xFF.toByte()
        ) return "image/jpeg"
        if (prefix.size >= 8 && prefix.copyOfRange(0, 8).contentEquals(
                byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
            )
        ) return "image/png"
        val ascii = String(prefix, StandardCharsets.US_ASCII)
        if (ascii.startsWith("GIF87a") || ascii.startsWith("GIF89a")) return "image/gif"
        if (prefix.size >= 12 && ascii.substring(0, 4) == "RIFF" && ascii.substring(8, 12) == "WEBP") {
            return "image/webp"
        }
        if (ascii.startsWith("BM")) return "image/bmp"
        if (ascii.startsWith("II*" + 0.toChar()) || ascii.startsWith("MM" + 0.toChar() + "*")) return "image/tiff"
        if (prefix.size >= 4 && ascii.substring(0, 4) == "fLaC") return "audio/flac"
        if (prefix.size >= 3 && ascii.substring(0, 3) == "ID3") return "audio/mpeg"
        if (prefix.size >= 12 && ascii.substring(4, 8) == "ftyp") {
            return when (ascii.substring(8, 12)) {
                "avif", "avis" -> "image/avif"
                "mif1", "msf1", "heic", "heix", "hevc", "hevx" -> "image/heic"
                "M4A ", "M4B " -> "audio/mp4"
                else -> "video/mp4"
            }
        }
        if (prefix.size >= 4 && prefix.copyOfRange(0, 4).contentEquals(
                byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte())
            )
        ) return "video/webm"
        return null
    }

    fun validate(kind: MediaKind, contentType: String?, prefix: ByteArray) {
        if (prefix.isEmpty()) throw IOException("服务器没有返回媒体数据")

        val mime = contentType.orEmpty().substringBefore(';').trim().lowercase(Locale.ROOT)
        val sample = String(prefix, StandardCharsets.UTF_8)
            .trimStart('\uFEFF', ' ', '\t', '\r', '\n')
            .lowercase(Locale.ROOT)

        if (mime.contains("text/html") || mime.contains("application/json") ||
            mime.endsWith("+json") || sample.startsWith("<!doctype html") ||
            sample.startsWith("<html") || sample.startsWith("{") || sample.startsWith("[")
        ) {
            throw IOException("服务器返回的是网页或 JSON 数据，不是媒体文件（${mime.ifBlank { "未知类型" }}）")
        }

        val declaredKind = when {
            mime.startsWith("image/") -> MediaKind.IMAGE
            mime.startsWith("video/") -> MediaKind.VIDEO
            mime.startsWith("audio/") -> MediaKind.AUDIO
            else -> null
        }
        val detectedKind = detectKind(prefix)

        if (declaredKind != null && declaredKind != kind) {
            throw IOException("媒体类型不匹配：需要 ${kindLabel(kind)}，服务器返回 ${kindLabel(declaredKind)}（$mime）")
        }
        if (detectedKind != null && detectedKind != kind) {
            throw IOException("媒体内容不匹配：需要 ${kindLabel(kind)}，实际内容为 ${kindLabel(detectedKind)}")
        }
        if (declaredKind != kind && detectedKind != kind) {
            throw IOException("无法确认服务器返回的是有效的${kindLabel(kind)}文件（${mime.ifBlank { "未知类型" }}）")
        }
    }

    private fun detectKind(bytes: ByteArray): MediaKind? {
        if (startsWith(bytes, 0, byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()))) return MediaKind.IMAGE
        if (startsWith(bytes, 0, byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))) return MediaKind.IMAGE
        if (asciiAt(bytes, 0, 6) in setOf("GIF87a", "GIF89a")) return MediaKind.IMAGE
        if (asciiAt(bytes, 0, 4) == "RIFF" && asciiAt(bytes, 8, 4) == "WEBP") return MediaKind.IMAGE
        if (asciiAt(bytes, 0, 2) == "BM" ||
            asciiAt(bytes, 0, 4) == ("II*" + 0.toChar()) ||
            asciiAt(bytes, 0, 4) == ("MM" + 0.toChar() + "*")
        ) return MediaKind.IMAGE

        if (asciiAt(bytes, 0, 4) == "fLaC" || asciiAt(bytes, 0, 4) == "OggS" ||
            asciiAt(bytes, 0, 3) == "ID3" ||
            (bytes.size >= 2 && (bytes[0].toInt() and 0xFF) == 0xFF &&
                ((bytes[1].toInt() and 0xE0) == 0xE0)) ||
            (asciiAt(bytes, 0, 4) == "RIFF" && asciiAt(bytes, 8, 4) == "WAVE")
        ) return MediaKind.AUDIO

        if (bytes.size >= 12 && asciiAt(bytes, 4, 4) == "ftyp") {
            val brand = asciiAt(bytes, 8, 4)
            return when {
                brand in setOf("avif", "avis", "mif1", "msf1", "heic", "heix", "hevc", "hevx") -> MediaKind.IMAGE
                brand == "M4A " || brand == "M4B " -> MediaKind.AUDIO
                else -> MediaKind.VIDEO
            }
        }
        if (startsWith(bytes, 0, byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()))) {
            return MediaKind.VIDEO
        }
        return null
    }

    private fun startsWith(bytes: ByteArray, offset: Int, prefix: ByteArray): Boolean {
        if (offset < 0 || bytes.size < offset + prefix.size) return false
        return prefix.indices.all { index -> bytes[offset + index] == prefix[index] }
    }

    private fun asciiAt(bytes: ByteArray, offset: Int, count: Int): String {
        if (offset < 0 || bytes.size < offset + count) return ""
        return String(bytes, offset, count, StandardCharsets.US_ASCII)
    }

    private fun kindLabel(kind: MediaKind): String = when (kind) {
        MediaKind.IMAGE -> "图片"
        MediaKind.VIDEO -> "视频"
        MediaKind.AUDIO -> "音频"
        MediaKind.UNKNOWN -> "媒体"
    }
}
