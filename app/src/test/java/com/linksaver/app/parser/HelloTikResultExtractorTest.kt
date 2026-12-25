package com.linksaver.app.parser

import com.linksaver.app.domain.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HelloTikResultExtractorTest {
    @Test
    fun extractsVideoQualityVariantsAndPicturesFromHelloTikPayload() {
        val payload = """
            {
              "success": true,
              "data": {
                "videos": [
                  {
                    "url": "https://cdn.example.org/video-1080.mp4",
                    "width": 1080,
                    "height": 1920,
                    "bitrate": 4800000
                  },
                  {
                    "url": "https://cdn.example.org/video-720.mp4",
                    "width": 720,
                    "height": 1280,
                    "bitrate": 1800000
                  }
                ],
                "video_fullinfo": {
                  "play_url": "https://cdn.example.org/full.mp4"
                },
                "pics": [
                  {"url": "https://cdn.example.org/picture.jpg"}
                ]
              }
            }
        """.trimIndent()

        val candidates = HelloTikResultExtractor.extract(payload)

        assertEquals(4, candidates.size)
        assertEquals(3, candidates.count { it.kind == MediaKind.VIDEO })
        assertEquals(1, candidates.count { it.kind == MediaKind.IMAGE })
        assertEquals("https://www.hellotik.app/", candidates.first().referer)
        val highest = candidates.first { it.url.contains("video-1080") }
        assertEquals(1080, highest.width)
        assertEquals(4800, highest.bitrateKbps)
    }

    @Test
    fun ignoresNonHttpsAndSegmentedVideoUrls() {
        val payload = """
            {
              "videos": [
                {"url": "http://cdn.example.org/http.mp4"},
                {"url": "https://cdn.example.org/master.m3u8"},
                {"url": "https://cdn.example.org/final.mp4"}
              ]
            }
        """.trimIndent()

        val candidates = HelloTikResultExtractor.extract(payload)

        assertEquals(1, candidates.size)
        assertEquals("https://cdn.example.org/final.mp4", candidates.single().url)
        assertFalse(candidates.any { it.url.endsWith(".m3u8") })
    }
}
