package com.linksaver.app.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class CandidateRankingTest {
    @Test fun explicitPlatformClearVariantRanksBeforeUnknownAndWatermarked() {
        val watermarked = MediaCandidate("https://cdn.example.org/w.mp4", MediaKind.VIDEO, "play_addr", watermark = WatermarkStatus.PLATFORM_MARKED_WATERMARKED)
        val unknown = MediaCandidate("https://cdn.example.org/u.mp4", MediaKind.VIDEO, "play_addr", watermark = WatermarkStatus.UNKNOWN)
        val clear = MediaCandidate("https://cdn.example.org/c.mp4", MediaKind.VIDEO, "play_addr", watermark = WatermarkStatus.PLATFORM_MARKED_CLEAR)
        assertEquals(listOf(clear, unknown, watermarked), CandidateRanking.rank(listOf(watermarked, unknown, clear)))
    }

    @Test fun higherQualityWinsWithinSameWatermarkClass() {
        val low = MediaCandidate("https://cdn.example.org/low.mp4", MediaKind.VIDEO, "play_addr", width = 720, height = 1280, bitrateKbps = 1200, watermark = WatermarkStatus.UNKNOWN)
        val high = MediaCandidate("https://cdn.example.org/high.mp4", MediaKind.VIDEO, "bit_rate", width = 1080, height = 1920, bitrateKbps = 4500, watermark = WatermarkStatus.UNKNOWN)
        assertEquals(high, CandidateRanking.rank(listOf(low, high)).first())
    }

    @Test fun explicitWatermarkStatusIsNotInferredFromUrlName() {
        val candidate = MediaCandidate("https://cdn.example.org/playwm/video.mp4", MediaKind.VIDEO, "play_addr")
        assertEquals(WatermarkStatus.UNKNOWN, candidate.watermark)
    }

    @Test fun portraitResolutionUsesShortSide() {
        val candidate = MediaCandidate("https://cdn.example.org/portrait.mp4", MediaKind.VIDEO, "play_addr", width = 1080, height = 1920)
        assertEquals("1080p", candidate.resolutionLabel)
    }

    @Test fun imageExtensionAndMimeArePreserved() {
        val candidate = MediaCandidate("https://cdn.example.org/picture.webp", MediaKind.IMAGE, "images")
        assertEquals(".webp", candidate.fileExtension)
        assertEquals("image/webp", candidate.mimeType)
    }
}
