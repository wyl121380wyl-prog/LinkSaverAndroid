package com.linksaver.app.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DouyinNativeParserTest {
    @Test
    fun extractsAwemeIdFromShortLinkRedirectPath() {
        assertEquals(
            "7553109643430530319",
            DouyinNativeParser.extractAwemeIdFromUrl(
                "https://www.iesdouyin.com/share/video/7553109643430530319/?region=CN"
            )
        )
    }

    @Test
    fun extractsAwemeIdFromModalQuery() {
        assertEquals(
            "7553109643430530319",
            DouyinNativeParser.extractAwemeIdFromUrl(
                "https://www.douyin.com/discover?modal_id=7553109643430530319"
            )
        )
    }

    @Test
    fun extractsAwemeIdFromEmbeddedPageJson() {
        assertEquals(
            "7553109643430530319",
            DouyinNativeParser.extractAwemeIdFromText(
                """<script>{"aweme_id":"7553109643430530319"}</script>"""
            )
        )
    }

    @Test
    fun buildsPublicDetailEndpointWithoutWebViewOrSignedQuery() {
        val url = DouyinNativeParser.buildDetailUrl("7553109643430530319", "392139")
        assertTrue(url.startsWith("https://api.amemv.com/aweme/v1/aweme/detail/"))
        assertTrue(url.contains("aweme_id=7553109643430530319"))
        assertTrue(url.contains("aid=392139"))
        assertTrue(url.contains("device_platform=web"))
        assertTrue(!url.contains("a_bogus"))
        assertTrue(!url.contains("uifid"))
    }

    @Test
    fun rejectsMalformedAwemeIdWhenBuildingDetailEndpoint() {
        val error = runCatching {
            DouyinNativeParser.buildDetailUrl("not-an-id", "392139")
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun ignoresTextWithoutKnownAwemeIdShape() {
        assertNull(DouyinNativeParser.extractAwemeIdFromText("没有作品编号的普通分享说明"))
    }
}
