package com.linksaver.app.parser

import com.linksaver.app.domain.MediaCandidate
import com.linksaver.app.domain.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DouyinMediaProbeTest {
    @Test
    fun recognizesImageSignaturesEvenWhenCdnUsesGenericBinaryMime() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0x00)
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val webp = "RIFF0000WEBP".toByteArray(Charsets.US_ASCII)

        assertTrue(DouyinMediaProbe.isImageResponse("application/octet-stream", jpeg))
        assertTrue(DouyinMediaProbe.isImageResponse(null, png))
        assertTrue(DouyinMediaProbe.isImageResponse("application/octet-stream", webp))
        assertFalse(
            DouyinMediaProbe.isImageResponse(
                "application/octet-stream",
                "<html>access denied</html>".toByteArray()
            )
        )
        assertFalse(
            DouyinMediaProbe.isImageResponse(
                "application/json",
                jpeg
            )
        )
    }

    @Test
    fun imageProbePromotesAWorkingCdnMirrorAndRetainsOtherMirrors() {
        val candidate = MediaCandidate(
            url = "https://cdn-a.example.org/photo.jpg",
            kind = MediaKind.IMAGE,
            sourceField = "douyin.images[0]",
            fallbackUrls = listOf("https://cdn-b.example.org/photo.jpg", "https://cdn-c.example.org/photo.jpg")
        )
        val attempted = mutableListOf<String>()

        val result = DouyinMediaProbe.verifyImageMirrors(candidate) { mirror ->
            attempted += mirror.url
            if (mirror.url == "https://cdn-b.example.org/photo.jpg") {
                DouyinMediaProbe.Result(mirror, 206, "image/jpeg", "cdn-b.example.org", null)
            } else {
                DouyinMediaProbe.Result(null, 403, "text/html", null, "HTTP_403")
            }
        }

        assertEquals(
            listOf("https://cdn-a.example.org/photo.jpg", "https://cdn-b.example.org/photo.jpg"),
            attempted
        )
        assertEquals("https://cdn-b.example.org/photo.jpg", result.candidate?.url)
        assertEquals(
            listOf("https://cdn-a.example.org/photo.jpg", "https://cdn-c.example.org/photo.jpg"),
            result.candidate?.fallbackUrls
        )
    }

    @Test
    fun probesBackupMirrorsUntilOneReturnsVideoAndPreservesOtherMirrors() {
        val candidate = MediaCandidate(
            url = "https://cdn-a.example.org/video.mp4",
            kind = MediaKind.VIDEO,
            sourceField = "douyin.bit_rate.play_addr",
            fallbackUrls = listOf(
                "https://cdn-b.example.org/video.mp4",
                "https://cdn-c.example.org/video.mp4"
            )
        )
        val attempted = mutableListOf<String>()

        val result = DouyinMediaProbe.verifyMirrors(candidate) { mirror ->
            attempted += mirror.url
            if (mirror.url == "https://cdn-b.example.org/video.mp4") {
                DouyinMediaProbe.Result(
                    candidate = mirror,
                    httpStatus = 206,
                    contentType = "video/mp4",
                    finalHost = "cdn-b.example.org",
                    failure = null
                )
            } else {
                DouyinMediaProbe.Result(
                    candidate = null,
                    httpStatus = 404,
                    contentType = "application/json",
                    finalHost = null,
                    failure = "HTTP_404"
                )
            }
        }

        assertEquals(
            listOf(
                "https://cdn-a.example.org/video.mp4",
                "https://cdn-b.example.org/video.mp4"
            ),
            attempted
        )
        assertNotNull(result.candidate)
        assertEquals("https://cdn-b.example.org/video.mp4", result.candidate!!.url)
        assertEquals(
            listOf(
                "https://cdn-a.example.org/video.mp4",
                "https://cdn-c.example.org/video.mp4"
            ),
            result.candidate!!.fallbackUrls
        )
    }

    @Test
    fun reportsAllMirrorFailuresInsteadOfSilentlyDroppingThem() {
        val candidate = MediaCandidate(
            url = "https://cdn-a.example.org/video.mp4",
            kind = MediaKind.VIDEO,
            sourceField = "douyin.bit_rate.play_addr",
            fallbackUrls = listOf("https://cdn-b.example.org/video.mp4")
        )
        val attempted = mutableListOf<String>()

        val result = DouyinMediaProbe.verifyMirrors(candidate) { mirror ->
            attempted += mirror.url
            DouyinMediaProbe.Result(
                candidate = null,
                httpStatus = 404,
                contentType = "application/json",
                finalHost = null,
                failure = "HTTP_404"
            )
        }

        assertEquals(2, attempted.size)
        assertTrue(result.candidate == null)
        assertTrue(result.failure.orEmpty().contains("ALL_MIRRORS_FAILED"))
        assertTrue(result.failure.orEmpty().contains("cdn-a.example.org"))
        assertTrue(result.failure.orEmpty().contains("cdn-b.example.org"))
        assertFalse(result.failure.orEmpty().contains("NO_VALID_PLAYBACK_URL"))
    }
}
