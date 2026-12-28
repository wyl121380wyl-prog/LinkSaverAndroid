package com.linksaver.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CandidateSelectorTest {
    @Test
    fun douyinVideoPageDoesNotFallBackToPosterImage() {
        val poster = MediaCandidate(
            "https://cdn.example.org/cover.jpg",
            MediaKind.IMAGE,
            "poster",
            watermark = WatermarkStatus.UNKNOWN
        )

        val selected = CandidateSelector.bestForPage(
            listOf(poster),
            Platform.DOUYIN,
            "https://www.douyin.com/video/1234567890123456"
        )

        assertNull(selected)
    }

    @Test
    fun douyinVideoPageChoosesVideoEvenWhenImagesAreAlsoPresent() {
        val poster = MediaCandidate(
            "https://cdn.example.org/cover.jpg",
            MediaKind.IMAGE,
            "poster",
            width = 720,
            height = 1280
        )
        val video = MediaCandidate(
            "https://cdn.example.org/video.mp4",
            MediaKind.VIDEO,
            "douyin.bit_rate.play_addr",
            width = 1080,
            height = 1920,
            bitrateKbps = 4500
        )

        val selected = CandidateSelector.bestForPage(
            listOf(poster, video),
            Platform.DOUYIN,
            "https://www.douyin.com/video/1234567890123456"
        )

        assertEquals(video, selected)
    }

    @Test
    fun explicitlyWatermarkedCandidateIsStillSelectableForDownload() {
        val candidate = MediaCandidate(
            "https://cdn.example.org/watermarked.mp4",
            MediaKind.VIDEO,
            "douyin.bit_rate.play_addr",
            watermark = WatermarkStatus.PLATFORM_MARKED_WATERMARKED
        )

        assertEquals(
            candidate,
            CandidateSelector.bestForPage(
                listOf(candidate),
                Platform.DOUYIN,
                "https://www.douyin.com/video/1234567890123456"
            )
        )
    }
}
