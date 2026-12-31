package com.linksaver.app.parser

import com.linksaver.app.domain.MediaCandidate
import com.linksaver.app.domain.MediaKind
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Verifies that a public playback candidate responds with actual video bytes.
 *
 * This is deliberately a small Range GET rather than HEAD: several CDN endpoints
 * do not implement HEAD consistently. The probe follows ordinary HTTP redirects,
 * sends the same first-party Referer used by the playback page, and never rewrites
 * the candidate URL or claims that successful playback proves the absence of a
 * visually burned-in watermark.
 */
object DouyinMediaProbe {
    data class Result(
        val candidate: MediaCandidate?,
        val httpStatus: Int?,
        val contentType: String?,
        val finalHost: String?,
        val failure: String?
    )

    /**
     * A play_addr can contain several CDN mirrors for the same quality.
     * Check every mirror before declaring that quality unavailable. Keep the
     * successful URL first and preserve the other mirrors for download failover.
     */
    fun verifyWithFallbacks(
        candidate: MediaCandidate,
        referer: String = "https://www.douyin.com/",
        userAgent: String
    ): Result = verifyMirrors(candidate) { mirrorCandidate ->
        verify(
            candidate = mirrorCandidate,
            referer = referer,
            userAgent = userAgent
        )
    }

    /**
     * Verify image candidates before presenting them as downloadable results.
     * A HTTP 200 response may still be a JSON/HTML error page, and Douyin image
     * URLs often have several CDN mirrors with short-lived query parameters.
     */
    fun verifyImageWithFallbacks(
        candidate: MediaCandidate,
        referer: String = "https://www.douyin.com/",
        userAgent: String
    ): Result = verifyMirrors(candidate) { mirrorCandidate ->
        verifyImage(
            candidate = mirrorCandidate,
            referer = referer,
            userAgent = userAgent
        )
    }

    internal fun verifyImageMirrors(
        candidate: MediaCandidate,
        verifyMirror: (MediaCandidate) -> Result
    ): Result {
        require(candidate.kind == MediaKind.IMAGE) { "Image probe requires an IMAGE candidate" }
        return verifyMirrors(candidate, verifyMirror)
    }

    fun verifyImage(
        candidate: MediaCandidate,
        referer: String = "https://www.douyin.com/",
        userAgent: String
    ): Result {
        if (candidate.kind != MediaKind.IMAGE) {
            return Result(null, null, null, null, "NOT_IMAGE")
        }
        val connection = try {
            URL(candidate.url).openConnection() as? HttpURLConnection
                ?: return Result(null, null, null, null, "NOT_HTTP")
        } catch (error: Exception) {
            return Result(null, null, null, null, "INVALID_URL")
        }

        return try {
            connection.instanceFollowRedirects = true
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.requestMethod = "GET"
            connection.setRequestProperty("User-Agent", userAgent)
            connection.setRequestProperty("Referer", referer)
            connection.setRequestProperty("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
            connection.setRequestProperty("Accept-Encoding", "identity")
            // Read only the leading bytes and close the stream; omitting Range avoids
            // CDNs that reject Range requests for otherwise downloadable image URLs.

            val status = connection.responseCode
            val contentType = connection.contentType
                ?.substringBefore(';')
                ?.trim()
                ?.lowercase(Locale.ROOT)
            val finalHost = connection.url?.host
            if (status !in 200..299) {
                return Result(null, status, contentType, finalHost, "HTTP_$status")
            }

            val prefix = connection.inputStream.use { input ->
                val buffer = ByteArray(64)
                var count = 0
                while (count < buffer.size) {
                    val read = input.read(buffer, count, buffer.size - count)
                    if (read <= 0) break
                    count += read
                }
                buffer.copyOf(count)
            }
            if (prefix.isEmpty()) {
                return Result(null, status, contentType, finalHost, "EMPTY_BODY")
            }
            if (!isImageResponse(contentType, prefix)) {
                return Result(null, status, contentType, finalHost, "NOT_IMAGE_CONTENT")
            }

            Result(candidate.copy(referer = referer), status, contentType, finalHost, null)
        } catch (error: Exception) {
            Result(null, null, null, null, error.javaClass.simpleName.uppercase(Locale.ROOT))
        } finally {
            connection.disconnect()
        }
    }

    internal fun isImageResponse(contentType: String?, prefix: ByteArray): Boolean {
        if (prefix.isEmpty()) return false
        val mime = contentType.orEmpty().substringBefore(';').trim().lowercase(Locale.ROOT)
        val sample = prefix.toString(Charsets.UTF_8)
            .trimStart('\uFEFF', ' ', '\t', '\r', '\n')
            .lowercase(Locale.ROOT)
        if (mime.contains("text/html") || mime.contains("application/json") ||
            mime.endsWith("+json") || sample.startsWith("<!doctype html") ||
            sample.startsWith("<html") || sample.startsWith("{") || sample.startsWith("[")
        ) return false

        val jpeg = prefix.size >= 3 &&
            prefix[0] == 0xFF.toByte() && prefix[1] == 0xD8.toByte() && prefix[2] == 0xFF.toByte()
        val png = prefix.size >= 8 &&
            prefix.copyOfRange(0, 8).contentEquals(
                byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
            )
        val text = prefix.toString(Charsets.US_ASCII)
        val gif = text.startsWith("GIF87a") || text.startsWith("GIF89a")
        val webp = prefix.size >= 12 &&
            text.substring(0, 4) == "RIFF" && text.substring(8, 12) == "WEBP"
        val bmp = text.startsWith("BM")
        val tiff = text.startsWith("II*\u0000") || text.startsWith("MM\u0000*")
        val isoImage = prefix.size >= 12 && text.substring(4, 8) == "ftyp" &&
            text.substring(8, 12) in setOf("avif", "avis", "mif1", "msf1", "heic", "heix", "hevc", "hevx")
        val knownSignature = jpeg || png || gif || webp || bmp || tiff || isoImage

        // A trusted image MIME is useful for formats whose signatures are not simple
        // (for example some HEIF variants). Generic binary MIME must have a known image signature.
        return knownSignature || mime.startsWith("image/")
    }

    internal fun verifyMirrors(
        candidate: MediaCandidate,
        verifyMirror: (MediaCandidate) -> Result
    ): Result {
        val mirrors = candidate.urlsInPriorityOrder
        var lastResult: Result? = null
        val failures = mutableListOf<String>()

        for (mirror in mirrors) {
            val mirrorCandidate = candidate.withPrimaryUrl(mirror)
                ?.copy(fallbackUrls = emptyList())
                ?: continue
            val result = verifyMirror(mirrorCandidate)
            if (result.candidate != null) {
                val remainingMirrors = mirrors.filterNot { it == mirror }
                return result.copy(
                    candidate = result.candidate.copy(fallbackUrls = remainingMirrors)
                )
            }

            val host = runCatching { URL(mirror).host }.getOrDefault("unknown")
            failures += "$host: HTTP ${result.httpStatus ?: "-"}, ${result.contentType ?: "未知类型"}, ${result.failure ?: "探测失败"}"
            lastResult = result
        }

        val failed = lastResult ?: Result(null, null, null, null, "NO_VALID_PLAYBACK_URL")
        return if (mirrors.size > 1) {
            failed.copy(failure = "ALL_MIRRORS_FAILED: " + failures.joinToString(" | ").take(220))
        } else {
            failed
        }
    }

    fun verify(
        candidate: MediaCandidate,
        referer: String = "https://www.douyin.com/",
        userAgent: String
    ): Result {
        if (candidate.kind != MediaKind.VIDEO) {
            return Result(null, null, null, null, "NOT_VIDEO")
        }

        val connection = try {
            URL(candidate.url).openConnection() as? HttpURLConnection
                ?: return Result(null, null, null, null, "NOT_HTTP")
        } catch (error: Exception) {
            return Result(null, null, null, null, "INVALID_URL")
        }

        return try {
            connection.instanceFollowRedirects = true
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.requestMethod = "GET"
            connection.setRequestProperty("User-Agent", userAgent)
            connection.setRequestProperty("Referer", referer)
            connection.setRequestProperty("Accept", "video/*,application/octet-stream;q=0.9,*/*;q=0.8")
            connection.setRequestProperty("Accept-Encoding", "identity")
            connection.setRequestProperty("Range", "bytes=0-31")

            val status = connection.responseCode
            val contentType = connection.contentType
                ?.substringBefore(';')
                ?.trim()
                ?.lowercase(Locale.ROOT)
            val finalHost = connection.url?.host
            if (status !in 200..299) {
                return Result(null, status, contentType, finalHost, "HTTP_$status")
            }

            val stream = connection.inputStream
            val prefix = stream.use { input ->
                val buffer = ByteArray(32)
                var count = 0
                while (count < buffer.size) {
                    val read = input.read(buffer, count, buffer.size - count)
                    if (read <= 0) break
                    count += read
                }
                buffer.copyOf(count)
            }
            if (prefix.isEmpty()) {
                return Result(null, status, contentType, finalHost, "EMPTY_BODY")
            }

            val isVideoMime = contentType?.startsWith("video/") == true
            val isMp4 = prefix.size >= 8 &&
                prefix.copyOfRange(4, 8).toString(Charsets.US_ASCII) == "ftyp"
            val isWebm = prefix.size >= 4 &&
                prefix.copyOfRange(0, 4).contentEquals(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()))
            val isVideo = isVideoMime || isMp4 || isWebm

            if (!isVideo || contentType?.contains("html") == true || contentType?.contains("json") == true) {
                return Result(null, status, contentType, finalHost, "NOT_VIDEO_CONTENT")
            }

            // Keep the original signed/expiring URL. The final redirect target is
            // diagnostic only; a later download should resolve through the source URL.
            Result(candidate.copy(referer = referer), status, contentType, finalHost, null)
        } catch (error: Exception) {
            Result(null, null, null, null, error.javaClass.simpleName.uppercase(Locale.ROOT))
        } finally {
            connection.disconnect()
        }
    }

    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 8_000
}
