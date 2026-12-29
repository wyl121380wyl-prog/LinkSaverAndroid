package com.linksaver.app.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BilibiliNativeParserTest {
    @Test
    fun extractsBvidFromVideoUrlAndShareText() {
        assertEquals(
            "bvid" to "BV1xx411c7mD",
            BilibiliNativeParser.extractVideoRef("https://www.bilibili.com/video/BV1xx411c7mD/?share_source=copy")
        )
        assertEquals(
            "bvid" to "BV1xx411c7mD",
            BilibiliNativeParser.extractVideoRef("复制链接 https://b23.tv/BV1xx411c7mD")
        )
    }

    @Test
    fun extractsAvidFromAvUrl() {
        assertEquals(
            "aid" to "170001",
            BilibiliNativeParser.extractVideoRef("https://www.bilibili.com/video/av170001/")
        )
    }

    @Test
    fun extractsDynamicIdFromOpusAndTLink() {
        assertEquals("1092404028147499014", BilibiliNativeParser.extractDynamicId("https://www.bilibili.com/opus/1092404028147499014"))
        assertEquals("1092404028147499014", BilibiliNativeParser.extractDynamicId("https://t.bilibili.com/1092404028147499014"))
    }

    @Test
    fun buildsSupportedPublicApiUrls() {
        assertTrue(BilibiliNativeParser.buildVideoRefUrl("bvid" to "BV1xx411c7mD").contains("bvid=BV1xx411c7mD"))
        assertTrue(BilibiliNativeParser.buildImageDetailUrl("1092404028147499014").contains("/detail/pic?id=1092404028147499014"))
        assertFalse(runCatching { BilibiliNativeParser.buildImageDetailUrl("bad-id") }.isSuccess)
    }

    @Test
    fun extractsWbiKeyFromImageAssetUrl() {
        assertEquals("img_key_example", BilibiliNativeParser.keyFromImageUrl("https://i0.hdslb.com/bfs/wbi/img_key_example.png"))
    }

    @Test
    fun acceptsWbiKeysFromAnonymousNavResponseWhenCodeIsMinus101() {
        val response = """
            {
              "code": -101,
              "message": "账号未登录",
              "data": {
                "isLogin": false,
                "wbi_img": {
                  "img_url": "https://i0.hdslb.com/bfs/wbi/7cd084941338484aae1ad9425b84077c.png",
                  "sub_url": "https://i0.hdslb.com/bfs/wbi/4932caff0ff746eab6f01bf08b70ac45.png"
                }
              }
            }
        """.trimIndent()

        assertEquals(
            "7cd084941338484aae1ad9425b84077c" to "4932caff0ff746eab6f01bf08b70ac45",
            BilibiliNativeParser.extractWbiKeys(response)
        )
    }

    @Test
    fun rejectsWbiKeysWhenNavIsRateLimitedOrKeysAreMissing() {
        val rateLimited = """
            {"code": -352, "message": "风控校验失败", "data": {}}
        """.trimIndent()
        val missingKeys = """
            {"code": -101, "message": "账号未登录", "data": {"isLogin": false}}
        """.trimIndent()

        assertEquals(null, BilibiliNativeParser.extractWbiKeys(rateLimited))
        assertEquals(null, BilibiliNativeParser.extractWbiKeys(missingKeys))
    }

    @Test
    fun requestsCurrentSingleFileMp4FormatForPlayback() {
        val params = BilibiliNativeParser.buildPlayInfoParams("BV1xx411c7mD", 123L, 32)

        assertEquals("1", params["fnval"])
        assertEquals("32", params["qn"])
        assertEquals("html5", params["platform"])
        assertFalse(params.containsKey("high_quality"))
    }

    @Test
    fun buildsDeterministicWbiSignatureQuery() {
        val signed = BilibiliNativeParser.signWbiParams(
            mapOf("bvid" to "BV1xx411c7mD", "cid" to "100"),
            imageKey = "0123456789abcdef0123456789abcdef",
            subKey = "fedcba9876543210fedcba9876543210",
            timestamp = 1700000000L
        )
        assertTrue(signed.contains("bvid=BV1xx411c7mD"))
        assertTrue(signed.contains("cid=100"))
        assertTrue(signed.contains("wts=1700000000"))
        assertTrue(signed.matches(Regex(".*w_rid=[0-9a-f]{32}")))
    }

    @Test
    fun parsesDynamicImageCandidatesAndKeepsDimensions() {
        val json = """
            {
              "code": 0,
              "data": [
                {
                  "src": "http://i0.hdslb.com/bfs/new_dyn/example.jpg",
                  "width": 1920,
                  "height": 1080
                }
              ]
            }
        """.trimIndent()
        val items = BilibiliNativeParser.extractImageCandidates(json, "1092404028147499014")
        assertEquals(1, items.size)
        assertEquals("https://i0.hdslb.com/bfs/new_dyn/example.jpg", items.first().url)
        assertEquals(1920, items.first().width)
        assertEquals(1080, items.first().height)
    }
}
