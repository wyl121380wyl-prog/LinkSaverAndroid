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
