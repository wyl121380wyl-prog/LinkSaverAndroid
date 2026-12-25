package com.linksaver.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DouyinMediaExtractorTest {
    @Test
    fun prefersHighestBitratePlaybackVariantAndIgnoresDownloadAddress() {
        val payload = """
            {
              "aweme_detail": {
                "video": {
                  "width": 720,
                  "height": 1280,
                  "bit_rate": [
                    {
                      "bit_rate": 1200000,
                      "play_addr": {"url_list": ["https://cdn.example.org/low.mp4"]}
                    },
                    {
                      "bit_rate": 5200000,
                      "play_addr": {"url_list": ["https://cdn.example.org/high.mp4"]}
                    }
                  ],
                  "download_addr": {"url_list": ["https://cdn.example.org/download.mp4"]}
                }
              }
            }
        """.trimIndent()

        val candidates = DouyinMediaExtractor.fromPayload(payload)

        assertEquals(2, candidates.size)
        assertTrue(candidates.all { it.sourceField == "douyin.bit_rate.play_addr" })
        assertFalse(candidates.any { it.url.contains("download.mp4") })
        assertEquals("https://cdn.example.org/high.mp4", candidates.first().url)
        assertEquals(5200, candidates.first().bitrateKbps)
    }

    @Test
    fun supportsSsrVideoDetailPlaybackApiFallback() {
        val payload = """
            {
              "SSR_RENDER_DATA": {
                "app": {
                  "videoDetail": {
                    "video": {
                      "width": 1080,
                      "height": 1920,
                      "bitRateList": [
                        {
                          "bitRate": 4200000,
                          "playApi": "https://cdn.example.org/ssr.mp4"
                        }
                      ]
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val candidates = DouyinMediaExtractor.fromPayload(payload)

        assertEquals(1, candidates.size)
        assertEquals("https://cdn.example.org/ssr.mp4", candidates.first().url)
        assertEquals("douyin.bit_rate.play_addr", candidates.first().sourceField)
    }

    @Test
    fun acceptsSsrArrayStylePlayAddr() {
        val payload = """
            {
              "SSR_RENDER_DATA": {
                "app": {
                  "videoDetail": {
                    "video": {
                      "bitRateList": [
                        {
                          "bitRate": 3000000,
                          "playAddr": [
                            {"url": "https://cdn.example.org/ssr-array.mp4"}
                          ]
                        }
                      ]
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val candidates = DouyinMediaExtractor.fromPayload(payload)

        assertEquals(1, candidates.size)
        assertEquals("https://cdn.example.org/ssr-array.mp4", candidates.single().url)
    }

    @Test
    fun neverClaimsNoWatermarkWithoutExplicitPlatformField() {
        val payload = """
            {
              "aweme_detail": {
                "video": {
                  "play_addr": {"url_list": ["https://cdn.example.org/video.mp4"]}
                }
              }
            }
        """.trimIndent()

        val candidate = DouyinMediaExtractor.fromPayload(payload).single()
        assertEquals(WatermarkStatus.UNKNOWN, candidate.watermark)
    }

    @Test
    fun explicitWatermarkFlagIsCarriedToPlaybackCandidate() {
        val payload = """
            {
              "aweme_detail": {
                "has_watermark": true,
                "video": {
                  "play_addr": {"url_list": ["https://cdn.example.org/video.mp4"]}
                }
              }
            }
        """.trimIndent()

        val candidate = DouyinMediaExtractor.fromPayload(payload).single()
        assertEquals(WatermarkStatus.PLATFORM_MARKED_WATERMARKED, candidate.watermark)
    }

    @Test
    fun segmentedStreamsAreNotReturnedAsDirectMp4Downloads() {
        val payload = """
            {
              "aweme_detail": {
                "video": {
                  "play_addr": {"url_list": ["https://cdn.example.org/video.m3u8"]}
                }
              }
            }
        """.trimIndent()

        assertTrue(DouyinMediaExtractor.fromPayload(payload).isEmpty())
    }
}
