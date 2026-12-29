package com.linksaver.app.download

import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadHttpErrorsTest {
    @Test
    fun explainsPermissionDeniedWithoutSuggestingBypass() {
        val message = DownloadHttpErrors.message(403)
        assertTrue(message.contains("不允许外部保存"))
        assertTrue(message.contains("不会绕过作者下载权限"))
    }

    @Test
    fun explainsExpiredMediaAddress() {
        assertTrue(DownloadHttpErrors.message(404).contains("重新解析"))
        assertTrue(DownloadHttpErrors.message(410).contains("已过期"))
    }

    @Test
    fun explainsRateLimit() {
        assertTrue(DownloadHttpErrors.message(429).contains("过于频繁"))
    }

    @Test
    fun stripsHtmlErrorBodies() {
        val message = DownloadHttpErrors.message(403, "<html><body>private response</body></html>")
        assertTrue(!message.contains("<html>"))
        assertTrue(!message.contains("private response"))
    }
}
