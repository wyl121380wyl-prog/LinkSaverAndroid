package com.linksaver.app.parser

import com.linksaver.app.domain.MediaKind
import com.linksaver.app.domain.Platform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HelloTikPlatformExtractorTest {
    @Test
    fun extractsXiaohongshuVideoAndAllNoteImages() {
        val payload = """
            {
              "success": true,
              "data": {
                "note": {
                  "type": "normal",
                  "video": {"playUrl": "https://cdn.example.org/note-video"},
                  "imageList": [
                    {"urlDefault": "https://cdn.example.org/image-one"},
                    {"urlOri": "https://cdn.example.org/image-two.jpg"},
                    {"originUrl": "https://cdn.example.org/image-three"}
                  ]
                }
              }
            }
        """.trimIndent()
        val items = HelloTikResultExtractor.extract(payload, platform = Platform.XIAOHONGSHU)
        assertEquals(1, items.count { it.kind == MediaKind.VIDEO })
        assertEquals(3, items.count { it.kind == MediaKind.IMAGE })
        assertTrue(items.all { it.referer == "https://www.hellotik.app/" })
    }

    @Test
    fun extractsKuaishouMainVideoAndDoesNotTreatCoverAsVideo() {
        val payload = """
            {
              "result": 1,
              "data": {
                "photo": {
                  "mainMvUrls": [{"url": "https://cdn.example.org/main-video"}],
                  "coverUrl": "https://cdn.example.org/cover-image"
                }
              }
            }
        """.trimIndent()
        val items = HelloTikResultExtractor.extract(payload, platform = Platform.KUAISHOU)
        assertEquals(1, items.count { it.kind == MediaKind.VIDEO })
        assertEquals(1, items.count { it.kind == MediaKind.IMAGE })
        assertTrue(items.any { it.kind == MediaKind.VIDEO && it.url.endsWith("main-video") })
        assertTrue(items.any { it.kind == MediaKind.IMAGE && it.url.endsWith("cover-image") })
    }

    @Test
    fun rejectsSegmentedStreamsForXiaohongshu() {
        val payload = """
            {"video":{"playUrl":"https://cdn.example.org/stream.m3u8"},
             "imageList":[{"urlDefault":"https://cdn.example.org/photo.jpg"}]}
        """.trimIndent()
        val items = HelloTikResultExtractor.extract(payload, platform = Platform.XIAOHONGSHU)
        assertEquals(1, items.size)
        assertEquals(MediaKind.IMAGE, items.single().kind)
    }
}
