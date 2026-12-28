package com.linksaver.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LinkAnalyzerTest {
    @Test fun extractsDouyinShortLinkBeforeChineseSuffix() {
        val text = "复制打开抖音 https://v.douyin.com/4nWBIUK9gc4/点击链接打开应用；看看作品"
        assertEquals("https://v.douyin.com/4nWBIUK9gc4/", LinkAnalyzer.extractUrl(text))
    }

    @Test fun extractsThePreviouslyReportedDouyinShareText() {
        val text = "#在抖音，记录美好生活#是你的心里有鬼～！\n" +
            "#我不信你不惭愧 #我来开唱 #青年创作者成长计划" +
            "https://v.douyin.com/d3AooCfSjEc/点击链接打开应用；或复制这条信息"
        assertEquals("https://v.douyin.com/d3AooCfSjEc/", LinkAnalyzer.extractUrl(text))
    }

    @Test fun recognizesDouyinShareLink() {
        val result = LinkAnalyzer.analyze("复制打开抖音 https://v.douyin.com/4nWBIUK9gc4/ 点击打开")
        assertEquals(LinkType.PLATFORM_SHARE, result.type)
        assertEquals(Platform.DOUYIN, result.platform)
    }

    @Test fun recognizesAllFivePlatformDomains() {
        assertEquals(Platform.DOUYIN, LinkAnalyzer.analyze("https://v.douyin.com/example/").platform)
        assertEquals(Platform.XIAOHONGSHU, LinkAnalyzer.analyze("https://www.xiaohongshu.com/explore/example").platform)
        assertEquals(Platform.BILIBILI, LinkAnalyzer.analyze("https://b23.tv/example").platform)
        assertEquals(Platform.WEIBO, LinkAnalyzer.analyze("https://weibo.com/example").platform)
        assertEquals(Platform.KUAISHOU, LinkAnalyzer.analyze("https://v.kuaishou.com/example").platform)
    }

    @Test fun extractsUrlWithChineseTextImmediatelyAfterTrailingSlash() {
        val text = "#抖音# https://v.douyin.com/4nWBIUK9gc4/点击链接打开应用；复制打开"
        assertEquals("https://v.douyin.com/4nWBIUK9gc4/", LinkAnalyzer.extractUrl(text))
    }

    @Test fun recognizesDirectMp4() {
        val result = LinkAnalyzer.analyze("https://cdn.example.org/video/test.mp4?token=abc")
        assertEquals(LinkType.DIRECT_MEDIA, result.type)
        assertEquals(MediaKind.VIDEO, result.directKind)
    }

    @Test fun rejectsPlainHttp() {
        val result = LinkAnalyzer.analyze("http://example.org/test.mp4")
        assertEquals(LinkType.INVALID, result.type)
    }

    @Test fun emptyInputIsHandled() {
        val result = LinkAnalyzer.analyze("  ")
        assertEquals(LinkType.EMPTY, result.type)
        assertNull(result.url)
    }
}
