package com.linksaver.app.parser

import android.annotation.SuppressLint
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import com.linksaver.app.domain.LinkAnalyzer
import com.linksaver.app.domain.MediaCandidate
import com.linksaver.app.domain.MediaKind
import com.linksaver.app.domain.Platform
import com.linksaver.app.download.DownloadRepository
import org.json.JSONObject
import java.net.URI

/**
 * Uses HelloTik's own first-party parser UI inside the Android app.
 *
 * The user still presses HelloTik's visible Parse button. We do not call its
 * undocumented API directly, synthesize anti-bot tickets, or bypass challenges.
 * Direct media downloads are handed to Android DownloadManager with the HelloTik
 * page as Referer and the active WebView user agent/cookies.
 */
class HelloTikWebActivity : ComponentActivity() {
    private lateinit var webView: WebView
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var downloads: DownloadRepository
    private lateinit var resultsPanel: LinearLayout
    private lateinit var resultsScroll: ScrollView
    @Volatile private var currentPageUrl: String = ""
    private var pageUrl: String = "https://www.hellotik.app/zh/douyin"
    private var shareUrl: String = ""
    private var currentPlatform: Platform? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        downloads = DownloadRepository(applicationContext)

        shareUrl = intent.getStringExtra(EXTRA_SHARE_URL).orEmpty()
        if (shareUrl.isBlank()) {
            shareUrl = LinkAnalyzer.extractUrl(intent.getStringExtra(EXTRA_SHARE_TEXT).orEmpty()).orEmpty()
        }
        if (shareUrl.isBlank()) {
            Toast.makeText(this, "没有识别到有效分享链接", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        currentPlatform = runCatching { LinkAnalyzer.analyze(shareUrl).platform }.getOrNull()
        pageUrl = parserPage(currentPlatform)

        createScreen()
        configureWebView()

        // Keep the site-created session. Clearing cookies/storage on every parse can
        // invalidate its short-lived ticket and anti-abuse state.
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        status.text = "正在打开 HelloTik，分享链接会自动填入。请在页面中点击“解析视频”。"
        webView.loadUrl(pageUrl)
    }

    private fun createScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
        }

        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setBackgroundColor(Color.WHITE)
        }
        val title = TextView(this).apply {
            text = "HelloTik 解析"
            textSize = 18f
            setTextColor(Color.rgb(28, 44, 39))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val back = Button(this).apply {
            text = "返回"
            setOnClickListener { finish() }
        }
        toolbar.addView(title)
        toolbar.addView(back)

        status = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.rgb(82, 102, 95))
            setPadding(dp(16), dp(8), dp(16), dp(8))
            text = "正在打开解析页面…"
        }
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            visibility = ProgressBar.GONE
        }

        webView = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        resultsPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setBackgroundColor(Color.rgb(245, 248, 247))
        }
        resultsScroll = ScrollView(this).apply {
            visibility = ViewGroup.GONE
            isFillViewport = true
            addView(resultsPanel)
        }

        root.addView(toolbar)
        root.addView(status)
        root.addView(progress, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(3)
        ))
        root.addView(webView)
        root.addView(resultsScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(200)
        ))
        setContentView(root)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadsImagesAutomatically = true
            javaScriptCanOpenWindowsAutomatically = false
            mediaPlaybackRequiresUserGesture = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            userAgentString = WebSettings.getDefaultUserAgent(this@HelloTikWebActivity)
        }
        webView.addJavascriptInterface(ParseBridge(), "LinkSaverBridge")
        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progress.visibility = if (newProgress in 1..99) ProgressBar.VISIBLE else ProgressBar.GONE
                status.text = when {
                    newProgress >= 100 -> "页面已加载。链接已尝试自动填入，请点击网页中的解析按钮。"
                    else -> "正在加载 HelloTik（$newProgress%）…"
                }
            }
        }
        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                currentPageUrl = url
            }

            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                currentPageUrl = url
                installParseResponseHook()
                // Prefill the site's own input. The user still taps the site's Parse
                // button so its normal browser-side ticket/session logic is preserved.
                prefillShareUrl()
                // Some front ends mount their input shortly after DOM load.
                webView.postDelayed({ if (!isFinishing) prefillShareUrl() }, 700)
                status.text = "链接已填入（如输入框未显示，请手动粘贴），点击网页中的“解析视频”。"
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                if (!uri.scheme.equals("https", true)) return true

                val pathAndQuery = (uri.path.orEmpty() + "?" + uri.query.orEmpty()).lowercase()
                val extension = uri.path.orEmpty().substringAfterLast('.', "").lowercase()
                val directMedia = extension in setOf(
                    "mp4", "m4v", "mov", "webm", "mp3", "m4a", "aac",
                    "ogg", "opus", "wav", "flac", "jpg", "jpeg", "png",
                    "webp", "gif", "avif"
                ) || pathAndQuery.contains("download=true")

                if (directMedia) {
                    val mime = when (extension) {
                        "mp4", "m4v" -> "video/mp4"
                        "mov" -> "video/quicktime"
                        "webm" -> "video/webm"
                        "mp3" -> "audio/mpeg"
                        "m4a" -> "audio/mp4"
                        "aac" -> "audio/aac"
                        "ogg", "opus" -> "audio/ogg"
                        "jpg", "jpeg" -> "image/jpeg"
                        "png" -> "image/png"
                        "webp" -> "image/webp"
                        "gif" -> "image/gif"
                        "avif" -> "image/avif"
                        else -> "application/octet-stream"
                    }
                    enqueueWebDownload(
                        uri.toString(),
                        webView.settings.userAgentString,
                        null,
                        mime
                    )
                    return true
                }

                // Keep HTTPS page navigation in the same in-app WebView. Non-HTTPS
                // navigation is blocked; media downloads are intercepted above.
                return false
            }
        }

        webView.setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            enqueueWebDownload(url, userAgent, contentDisposition, mimeType)
        })
    }

    /**
     * Observe only the response to HelloTik's own parse request after the user clicks
     * the page's Parse button. The request itself, its ticket and its anti-bot checks
     * remain entirely inside the original webpage.
     */
    private fun installParseResponseHook() {
        val script = """
            (function(){
              if (window.__linkSaverParseHookInstalled) return;
              window.__linkSaverParseHookInstalled = true;
              function isParseUrl(value) {
                try {
                  const u = new URL(String(value || ''), location.href);
                  return u.origin === location.origin && /\/api\/parse\/?$/i.test(u.pathname);
                } catch(e) { return false; }
              }
              function deliver(url, body, status) {
                try {
                  if (body && body.length <= 5000000 && window.LinkSaverBridge) {
                    const absoluteUrl = new URL(String(url || ''), location.href).toString();
                    window.LinkSaverBridge.onParseResponse(absoluteUrl, String(body), Number(status || 0));
                  }
                } catch(e) {}
              }

              // DOM fallback: after the user completes HelloTik's visible parse action,
              // collect only actual media elements and explicit download links exposed
              // by the rendered result page. This covers front-end changes where the
              // response hook cannot recognize the request.
              let parseRequested = false;
              function scanRenderedResults() {
                if (!parseRequested) return;
                try {
                  const result = { videos: [], pics: [], audio: [] };
                  const seen = new Set();
                  function add(bucket, value) {
                    try {
                      const u = new URL(String(value || ''), location.href);
                      if (!/^https?:$/.test(u.protocol)) return;
                      if (u.hostname === location.hostname) return;
                      const url = u.toString();
                      if (!seen.has(url)) { seen.add(url); result[bucket].push(url); }
                    } catch(e) {}
                  }
                  document.querySelectorAll('video').forEach(el => {
                    add('videos', el.currentSrc || el.src);
                    el.querySelectorAll('source[src]').forEach(s => add('videos', s.src));
                  });
                  document.querySelectorAll('audio').forEach(el => {
                    add('audio', el.currentSrc || el.src);
                    el.querySelectorAll('source[src]').forEach(s => add('audio', s.src));
                  });
                  document.querySelectorAll('a[href]').forEach(a => {
                    const href = a.href || '';
                    const text = ((a.innerText || '') + ' ' + (a.getAttribute('aria-label') || '') + ' ' + (a.download || '')).toLowerCase();
                    if (!/^https?:/.test(href)) return;
                    if (/\.(mp4|m4v|mov|webm)(?:$|[?#])/i.test(href) || /video|视频/.test(text)) add('videos', href);
                    else if (/\.(mp3|m4a|aac|ogg|opus|wav|flac)(?:$|[?#])/i.test(href) || /audio|music|音频/.test(text)) add('audio', href);
                    else if (/\.(jpg|jpeg|png|webp|gif|avif)(?:$|[?#])/i.test(href) && (a.hasAttribute('download') || /download|下载|保存/.test(text))) add('pics', href);
                  });
                  document.querySelectorAll('img[src]').forEach(img => {
                    const w = img.naturalWidth || img.width || 0;
                    const h = img.naturalHeight || img.height || 0;
                    const alt = ((img.alt || '') + ' ' + (img.title || '')).toLowerCase();
                    if (w >= 120 && h >= 120 && !/logo|avatar|icon|banner|广告/.test(alt)) add('pics', img.currentSrc || img.src);
                  });
                  const count = result.videos.length + result.pics.length + result.audio.length;
                  if (!count) return;
                  const serialized = JSON.stringify(result);
                  if (serialized !== window.__linkSaverLastDomResult) {
                    window.__linkSaverLastDomResult = serialized;
                    if (window.LinkSaverBridge) window.LinkSaverBridge.onDomResults(serialized);
                  }
                } catch(e) {}
              }
              let domScanTimer = 0;
              const scheduleDomScan = function() {
                clearTimeout(domScanTimer);
                domScanTimer = setTimeout(scanRenderedResults, 900);
              };
              if (document.documentElement && !window.__linkSaverDomObserver) {
                window.__linkSaverDomObserver = new MutationObserver(scheduleDomScan);
                window.__linkSaverDomObserver.observe(document.documentElement, {childList:true, subtree:true, attributes:true});
              }
              document.addEventListener('click', function(event) {
                const target = event.target && event.target.closest ? event.target.closest('button,[role="button"],input[type="submit"]') : null;
                if (target && /parse|解析/i.test((target.innerText || '') + ' ' + (target.value || ''))) {
                  parseRequested = true;
                  setTimeout(scanRenderedResults, 1200);
                  setTimeout(scanRenderedResults, 3000);
                  setTimeout(scanRenderedResults, 6000);
                }
              }, true);
              setTimeout(scanRenderedResults, 1800);

              const oldFetch = window.fetch;
              if (oldFetch) {
                window.fetch = function() {
                  const args = arguments;
                  const requestUrl = args[0] && args[0].url ? args[0].url : args[0];
                  return oldFetch.apply(this, args).then(function(response) {
                    if (isParseUrl(requestUrl)) {
                      try {
                        const clone = response.clone();
                        clone.text().then(function(body) { deliver(requestUrl, body, response.status); }).catch(function(){});
                      } catch(e) {}
                    }
                    return response;
                  });
                };
              }
              const oldOpen = XMLHttpRequest.prototype.open;
              XMLHttpRequest.prototype.open = function(method, url) {
                this.__linkSaverUrl = String(url || '');
                return oldOpen.apply(this, arguments);
              };
              const oldSend = XMLHttpRequest.prototype.send;
              XMLHttpRequest.prototype.send = function() {
                if (isParseUrl(this.__linkSaverUrl)) {
                  const xhr = this;
                  xhr.addEventListener('load', function() {
                    try {
                      const body = xhr.responseType === 'json'
                        ? JSON.stringify(xhr.response)
                        : (xhr.responseText || '');
                      deliver(xhr.__linkSaverUrl, body, xhr.status);
                    } catch(e) {}
                  });
                }
                return oldSend.apply(this, arguments);
              };
            })();
        """.trimIndent()
        webView.evaluateJavascript(script, null)
    }

    inner class ParseBridge {
        @JavascriptInterface
        fun onDomResults(body: String) {
            if (body.length > 5_000_000 || !currentPageUrl.contains("hellotik.app", ignoreCase = true)) return
            val items = HelloTikResultExtractor.extract(body, "https://www.hellotik.app/", currentPlatform)
            if (items.isEmpty()) return
            runOnUiThread {
                showNativeDownloadOptions(items)
                status.text = "已从 HelloTik 网页结果区提取：视频 ${items.count { it.kind == MediaKind.VIDEO }} 项，图片 ${items.count { it.kind == MediaKind.IMAGE }} 项，音频 ${items.count { it.kind == MediaKind.AUDIO }} 项。"
            }
        }

        @JavascriptInterface
        fun onParseResponse(url: String, body: String, httpStatus: Int) {
            val parseHost = runCatching { URI(url).host.orEmpty().lowercase() }.getOrDefault("")
            val parsePath = runCatching { URI(url).path.orEmpty() }.getOrDefault("")
            if (!(parseHost == "www.hellotik.app" || parseHost == "hellotik.app") || parsePath.trimEnd('/') != "/api/parse") return
            if (!currentPageUrl.contains("hellotik.app", ignoreCase = true)) return
            if (body.length > 5_000_000 || httpStatus !in 200..299) {
                runOnUiThread { status.text = "HelloTik 解析请求返回 HTTP $httpStatus，未提取下载选项。" }
                return
            }
            val items = HelloTikResultExtractor.extract(body, "https://www.hellotik.app/", currentPlatform)
            runOnUiThread {
                if (items.isEmpty()) {
                    status.text = "已收到 HelloTik 解析响应，但没有识别到可直接下载的媒体地址。可能是图片/视频流或响应结构发生变化。"
                    return@runOnUiThread
                }
                showNativeDownloadOptions(items)
                status.text = "已读取 HelloTik 解析结果：视频 ${items.count { it.kind == MediaKind.VIDEO }} 项，图片 ${items.count { it.kind == MediaKind.IMAGE }} 项，音频 ${items.count { it.kind == MediaKind.AUDIO }} 项。"
            }
        }
    }

    private fun showNativeDownloadOptions(items: List<MediaCandidate>) {
        resultsPanel.removeAllViews()
        resultsPanel.visibility = ViewGroup.VISIBLE
        resultsScroll.visibility = ViewGroup.VISIBLE

        val heading = TextView(this).apply {
            text = "LinkSaver 下载选项 · " + (currentPlatform?.label ?: "媒体")
            textSize = 13f
            setTextColor(Color.rgb(28, 44, 39))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        resultsPanel.addView(heading)

        items.forEachIndexed { index, candidate ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(5), 0, dp(5))
            }
            val kind = when (candidate.kind) {
                MediaKind.VIDEO -> "视频"
                MediaKind.IMAGE -> "图片"
                MediaKind.AUDIO -> "音频"
                MediaKind.UNKNOWN -> "媒体"
            }
            val detail = buildList {
                if (candidate.width != null && candidate.height != null) add("${candidate.width}×${candidate.height}")
                candidate.bitrateKbps?.let { add("$it kbps") }
            }.joinToString(" · ")
            val label = TextView(this).apply {
                text = if (detail.isBlank()) "$kind ${index + 1}" else "$kind ${index + 1} · $detail"
                textSize = 12f
                setTextColor(Color.rgb(55, 70, 65))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val button = Button(this).apply {
                text = "下载"
                setOnClickListener {
                    runCatching {
                        downloads.enqueue(
                            candidate = candidate,
                            pageReferer = "https://www.hellotik.app/",
                            userAgentOverride = webView.settings.userAgentString
                        )
                    }.onSuccess {
                        status.text = "已加入 LinkSaver 内置下载队列，可返回「下载」页查看进度。"
                        Toast.makeText(this@HelloTikWebActivity, "已加入下载队列", Toast.LENGTH_SHORT).show()
                    }.onFailure {
                        status.text = "下载任务创建失败：${it.message}"
                        Toast.makeText(this@HelloTikWebActivity, "下载任务创建失败：${it.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
            row.addView(label)
            row.addView(button)
            resultsPanel.addView(row)
        }
    }

    private fun prefillShareUrl() {
        val encoded = JSONObject.quote(shareUrl)
        val script = """
            (function(){
              const value = $encoded;
              const fields = Array.from(document.querySelectorAll('input,textarea'));
              const input = fields.find(el => /链接|视频|粘贴/i.test((el.placeholder||'') + ' ' + (el.getAttribute('aria-label')||'')))
                           || fields.find(el => !el.disabled && el.type !== 'hidden');
              if (!input) return 'input-not-found';
              const proto = input.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
              const setter = Object.getOwnPropertyDescriptor(proto, 'value')?.set;
              if (setter) setter.call(input, value); else input.value = value;
              input.dispatchEvent(new InputEvent('input', {bubbles:true, inputType:'insertText', data:value}));
              input.dispatchEvent(new Event('change', {bubbles:true}));
              return 'filled';
            })();
        """.trimIndent()
        webView.evaluateJavascript(script) { result ->
            if (result == "\"input-not-found\"") {
                status.text = "页面已打开。请将分享链接粘贴到 HelloTik 输入框，再点击“解析视频”。"
            }
        }
    }

    private fun enqueueWebDownload(
        rawUrl: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?
    ) {
        val uri = runCatching { URI(rawUrl) }.getOrNull()
        if (uri == null || !uri.scheme.equals("https", true) || uri.host.isNullOrBlank()) {
            status.text = "页面返回的下载地址不是可直接下载的 HTTPS 文件：${uri?.scheme ?: "无效地址"}"
            return
        }

        // The documented HelloTik download flow sends the site's root URL as Referer.
        val referer = "https://www.hellotik.app/"
        runCatching {
            downloads.enqueueWebResult(
                url = rawUrl,
                mimeType = mimeType,
                contentDisposition = contentDisposition,
                referer = referer,
                userAgent = userAgent
            )
        }.onSuccess {
            status.text = "下载任务已交给 LinkSaver 内置下载引擎，返回「下载」页可查看进度。"
            Toast.makeText(this, "已加入下载队列", Toast.LENGTH_SHORT).show()
        }.onFailure {
            status.text = "创建下载任务失败：${it.message}"
            Toast.makeText(this, "下载任务创建失败：${it.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun parserPage(platform: Platform?): String {
        val path = when (platform) {
            Platform.DOUYIN -> "/zh/douyin"
            Platform.XIAOHONGSHU -> "/zh/rednote"
            Platform.KUAISHOU -> "/zh/kuaishou"
            Platform.BILIBILI, Platform.WEIBO, null -> "/zh"
        }
        return "https://www.hellotik.app$path"
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        if (::webView.isInitialized) {
            runCatching {
                webView.stopLoading()
                webView.loadUrl("about:blank")
                webView.destroy()
            }
        }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_SHARE_URL = "hellotik_share_url"
        const val EXTRA_SHARE_TEXT = "hellotik_share_text"
    }
}
