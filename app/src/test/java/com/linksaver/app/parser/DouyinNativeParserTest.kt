package com.linksaver.app.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DouyinNativeParserTest {
    private val workId = "7553109643430530319"

    @Test
    fun recognizesPhotoWorkMarkersInDouyinShareText() {
        assertTrue(DouyinNativeParser.isPhotoShareText("看看【作者的图文作品】这组照片"))
        assertTrue(DouyinNativeParser.isPhotoShareText("分享动态图片 Live Photo"))
        assertFalse(DouyinNativeParser.isPhotoShareText("看看【作者的视频作品】日常记录"))
    }

    @Test
    fun recognizesDouyinNoteAndSlidesUrlsAsPhotoPages() {
        assertTrue(DouyinNativeParser.isPhotoPageUrl("https://www.douyin.com/note/$workId"))
        assertTrue(DouyinNativeParser.isPhotoPageUrl("https://www.iesdouyin.com/share/slides/$workId/"))
        assertFalse(DouyinNativeParser.isPhotoPageUrl("https://www.douyin.com/video/$workId"))
    }

    @Test
    fun prefersSlidesAndNotePagesForGalleryWorks() {
        val urls = DouyinNativeParser.buildSharePageUrls(workId, preferPhotoPage = true)
        assertTrue(urls.first().contains("/share/slides/$workId"))
        assertTrue(urls[1].contains("/note/$workId"))
        assertTrue(urls.any { it.contains("/video/$workId") })
    }

    @Test
    fun extractsAwemeIdFromShareVideoPath() {
        assertEquals(
            workId,
            DouyinNativeParser.extractAwemeIdFromUrl(
                "https://www.iesdouyin.com/share/video/$workId/?region=CN"
            )
        )
    }

    @Test
    fun extractsAwemeIdFromModalQuery() {
        assertEquals(
            workId,
            DouyinNativeParser.extractAwemeIdFromUrl(
                "https://www.douyin.com/discover?modal_id=$workId"
            )
        )
    }

    @Test
    fun extractsAwemeIdFromItemIdHtmlState() {
        assertEquals(
            workId,
            DouyinNativeParser.extractAwemeIdFromText(
                """<script>window.itemId = "$workId";</script>"""
            )
        )
        assertEquals(
            workId,
            DouyinNativeParser.extractAwemeIdFromText(
                """<script>{"itemId":"$workId"}</script>"""
            )
        )
    }

    @Test
    fun extractsAwemeIdFromAwemeIdJsonKey() {
        assertEquals(
            workId,
            DouyinNativeParser.extractAwemeIdFromText(
                """<script>{"aweme_id":"$workId"}</script>"""
            )
        )
    }

    @Test
    fun buildsCurrentPublicWebDetailEndpoint() {
        val url = DouyinNativeParser.buildWebDetailUrl(workId)
        assertTrue(url.startsWith("https://www.douyin.com/aweme/v1/web/aweme/detail/"))
        assertTrue(url.contains("aweme_id=$workId"))
        assertTrue(url.contains("aid=6383"))
        assertTrue(url.contains("device_platform=webapp"))
    }

    @Test
    fun buildsLegacyItemInfoEndpointAndEncodesDytk() {
        val withoutToken = DouyinNativeParser.buildItemInfoUrl(workId)
        assertTrue(withoutToken.contains("/web/api/v2/aweme/iteminfo/?item_ids=$workId"))

        val withToken = DouyinNativeParser.buildItemInfoUrl(workId, "token/value+one")
        assertTrue(withToken.contains("dytk=token%2Fvalue%2Bone"))
    }

    @Test
    fun acceptsItemInfoItemListResponseShape() {
        val body = """
            {
              "item_list": [
                {
                  "aweme_id": "$workId",
                  "desc": "share iteminfo title",
                  "author": {"nickname": "creator"},
                  "video": {
                    "duration": 12000,
                    "play_addr": {
                      "url_list": ["https://cdn.example.org/video.mp4?watermark=0"]
                    }
                  }
                }
              ]
            }
        """.trimIndent()
        assertTrue(DouyinNativeParser.isValidDetailPayload(body, workId))
    }

    @Test
    fun acceptsModernAwemeDetailResponseShape() {
        val body = """
            {
              "status_code": 0,
              "aweme_detail": {
                "aweme_id": "$workId",
                "desc": "web detail title",
                "author": {"nickname": "creator"},
                "video": {
                  "play_addr": {
                    "url_list": ["https://cdn.example.org/video.mp4"]
                  }
                }
              }
            }
        """.trimIndent()
        assertTrue(DouyinNativeParser.isValidDetailPayload(body, workId))
    }

    @Test
    fun rejectsWrongWorkIdAndNonZeroApiStatus() {
        val wrongId = """
            {
              "status_code": 0,
              "aweme_detail": {
                "aweme_id": "7553109643430530318",
                "desc": "wrong item",
                "video": {"play_addr": {"url_list": ["https://cdn.example.org/video.mp4"]}}
              }
            }
        """.trimIndent()
        val blocked = """
            {
              "status_code": 2053,
              "aweme_detail": {
                "aweme_id": "$workId",
                "desc": "blocked item",
                "video": {"play_addr": {"url_list": ["https://cdn.example.org/video.mp4"]}}
              }
            }
        """.trimIndent()

        assertFalse(DouyinNativeParser.isValidDetailPayload(wrongId, workId))
        assertFalse(DouyinNativeParser.isValidDetailPayload(blocked, workId))
    }


    @Test
    fun acceptsImageOnlyAwemeDetailResponseShape() {
        val body = """
            {
              "status_code": 0,
              "aweme_detail": {
                "aweme_id": "$workId",
                "desc": "public photo post",
                "author": {"nickname": "creator"},
                "images": [
                  {"url_list": ["https://cdn.example.org/photo-1.jpg"]},
                  {"url_list": ["https://cdn.example.org/photo-2.jpg"]}
                ]
              }
            }
        """.trimIndent()

        assertTrue(DouyinNativeParser.isValidDetailPayload(body, workId))
    }


    @Test
    fun acceptsImagePostInfoOnlyAwemeDetailResponseShape() {
        val body = """
            {
              "status_code": 0,
              "aweme_detail": {
                "aweme_id": "$workId",
                "aweme_type": 68,
                "desc": "photo post using image_post_info",
                "author": {"nickname": "creator"},
                "image_post_info": {
                  "images": [
                    {"url_list": ["https://cdn.example.org/note-photo-1.jpg"]},
                    {"download_url_list": ["https://cdn.example.org/note-photo-2.jpg"]}
                  ]
                }
              }
            }
        """.trimIndent()

        assertTrue(DouyinNativeParser.isValidDetailPayload(body, workId))
    }

    @Test
    fun acceptsGalleryPayloadWithNestedImagePostInfoImageList() {
        val body = """
            {
              "status_code": 0,
              "aweme_detail": {
                "aweme_id": "$workId",
                "aweme_type": 68,
                "desc": "gallery image_list",
                "image_post_info": {
                  "image_list": [
                    {"display_image": {"url_list": ["https://cdn.example.org/gallery-1.webp"]}},
                    {"download_url_list": ["https://cdn.example.org/gallery-2.jpg"]}
                  ]
                }
              }
            }
        """.trimIndent()

        assertTrue(DouyinNativeParser.isValidDetailPayload(body, workId))
    }

    @Test
    fun rejectsGalleryMetadataWhenNoDirectMediaUrlExists() {
        val body = """
            {
              "status_code": 0,
              "aweme_detail": {
                "aweme_id": "$workId",
                "aweme_type": 68,
                "desc": "gallery without public resource address",
                "image_post_info": {"images": [{"clip_type": 5}]}
              }
            }
        """.trimIndent()

        assertFalse(DouyinNativeParser.isValidDetailPayload(body, workId))
    }

    @Test
    fun rejectsMalformedAwemeIdWhenBuildingEndpoints() {
        assertTrue(runCatching {
            DouyinNativeParser.buildWebDetailUrl("not-an-id")
        }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching {
            DouyinNativeParser.buildItemInfoUrl("not-an-id")
        }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun ignoresTextWithoutKnownAwemeIdShape() {
        assertEquals(null, DouyinNativeParser.extractAwemeIdFromText("没有作品编号的普通分享说明"))
    }
}
