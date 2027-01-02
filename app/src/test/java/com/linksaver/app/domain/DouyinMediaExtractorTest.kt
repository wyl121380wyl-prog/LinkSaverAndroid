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
    fun keepsAlternatePlaybackHostsAsFallbacksForTheSameQuality() {
        val payload = """
            {
              "aweme_detail": {
                "video": {
                  "bit_rate": [
                    {
                      "bit_rate": 4200000,
                      "play_addr": {
                        "url_list": [
                          "https://cdn-a.example.org/video.mp4",
                          "https://cdn-b.example.org/video.mp4"
                        ]
                      }
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val candidates = DouyinMediaExtractor.fromPayload(payload)

        assertEquals(1, candidates.size)
        assertEquals("https://cdn-a.example.org/video.mp4", candidates.single().url)
        assertEquals(listOf("https://cdn-b.example.org/video.mp4"), candidates.single().fallbackUrls)
    }

    @Test
    fun canPromoteAWorkingMirrorAndKeepRemainingDownloadFallbacks() {
        val candidate = MediaCandidate(
            url = "https://cdn-a.example.org/video.mp4",
            kind = MediaKind.VIDEO,
            sourceField = "douyin.bit_rate.play_addr",
            fallbackUrls = listOf(
                "https://cdn-b.example.org/video.mp4",
                "https://cdn-c.example.org/video.mp4"
            )
        )

        val promoted = candidate.withPrimaryUrl("https://cdn-b.example.org/video.mp4")!!

        assertEquals("https://cdn-b.example.org/video.mp4", promoted.url)
        assertEquals(
            listOf(
                "https://cdn-a.example.org/video.mp4",
                "https://cdn-c.example.org/video.mp4"
            ),
            promoted.fallbackUrls
        )
        assertEquals(
            listOf(
                "https://cdn-a.example.org/video.mp4",
                "https://cdn-b.example.org/video.mp4",
                "https://cdn-c.example.org/video.mp4"
            ),
            candidate.urlsInPriorityOrder
        )
    }

    @Test
    fun serializesFallbackUrlsWithMediaCandidates() {
        val candidate = MediaCandidate(
            url = "https://cdn-a.example.org/photo.jpg",
            kind = MediaKind.IMAGE,
            sourceField = "douyin.images[0]",
            fallbackUrls = listOf("https://cdn-b.example.org/photo.jpg")
        )

        val restored = MediaCandidate.fromJson(candidate.toJson())!!

        assertEquals(candidate.url, restored.url)
        assertEquals(candidate.fallbackUrls, restored.fallbackUrls)
    }

    @Test
    fun extractsPlayAddrSrcAndAlternateCodecPlaybackFields() {
        val payload = """
            {
              "aweme_detail": {
                "video": {
                  "bit_rate": [
                    {
                      "bit_rate": 5200000,
                      "playAddr": [
                        {"src": "https://cdn.example.org/playaddr-src.mp4?watermark=0"}
                      ]
                    },
                    {
                      "bit_rate": 4800000,
                      "play_addr_h264": {
                        "url_list": ["https://cdn.example.org/h264.mp4?watermark=0"]
                      }
                    },
                    {
                      "bit_rate": 4300000,
                      "play_addr_bytevc1": {
                        "url_list": ["https://cdn.example.org/bytevc1.mp4"]
                      }
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val candidates = DouyinMediaExtractor.fromPayload(payload)
        val byUrl = candidates.associateBy { it.url }

        assertEquals(3, candidates.size)
        assertTrue(byUrl.containsKey("https://cdn.example.org/playaddr-src.mp4?watermark=0"))
        assertTrue(byUrl.containsKey("https://cdn.example.org/h264.mp4?watermark=0"))
        assertTrue(byUrl.containsKey("https://cdn.example.org/bytevc1.mp4"))
        assertEquals(
            "douyin.bit_rate.playAddr",
            byUrl.getValue("https://cdn.example.org/playaddr-src.mp4?watermark=0").sourceField
        )
        assertEquals(
            "douyin.bit_rate.play_addr_h264",
            byUrl.getValue("https://cdn.example.org/h264.mp4?watermark=0").sourceField
        )
    }

    @Test
    fun extractsDirectSsrVideoInfoResItemListWorkObject() {
        val payload = """
            {
              "loaderData": {
                "video_(id)/page": {
                  "videoInfoRes": {
                    "item_list": [
                      {
                        "aweme_id": "123456789",
                        "desc": "SSR work title",
                        "author": {"nickname": "SSR author"},
                        "video": {
                          "width": 1080,
                          "height": 1920,
                          "bit_rate": [
                            {
                              "bit_rate": 4500000,
                              "play_addr": {
                                "url_list": ["https://cdn.example.org/ssr-clean.mp4?watermark=0"]
                              }
                            }
                          ]
                        }
                      }
                    ]
                  }
                }
              }
            }
        """.trimIndent()

        val candidates = DouyinMediaExtractor.fromPayload(payload)
        val metadata = DouyinMediaExtractor.metadataFromPayload(payload)!!

        assertEquals(1, candidates.size)
        assertEquals("https://cdn.example.org/ssr-clean.mp4?watermark=0", candidates.single().url)
        assertEquals(WatermarkStatus.PLATFORM_MARKED_CLEAR, candidates.single().watermark)
        assertEquals("SSR work title", metadata.getString("title"))
        assertEquals("SSR author", metadata.getString("author"))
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
        assertEquals("douyin.bit_rate.playApi", candidates.first().sourceField)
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
    fun extractsPublicMusicPlayUrlAsSeparateAudioCandidate() {
        val payload = """
            {
              "aweme_detail": {
                "desc": "Sample work",
                "author": {"nickname": "Creator"},
                "video": {
                  "duration": 15300,
                  "play_addr": {"url_list": ["https://cdn.example.org/video.mp4"]}
                },
                "music": {
                  "play_url": {"url_list": ["https://cdn.example.org/soundtrack.mp3"]}
                }
              }
            }
        """.trimIndent()

        val candidates = DouyinMediaExtractor.fromPayload(payload)
        val audio = candidates.single { it.kind == MediaKind.AUDIO }

        assertEquals("https://cdn.example.org/soundtrack.mp3", audio.url)
        assertEquals(".mp3", audio.fileExtension)
        assertEquals("audio/mpeg", audio.mimeType)
    }

    @Test
    fun extractsWorkTitleAuthorDurationAndCoverFromDetailJson() {
        val payload = """
            {
              "aweme_detail": {
                "desc": "A test title",
                "author": {"nickname": "Test Creator"},
                "video": {
                  "duration": 15300,
                  "cover": {"url_list": ["https://cdn.example.org/cover.jpg"]}
                }
              }
            }
        """.trimIndent()

        val info = DouyinMediaExtractor.metadataFromPayload(payload)!!

        assertEquals("A test title", info.getString("title"))
        assertEquals("Test Creator", info.getString("author"))
        assertEquals(15300L, info.getLong("durationMs"))
        assertEquals("https://cdn.example.org/cover.jpg", info.getString("coverUrl"))
    }

    @Test
    fun marksKnownWatermarkUrlMarkersButDoesNotAssumeCleanFromMissingMarker() {
        val payload = """
            {
              "aweme_detail": {
                "video": {
                  "bit_rate": [
                    {
                      "bit_rate": 5000000,
                      "play_addr": {"url_list": ["https://cdn.example.org/playwm/video.mp4"]}
                    },
                    {
                      "bit_rate": 4200000,
                      "play_addr": {"url_list": ["https://cdn.example.org/video.mp4?watermark=0"]}
                    },
                    {
                      "bit_rate": 3000000,
                      "play_addr": {"url_list": ["https://cdn.example.org/unknown.mp4"]}
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val candidates = DouyinMediaExtractor.fromPayload(payload).associateBy { it.url }

        assertEquals(
            WatermarkStatus.PLATFORM_MARKED_WATERMARKED,
            candidates.getValue("https://cdn.example.org/playwm/video.mp4").watermark
        )
        assertEquals(
            WatermarkStatus.PLATFORM_MARKED_CLEAR,
            candidates.getValue("https://cdn.example.org/video.mp4?watermark=0").watermark
        )
        assertEquals(
            WatermarkStatus.UNKNOWN,
            candidates.getValue("https://cdn.example.org/unknown.mp4").watermark
        )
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
    fun extractsImageOnlyDouyinPhotoPostWithoutVideoNode() {
        val payload = """
            {
              "aweme_detail": {
                "aweme_id": "7724639445991925369",
                "desc": "我有一身倔犟的脾气",
                "author": {"nickname": "zzz."},
                "images": [
                  {
                    "width": 1080,
                    "height": 1440,
                    "url_list": ["https://cdn.example.org/photo-1.jpg?image=1"],
                    "download_url_list": ["https://cdn.example.org/photo-1-download.jpg?token=public"]
                  },
                  {
                    "width": 1080,
                    "height": 1440,
                    "url_list": ["https://cdn.example.org/photo-2.webp"]
                  }
                ]
              }
            }
        """.trimIndent()

        val candidates = DouyinMediaExtractor.fromPayload(payload)
        val metadata = DouyinMediaExtractor.metadataFromPayload(payload)!!

        assertEquals(2, candidates.size)
        assertTrue(candidates.all { it.kind == MediaKind.IMAGE })
        assertEquals("https://cdn.example.org/photo-1.jpg?image=1", candidates[0].url)
        assertTrue(candidates[0].fallbackUrls.isEmpty())
        assertEquals(WatermarkStatus.UNKNOWN, candidates[0].watermark)
        assertEquals(".jpg", candidates[0].fileExtension)
        assertEquals("https://cdn.example.org/photo-2.webp", candidates[1].url)
        assertEquals("我有一身倔犟的脾气", metadata.getString("title"))
        assertEquals("https://cdn.example.org/photo-1.jpg?image=1", metadata.getString("coverUrl"))
    }

    @Test
    fun usesDownloadUrlListOnlyWhenNoPublicImageUrlExistsAndMarksItWatermarked() {
        val payload = """
            {
              "aweme_detail": {
                "aweme_type": 68,
                "images": [
                  {
                    "download_url_list": ["https://cdn.example.org/download-only.jpg"]
                  }
                ]
              }
            }
        """.trimIndent()

        val candidate = DouyinMediaExtractor.fromPayload(payload).single()

        assertEquals("https://cdn.example.org/download-only.jpg", candidate.url)
        assertEquals(
            WatermarkStatus.PLATFORM_MARKED_WATERMARKED,
            candidate.watermark
        )
        assertEquals("douyin.images[0].download_url_list", candidate.sourceField)
    }

    @Test
    fun prefersExplicitlyClearImageMirrorOverWatermarkedPreviewMirror() {
        val payload = """
            {
              "aweme_detail": {
                "images": [
                  {
                    "url_list": [
                      "https://cdn.example.org/preview.jpg?watermark=1",
                      "https://cdn.example.org/original.jpg?watermark=0"
                    ]
                  }
                ]
              }
            }
        """.trimIndent()

        val candidate = DouyinMediaExtractor.fromPayload(payload).single()

        assertEquals("https://cdn.example.org/original.jpg?watermark=0", candidate.url)
        assertEquals(
            WatermarkStatus.PLATFORM_MARKED_CLEAR,
            candidate.watermark
        )
    }

    @Test
    fun detectsPhotoWorkFromGalleryFieldsEvenWhenNoVideoNodeExists() {
        val photoPayload = """
            {
              "aweme_detail": {
                "aweme_type": 68,
                "image_post_info": {"image_list": [{"url_list": ["https://cdn.example.org/a.jpg"]}]}
              }
            }
        """.trimIndent()
        val videoPayload = """
            {
              "aweme_detail": {
                "aweme_type": 0,
                "video": {"play_addr": {"url_list": ["https://cdn.example.org/a.mp4"]}}
              }
            }
        """.trimIndent()

        assertTrue(DouyinMediaExtractor.isPhotoWork(photoPayload))
        assertFalse(DouyinMediaExtractor.isPhotoWork(videoPayload))
    }

    @Test
    fun extractsDirectSsrImageOnlyWorkObject() {
        val payload = """
            {
              "loaderData": {
                "note_(id)/page": {
                  "itemInfo": {
                    "aweme_id": "7724639445991925369",
                    "desc": "photo note",
                    "image_list": [
                      {"urlList": [{"url": "https://cdn.example.org/ssr-photo.png"}]}
                    ]
                  }
                }
              }
            }
        """.trimIndent()

        val candidates = DouyinMediaExtractor.fromPayload(payload)
        assertEquals(1, candidates.size)
        assertEquals(MediaKind.IMAGE, candidates.single().kind)
        assertEquals("https://cdn.example.org/ssr-photo.png", candidates.single().url)
    }



    @Test
    fun extractsLivePhotoFromAlternatePublicImageVideoFields() {
        val payload = """
            {
              "aweme_detail": {
                "aweme_id": "7724639445991925369",
                "images": [
                  {
                    "url_list": ["https://cdn.example.org/still-1.jpg"],
                    "clip_type": 5,
                    "video_play_addr": {
                      "url_list": ["https://cdn.example.org/live-alias-1.mp4"]
                    }
                  },
                  {
                    "url_list": ["https://cdn.example.org/still-2.jpg"],
                    "live_photo": {
                      "play_addr": {
                        "url_list": ["https://cdn.example.org/live-alias-2.mp4"]
                      }
                    }
                  },
                  {
                    "url_list": ["https://cdn.example.org/still-3.jpg"],
                    "videoPlayAddr": [
                      {"src": "https://cdn.example.org/live-alias-3.mp4"}
                    ]
                  }
                ],
                "video": {}
              }
            }
        """.trimIndent()

        val candidates = DouyinMediaExtractor.fromPayload(payload)
        val imageCandidates = candidates.filter { it.kind == MediaKind.IMAGE }
        val liveCandidates = candidates.filter { it.kind == MediaKind.VIDEO }

        assertEquals(3, imageCandidates.size)
        assertEquals(3, liveCandidates.size)
        assertTrue(liveCandidates.any { it.url == "https://cdn.example.org/live-alias-1.mp4" })
        assertTrue(liveCandidates.any { it.url == "https://cdn.example.org/live-alias-2.mp4" })
        assertTrue(liveCandidates.any { it.url == "https://cdn.example.org/live-alias-3.mp4" })
    }

    @Test
    fun extractsFullSizeImageUrlsFromDisplayAndOriginImageObjects() {
        val payload = """
            {
              "aweme_detail": {
                "images": [
                  {
                    "display_image": {"url_list": ["https://cdn.example.org/display.jpg"]},
                    "origin_image": {"url_list": ["https://cdn.example.org/original.jpg"]}
                  }
                ]
              }
            }
        """.trimIndent()

        val candidate = DouyinMediaExtractor.fromPayload(payload).single { it.kind == MediaKind.IMAGE }

        assertEquals("https://cdn.example.org/original.jpg", candidate.url)
        assertEquals(listOf("https://cdn.example.org/display.jpg"), candidate.fallbackUrls)
    }

    @Test
    fun extractsImagePostInfoImageListAndStringImageEntries() {
        val payload = """
            {
              "aweme_detail": {
                "aweme_id": "7724639445991925369",
                "aweme_type": 68,
                "desc": "slides gallery",
                "image_post_info": {
                  "image_list": [
                    {"url_list": ["https://cdn.example.org/slides-1.jpg"]},
                    "https://cdn.example.org/slides-2.jpg"
                  ]
                }
              }
            }
        """.trimIndent()

        val candidates = DouyinMediaExtractor.fromPayload(payload)
            .filter { it.kind == MediaKind.IMAGE }

        assertEquals(2, candidates.size)
        assertEquals("https://cdn.example.org/slides-1.jpg", candidates[0].url)
        assertEquals("https://cdn.example.org/slides-2.jpg", candidates[1].url)
    }

    @Test
    fun livePhotoUriKeepsDefaultAndQualityPlaybackFallbacks() {
        val payload = """
            {
              "aweme_detail": {
                "images": [
                  {
                    "url_list": ["https://cdn.example.org/still.jpg"],
                    "video": {
                      "play_addr": {"uri": "v0200livephoto123456"}
                    }
                  }
                ]
              }
            }
        """.trimIndent()

        val live = DouyinMediaExtractor.fromPayload(payload)
            .single { it.kind == MediaKind.VIDEO }

        assertTrue(live.url.contains("ratio=default"))
        assertEquals(3, live.fallbackUrls.size)
        assertTrue(live.fallbackUrls.any { it.contains("ratio=1080p") })
        assertTrue(live.fallbackUrls.any { it.contains("ratio=720p") })
        assertTrue(live.fallbackUrls.any { it.contains("ratio=480p") })
    }

    @Test
    fun extractsLivePhotoVideoNestedInsideImagePlayAddr() {
        val payload = """
            {
              "aweme_detail": {
                "aweme_id": "7724639445991925369",
                "desc": "Live Photo sample",
                "images": [
                  {
                    "url_list": ["https://cdn.example.org/still.jpg"],
                    "video": {
                      "duration": 3200,
                      "playAddr": [
                        {"src": "https://cdn.example.org/live-photo-v3.mp4"}
                      ]
                    }
                  }
                ],
                "music": {
                  "play_url": {
                    "url_list": ["https://cdn.example.org/soundtrack.mp3"]
                  }
                },
                "video": {}
              }
            }
        """.trimIndent()

        val candidates = DouyinMediaExtractor.fromPayload(payload)
        val nestedVideo = candidates.single {
            it.kind == MediaKind.VIDEO && it.sourceField.contains("images[0].video.playAddr")
        }
        val image = candidates.single { it.kind == MediaKind.IMAGE }
        val audio = candidates.single { it.kind == MediaKind.AUDIO }

        assertEquals("https://cdn.example.org/live-photo-v3.mp4", nestedVideo.url)
        assertEquals("https://cdn.example.org/still.jpg", image.url)
        assertEquals("https://cdn.example.org/soundtrack.mp3", audio.url)
    }

    @Test
    fun extractsLivePhotoVideoFromPlayAddrAndPlayAddrUrlList() {
        val payload = """
            {
              "aweme_detail": {
                "images": [
                  {
                    "url_list": ["https://cdn.example.org/still-1.jpg"],
                    "video": {
                      "play_addr": {
                        "url_list": ["https://cdn.example.org/live-1.mp4"]
                      }
                    }
                  },
                  {
                    "url_list": ["https://cdn.example.org/still-2.jpg"],
                    "video": {
                      "playApi": "https://cdn.example.org/live-2.mp4"
                    }
                  }
                ],
                "video": {}
              }
            }
        """.trimIndent()

        val candidates = DouyinMediaExtractor.fromPayload(payload)
            .filter { it.kind == MediaKind.VIDEO }

        assertEquals(2, candidates.size)
        assertTrue(candidates.any { it.url == "https://cdn.example.org/live-1.mp4" })
        assertTrue(candidates.any { it.url == "https://cdn.example.org/live-2.mp4" })
    }

    @Test
    fun buildsPlaybackEndpointFromLivePhotoPlayAddressUri() {
        val payload = """
            {
              "aweme_detail": {
                "images": [
                  {
                    "url_list": ["https://cdn.example.org/still.jpg"],
                    "video": {
                      "play_addr": {"uri": "v0200livephoto123456"}
                    }
                  }
                ],
                "video": {}
              }
            }
        """.trimIndent()

        val candidate = DouyinMediaExtractor.fromPayload(payload)
            .single { it.kind == MediaKind.VIDEO }

        assertTrue(candidate.url.startsWith("https://aweme.snssdk.com/aweme/v1/play/"))
        assertTrue(candidate.url.contains("video_id=v0200livephoto123456"))
        assertEquals("douyin.images[0].video.play_addr.uri", candidate.sourceField)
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

    @Test
    fun extractsImagesFromNestedImagePostInfoWrappers() {
        val payload = """
            {
              "aweme_detail": {
                "aweme_id": "7553109643430530319",
                "aweme_type": 68,
                "image_post_info": {
                  "image_data": {
                    "extra": {
                      "image_list_v2": [
                        {"origin_image": {"url_list": ["https://cdn.example.org/nested-original-1.jpg"]}},
                        {"display_image": {"url_list": ["https://cdn.example.org/nested-display-2.jpg"]}}
                      ]
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val candidates = DouyinMediaExtractor.fromPayload(payload)
            .filter { it.kind == MediaKind.IMAGE }

        assertEquals(2, candidates.size)
        assertTrue(candidates.any { it.url == "https://cdn.example.org/nested-original-1.jpg" })
        assertTrue(candidates.any { it.url == "https://cdn.example.org/nested-display-2.jpg" })
    }

    @Test
    fun extractsLivePhotoVideoFromAlternateMotionPhotoFieldNames() {
        val payload = """
            {
              "aweme_detail": {
                "aweme_id": "7553109643430530319",
                "aweme_type": 68,
                "image_post_info": {
                  "images": [
                    {
                      "origin_image": {"url_list": ["https://cdn.example.org/still.jpg"]},
                      "motion_photo": {
                        "play_addr": {"url_list": ["https://cdn.example.org/motion.mp4"]}
                      }
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val candidates = DouyinMediaExtractor.fromPayload(payload)

        assertTrue(candidates.any { it.kind == MediaKind.IMAGE && it.url.endsWith("still.jpg") })
        assertTrue(candidates.any { it.kind == MediaKind.VIDEO && it.url.endsWith("motion.mp4") })
    }
}
