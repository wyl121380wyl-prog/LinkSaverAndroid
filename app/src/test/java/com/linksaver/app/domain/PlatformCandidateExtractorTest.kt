package com.linksaver.app.domain

import org.junit.Assert.assertTrue
import org.junit.Test

class PlatformCandidateExtractorTest {
    @Test
    fun extractsXiaohongshuVideoMasterAndImageList() {
        val payload = """
            {
              "data": {"note": {"noteDetailMap": {"note-1": {"note": {
                "title": "rednote sample",
                "imageList": [{"urlDefault": "https://cdn.example.org/rednote-image"}],
                "video": {"media": {"stream": [{"masterUrl": "https://cdn.example.org/rednote-video"}]}}
              }}}}}
            }
        """.trimIndent()
        val candidates = CandidateExtractor.fromPayload(payload, "https://www.xiaohongshu.com/", Platform.XIAOHONGSHU)
        assertTrue(candidates.any { it.kind == MediaKind.VIDEO && it.url == "https://cdn.example.org/rednote-video" })
        assertTrue(candidates.any { it.kind == MediaKind.IMAGE && it.url == "https://cdn.example.org/rednote-image" })
    }

    @Test
    fun extractsKuaishouMainMvAndCoverUrls() {
        val payload = """
            {"visionVideoDetail":{"photo":{
              "mainMvUrls":["https://cdn.example.org/ks-video.mp4"],
              "coverUrls":["https://cdn.example.org/ks-cover.jpg"]
            }}}
        """.trimIndent()
        val candidates = CandidateExtractor.fromPayload(payload, "https://www.kuaishou.com/", Platform.KUAISHOU)
        assertTrue(candidates.any { it.kind == MediaKind.VIDEO && it.url == "https://cdn.example.org/ks-video.mp4" })
        assertTrue(candidates.any { it.kind == MediaKind.IMAGE && it.url == "https://cdn.example.org/ks-cover.jpg" })
    }

    @Test
    fun extractsWeiboMblogStreamAndPicInfos() {
        val payload = """
            {"data":{"cards":[{"mblog":{
              "page_info":{"media_info":{"stream_url":"https://cdn.example.org/weibo-video.mp4"}},
              "pic_infos":{"pic-1":{"large":{"url":"https://cdn.example.org/weibo-image.jpg"}}}
            }}]}}
        """.trimIndent()
        val candidates = CandidateExtractor.fromPayload(payload, "https://weibo.com/", Platform.WEIBO)
        assertTrue(candidates.any { it.kind == MediaKind.VIDEO && it.url == "https://cdn.example.org/weibo-video.mp4" })
        assertTrue(candidates.any { it.kind == MediaKind.IMAGE && it.url == "https://cdn.example.org/weibo-image.jpg" })
    }
}
