package com.linksaver.app.download

/**
 * Human-readable explanations for media-server failures.
 * Permission errors are deliberately surfaced, not bypassed.
 */
internal object DownloadHttpErrors {
    fun message(status: Int, serverDetail: String? = null): String {
        val base = when (status) {
            401 -> "媒体源要求登录或授权（HTTP 401）。请使用你有权访问且允许保存的作品。"
            403 -> "媒体源拒绝访问（HTTP 403）。可能是链接临时鉴权失败，或作品不允许外部保存。请确认作品允许下载后重新解析；LinkSaver 不会绕过作者下载权限。"
            404, 410 -> "媒体地址已过期或资源不存在（HTTP $status）。请重新解析作品后再试。"
            429 -> "媒体源请求过于频繁（HTTP 429）。请稍后再试。"
            in 500..599 -> "媒体服务器暂时不可用（HTTP $status）。请稍后重试。"
            else -> "媒体服务器返回 HTTP $status。"
        }
        val rawDetail = serverDetail?.trim()
        val isStructuredResponse = rawDetail?.let {
            it.startsWith("<") || it.startsWith("{") || it.startsWith("[") ||
                it.contains("<html", ignoreCase = true) || it.contains("</")
        } ?: false
        val safeDetail = rawDetail
            ?.takeUnless { isStructuredResponse }
            ?.replace(Regex("\\s+"), " ")
            ?.takeIf { it.isNotBlank() }
            ?.take(120)
        return if (safeDetail == null) base else "$base（源站信息：$safeDetail）"
    }
}
