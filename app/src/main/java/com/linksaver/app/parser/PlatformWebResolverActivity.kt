package com.linksaver.app.parser

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import com.linksaver.app.domain.CandidateExtractor
import com.linksaver.app.domain.DouyinMediaExtractor
import com.linksaver.app.domain.MediaCandidate
import com.linksaver.app.domain.Platform
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * Best-effort anonymous public-page resolver for the supported platforms.
 * It observes only page data and media URLs exposed during normal page loading.
 * It does not sign private API requests, import account cookies, bypass verification,
 * evade access controls, rewrite watermark URLs, or remove creator attribution.
 */
class PlatformWebResolverActivity : ComponentActivity() {
    private lateinit var webView: WebView
    private lateinit var statusText: TextView
    private lateinit var progress: ProgressBar
    private val handler = Handler(Looper.getMainLooper())
    private val candidates = ConcurrentHashMap<String, MediaCandidate>()
    private val errors = mutableListOf<String>()
    private var finalPageUrl: String? = null
    private var currentPlatform: Platform? = null
    private var expectedAwemeId: String? = null
    private var settled = false
    private var scanCount = 0
    private var stableScans = 0
    private var previousCandidateFingerprint = ""
    private var jsonResponses = 0
    private var detailResponses = 0
    private var domVideoCount = 0
    private var domImageCount = 0
    private var runtimeRootsFound = 0
    private var workTitle: String? = null
    private var workAuthor: String? = null
    private var workCoverUrl: String? = null
    private var workDurationMs: Long? = null

    private val timeoutRunnable = Runnable { finishWithResults("${currentPlatform?.label ?: "平台"}公开页面捕获超时") }
    private val snapshotRunnable = object : Runnable {
        override fun run() {
            if (settled) return
            scanCount++
            takePageSnapshot()

            // Return automatically once the public media candidate list has remained
            // unchanged for two consecutive scans. This avoids making the user tap
            // the page's manual stop button just to see the results.
            // Use the complete candidate key set, not only the count: a new image
            // can replace an old one without changing the number of candidates.
            val currentFingerprint = candidates.keys.sorted().joinToString("|")
            if (currentFingerprint.isNotEmpty() && currentFingerprint == previousCandidateFingerprint) {
                stableScans++
            } else {
                stableScans = 0
            }
            previousCandidateFingerprint = currentFingerprint

            when {
                // Give image-note pages time to finish lazy-loading all images before
                // deciding that the candidate list has settled.
                scanCount >= 8 && stableScans >= 3 ->
                    finishWithResults("已等待页面资源稳定并完成公开数据检查")
                scanCount < 18 -> handler.postDelayed(this, 1300)
                else -> finishWithResults("已完成公开页面检查")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // This transparent resolver must never intercept touches intended for LinkSaver.
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        val shareText = intent.getStringExtra(EXTRA_SHARE_TEXT).orEmpty()
        val analysis = com.linksaver.app.domain.LinkAnalyzer.analyze(shareText)
        val startUrl = analysis.url
        currentPlatform = analysis.platform
        if (startUrl.isNullOrBlank() || currentPlatform == null) {
            setResult(Activity.RESULT_CANCELED, Intent().putExtra(EXTRA_ERROR, "没有识别到受支持平台的 HTTPS 链接"))
            finish()
            return
        }

        createUi()
        configureWebView()
        statusText.text = "正在准备${currentPlatform?.label}访客页面…"

        // Keep this app's first-party WebView session so platform pages can perform
        // their ordinary request flow. Never import cookies from other applications.
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, false)
        webView.loadUrl(startUrl, mapOf("Accept-Language" to "zh-CN,zh;q=0.9,en;q=0.8"))
        handler.postDelayed(snapshotRunnable, 2600)
        handler.postDelayed(timeoutRunnable, 28000)
    }

    /**
     * The resolver runs behind the LinkSaver screen. The WebView remains attached and
     * full-sized so responsive pages load normally, but both its view and Activity
     * window are transparent. The user never sees a guest-browser screen.
     */
    private fun createUi() {
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        val root = FrameLayout(this).apply { setBackgroundColor(Color.TRANSPARENT) }
        webView = WebView(this).apply {
            alpha = 0f
            setBackgroundColor(Color.TRANSPARENT)
        }
        root.addView(
            webView,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        // Status holders are retained for diagnostics but are deliberately not attached.
        statusText = TextView(this)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        setContentView(root)
        overridePendingTransition(0, 0)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.loadsImagesAutomatically = true
        webView.settings.mediaPlaybackRequiresUserGesture = true
        webView.settings.javaScriptCanOpenWindowsAutomatically = false
        webView.settings.allowFileAccess = false
        webView.settings.allowContentAccess = false
        webView.settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
        webView.webChromeClient = WebChromeClient()
        webView.clearCache(true)
        webView.clearHistory()

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, false)

        val originRules = buildOriginRules()
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(webView, "LinkSaverBridge", originRules) { _, message, sourceOrigin, _, _ ->
                val host = runCatching { URI(sourceOrigin.toString()).host }.getOrNull().orEmpty()
                if (isSupportedPlatformHost(host)) message.data?.let(::handlePageMessage)
            }
        } else {
            errors += "当前 Android System WebView 不支持安全的 WebMessageListener；将使用页面快照后备。"
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(webView, captureScript(), originRules)
        }

        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                finalPageUrl = url
                if (currentPlatform == Platform.DOUYIN) {
                    DouyinNativeParser.extractAwemeIdFromUrl(url)?.let { expectedAwemeId = it }
                }
                statusText.text = "正在加载${currentPlatform?.label}公开页面：${safeHost(url)}"
            }

            override fun onPageFinished(view: WebView, url: String) {
                finalPageUrl = url
                if (currentPlatform == Platform.DOUYIN) {
                    DouyinNativeParser.extractAwemeIdFromUrl(url)?.let { expectedAwemeId = it }
                }
                statusText.text = "页面已加载，正在捕获当前作品公开媒体数据…"
                // Install a late hook too, for WebView providers without document-start injection.
                view.evaluateJavascript(captureScript(), null)
                takePageSnapshot()
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = runCatching { URI(request.url.toString()) }.getOrNull() ?: return true
                val host = uri.host.orEmpty()
                // Only allow top-level navigation among supported platform hosts.
                return !uri.scheme.equals("https", true) || !isSupportedPlatformHost(host)
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): android.webkit.WebResourceResponse? {
                val url = request.url.toString()
                CandidateExtractor.fromResourceUrl(url, finalPageUrl)?.let(::addCandidate)
                return super.shouldInterceptRequest(view, request)
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
                if (request.isForMainFrame) {
                    errors += "页面加载失败：${error.description}"
                    statusText.text = "页面加载失败：${error.description}"
                }
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: android.webkit.WebResourceResponse) {
                if (request.isForMainFrame) {
                    errors += "页面 HTTP 状态：${errorResponse.statusCode}"
                }
            }
        }
    }

    private fun buildOriginRules(): Set<String> = buildSet {
        Platform.entries.flatMap { it.domains }.distinct().forEach { domain ->
            add("https://$domain")
            add("https://*.$domain")
        }
    }

    private fun isSupportedPlatformHost(host: String): Boolean =
        Platform.entries.any { it.matches(host) }

    private fun captureScript(): String = """
        (function(){
          if (window.__linkSaverHooked) return; window.__linkSaverHooked = true;
          function send(o){ try { if(window.LinkSaverBridge) window.LinkSaverBridge.postMessage(JSON.stringify(o)); } catch(e){} }
          function interesting(u){
            const s=String(u||'');
            return /aweme|detail|note|slides|item|feed|playurl|video.?info|media.?info|photo|picture|graphql|status|mblog|post|web-interface\/view|api\//i.test(s)
              && !/\.(mp4|m4v|mov|webm|m3u8|m4s|ts|jpg|jpeg|png|webp|gif)(\?|$)/i.test(s);
          }
          function sendResponse(url, body, status, contentType){
            if(!interesting(url) || !body || body.length > 4000000) return;
            if(contentType && !/(json|text|javascript)/i.test(contentType)) return;
            send({kind:'jsonResponse',url:String(url),body:body,status:status||0,contentType:contentType||''});
          }
          const originalFetch=window.fetch;
          if(originalFetch) window.fetch=function(){
            const args=arguments; const req=args[0]; const url=(req && req.url) || req || '';
            return originalFetch.apply(this,args).then(function(resp){
              try { const copy=resp.clone(); const ct=copy.headers.get('content-type')||'';
                if(interesting(url) && (!ct || /(json|text|javascript)/i.test(ct))) copy.text().then(function(body){sendResponse(url,body,resp.status,ct)}).catch(function(){});
              } catch(e){} return resp;
            });
          };
          const originalOpen=XMLHttpRequest.prototype.open;
          XMLHttpRequest.prototype.open=function(method,url){this.__lsUrl=String(url||'');return originalOpen.apply(this,arguments)};
          const originalSend=XMLHttpRequest.prototype.send;
          XMLHttpRequest.prototype.send=function(){
            if(interesting(this.__lsUrl)) this.addEventListener('load',function(){
              try { const ct=this.getResponseHeader('content-type')||''; let body='';
                if(this.responseType==='json') body=JSON.stringify(this.response);
                else if(this.responseType==='' || this.responseType==='text') body=this.responseText||'';
                sendResponse(this.__lsUrl,body,this.status,ct);
              } catch(e){}
            });
            return originalSend.apply(this,arguments);
          };
          window.__linkSaverSnapshot=function(){
            const roots={};
            ['SSR_RENDER_DATA','__SSR_RENDER_DATA__','__UNIVERSAL_DATA_FOR_REHYDRATION__','RENDER_DATA','_ROUTER_DATA','_SSR_DATA','__NEXT_DATA__','__INITIAL_STATE__','__INITIAL_SSR_STATE__','__NUXT__'].forEach(function(k){
              try { if(window[k]) { const raw=JSON.stringify(window[k]); if(raw && raw.length<1400000) roots[k]=JSON.parse(raw); } } catch(e){}
            });
            const videos=Array.from(document.querySelectorAll('video')).map(v=>({src:v.currentSrc||v.src||'',poster:v.poster||'',width:v.videoWidth||0,height:v.videoHeight||0}));
            const images=Array.from(document.querySelectorAll('img')).map(i=>i.currentSrc||i.src||i.getAttribute('data-src')||'').filter(Boolean).slice(0,120);
            const metaVideoUrls=Array.from(document.querySelectorAll('meta[property="og:video"],meta[property="og:video:url"],meta[name="twitter:player:stream"]')).map(m=>m.content).filter(Boolean);
            const metaImageUrls=Array.from(document.querySelectorAll('meta[property="og:image"],meta[name="twitter:image"]')).map(m=>m.content).filter(Boolean);
            const jsonLd=Array.from(document.querySelectorAll('script[type="application/ld+json"]')).map(s=>{try{return JSON.parse(s.textContent)}catch(e){return null}}).filter(Boolean).slice(0,20);
            const resources=performance.getEntriesByType('resource').map(e=>e.name).filter(u=>/\.(mp4|m4v|mov|webm|jpe?g|png|webp|gif)(\?|$)/i.test(u)).slice(-160);
            send({kind:'snapshot',url:location.href,title:document.title,roots:roots,videos:videos,images:images,metaVideoUrls:metaVideoUrls,metaImageUrls:metaImageUrls,jsonLd:jsonLd,resources:resources});
          };
          try { window.__linkSaverSnapshot(); } catch(e){}
          document.addEventListener('DOMContentLoaded',function(){try{window.__linkSaverSnapshot()}catch(e){}});
          setTimeout(function(){try{window.__linkSaverSnapshot()}catch(e){}},1600);
        })();
    """.trimIndent()

    private fun takePageSnapshot() {
        if (!::webView.isInitialized || settled) return
        val fallback = """
            (function(){
              const roots={}; ['SSR_RENDER_DATA','__SSR_RENDER_DATA__','__UNIVERSAL_DATA_FOR_REHYDRATION__','RENDER_DATA','_ROUTER_DATA','_SSR_DATA','__NEXT_DATA__','__INITIAL_STATE__','__INITIAL_SSR_STATE__','__NUXT__'].forEach(k=>{try{if(window[k]){const r=JSON.stringify(window[k]);if(r&&r.length<1400000)roots[k]=JSON.parse(r)}}catch(e){}});
              const videos=Array.from(document.querySelectorAll('video')).map(v=>({src:v.currentSrc||v.src||'',poster:v.poster||'',width:v.videoWidth||0,height:v.videoHeight||0}));
              const images=Array.from(document.querySelectorAll('img')).map(i=>i.currentSrc||i.src||i.getAttribute('data-src')||'').filter(Boolean).slice(0,120);
              const metaVideoUrls=Array.from(document.querySelectorAll('meta[property="og:video"],meta[property="og:video:url"],meta[name="twitter:player:stream"]')).map(m=>m.content).filter(Boolean);
              const metaImageUrls=Array.from(document.querySelectorAll('meta[property="og:image"],meta[name="twitter:image"]')).map(m=>m.content).filter(Boolean);
              const jsonLd=Array.from(document.querySelectorAll('script[type="application/ld+json"]')).map(s=>{try{return JSON.parse(s.textContent)}catch(e){return null}}).filter(Boolean).slice(0,20);
              const resources=performance.getEntriesByType('resource').map(e=>e.name).filter(u=>/\.(mp4|m4v|mov|webm|jpe?g|png|webp|gif)(\?|$)/i.test(u)).slice(-160);
              return JSON.stringify({kind:'snapshot',url:location.href,title:document.title,roots:roots,videos:videos,images:images,metaVideoUrls:metaVideoUrls,metaImageUrls:metaImageUrls,jsonLd:jsonLd,resources:resources});
            })();
        """.trimIndent()
        webView.evaluateJavascript(fallback) { encoded ->
            runCatching {
                val decoded = org.json.JSONTokener(encoded).nextValue() as? String
                if (!decoded.isNullOrBlank()) handlePageMessage(decoded)
            }
        }
    }

    private fun handlePageMessage(raw: String) {
        if (settled || raw.length > 6_000_000) return
        runCatching {
            val msg = JSONObject(raw)
            when (msg.optString("kind")) {
                "jsonResponse" -> {
                    jsonResponses++
                    val responseUrl = msg.optString("url")
                    if (responseUrl.contains(Regex("aweme|detail|playurl|video|feed|note", RegexOption.IGNORE_CASE))) detailResponses++
                    val body = msg.optString("body")
                    if (currentPlatform == Platform.DOUYIN) {
                        // The requested ID must come from the current page URL, never
                        // from an arbitrary API request (which may belong to recommendations).
                        val expectedId = expectedAwemeId
                        // Never accept a feed/recommendation response as the requested work.
                        val matchesRequestedWork = expectedId != null &&
                            DouyinNativeParser.isValidDetailPayload(body, expectedId)
                        if (matchesRequestedWork) {
                            DouyinMediaExtractor.metadataFromPayload(body)?.let(::updateWorkMetadata)
                            DouyinMediaExtractor.fromPayload(body, finalPageUrl).forEach(::addCandidate)
                        } else if (responseUrl.contains(Regex("aweme|detail|note|slides|video", RegexOption.IGNORE_CASE))) {
                            errors += "已忽略与当前作品 ID 不匹配或无法确认作品 ID 的抖音响应"
                        }
                    } else {
                        CandidateExtractor.fromPayload(body, finalPageUrl, currentPlatform).forEach(::addCandidate)
                    }
                    statusText.text = "已检查${currentPlatform?.label}公开数据，整理媒体候选中…"
                }
                "snapshot" -> {
                    val videos = msg.optJSONArray("videos") ?: JSONArray()
                    val images = msg.optJSONArray("images") ?: JSONArray()
                    domVideoCount = maxOf(domVideoCount, videos.length())
                    domImageCount = maxOf(domImageCount, images.length())
                    val roots = msg.optJSONObject("roots") ?: JSONObject()
                    runtimeRootsFound = maxOf(runtimeRootsFound, roots.length())
                    val payload = JSONObject().apply {
                        put("roots", roots)
                        put("videos", videos)
                        put("images", images)
                        put("metaVideoUrls", msg.optJSONArray("metaVideoUrls") ?: JSONArray())
                        put("metaImageUrls", msg.optJSONArray("metaImageUrls") ?: JSONArray())
                        put("jsonLd", msg.optJSONArray("jsonLd") ?: JSONArray())
                        put("resources", msg.optJSONArray("resources") ?: JSONArray())
                    }
                    val page = msg.optString("url")
                    if (page.isNotBlank()) {
                        finalPageUrl = page
                        if (currentPlatform == Platform.DOUYIN) {
                            DouyinNativeParser.extractAwemeIdFromUrl(page)?.let { expectedAwemeId = it }
                        }
                    }
                    val pageReferer = page.takeIf { it.isNotBlank() } ?: finalPageUrl
                    if (currentPlatform == Platform.DOUYIN) {
                        val expectedId = expectedAwemeId
                        val snapshotJson = payload.toString()
                        val matchesRequestedWork = expectedId != null &&
                            DouyinNativeParser.isValidDetailPayload(snapshotJson, expectedId)
                        if (matchesRequestedWork) {
                            DouyinMediaExtractor.metadataFromPayload(snapshotJson)?.let(::updateWorkMetadata)
                            DouyinMediaExtractor.fromPayload(snapshotJson, pageReferer).forEach(::addCandidate)
                        }
                    } else {
                        CandidateExtractor.fromPayload(payload.toString(), pageReferer, currentPlatform).forEach(::addCandidate)
                    }
                    statusText.text = "后台检查中：发现 ${candidates.size} 个媒体候选…"
                }
            }
        }.onFailure { errors += "页面数据解析失败：${it.message}" }
    }

    private fun updateWorkMetadata(info: JSONObject) {
        info.optString("title").takeIf { it.isNotBlank() && it != "null" }?.let { workTitle = it }
        info.optString("author").takeIf { it.isNotBlank() && it != "null" }?.let { workAuthor = it }
        info.optString("coverUrl").takeIf { it.startsWith("https://") }?.let { workCoverUrl = it }
        if (info.has("durationMs") && !info.isNull("durationMs")) {
            info.optLong("durationMs").takeIf { it > 0 }?.let { workDurationMs = it }
        }
    }

    private fun defaultReferer(): String = when (currentPlatform) {
        Platform.DOUYIN -> "https://www.douyin.com/"
        Platform.XIAOHONGSHU -> "https://www.xiaohongshu.com/"
        Platform.KUAISHOU -> "https://www.kuaishou.com/"
        Platform.BILIBILI -> "https://www.bilibili.com/"
        Platform.WEIBO -> "https://weibo.com/"
        null -> "https://www.google.com/"
    }

    private fun addCandidate(candidate: MediaCandidate) {
        if (currentPlatform == Platform.DOUYIN &&
            candidate.sourceField.equals("download_addr", ignoreCase = true)
        ) return
        if (candidate.url.startsWith("https://") && candidate.url.length < 8192) {
            val referer = candidate.referer ?: finalPageUrl ?: defaultReferer()
            candidates.putIfAbsent(candidate.kind.name + "|" + candidate.url, candidate.copy(referer = referer))
        }
    }

    private fun finishWithResults(message: String) {
        if (settled) return
        settled = true
        handler.removeCallbacks(timeoutRunnable)
        handler.removeCallbacks(snapshotRunnable)

        val rawVideoCandidates = com.linksaver.app.domain.CandidateRanking.rank(
            candidates.values.filter { it.kind == com.linksaver.app.domain.MediaKind.VIDEO }
        ).take(MAX_VIDEO_PROBES)
        val rawImageCandidates = com.linksaver.app.domain.CandidateRanking.rank(
            candidates.values.filter { it.kind == com.linksaver.app.domain.MediaKind.IMAGE }
        ).take(MAX_IMAGE_PROBES)
        val rawAudioCandidates = com.linksaver.app.domain.CandidateRanking.rank(
            candidates.values.filter { it.kind == com.linksaver.app.domain.MediaKind.AUDIO }
        ).take(MAX_AUDIO_CANDIDATES)

        val probeUserAgent = webView.settings.userAgentString
        val mediaReferer = finalPageUrl ?: defaultReferer()
        lifecycleScope.launch {
            val semaphore = Semaphore(MAX_PARALLEL_PROBES)
            val probeResults = coroutineScope {
                rawVideoCandidates.map { candidate ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            DouyinMediaProbe.verifyWithFallbacks(
                                candidate = candidate,
                                referer = candidate.referer ?: mediaReferer,
                                userAgent = probeUserAgent
                            )
                        }
                    }
                }.awaitAll()
            }
            val imageProbeResults = coroutineScope {
                rawImageCandidates.map { candidate ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            DouyinMediaProbe.verifyImageWithFallbacks(
                                candidate = candidate,
                                referer = candidate.referer ?: mediaReferer,
                                userAgent = probeUserAgent
                            )
                        }
                    }
                }.awaitAll()
            }
            val verifiedVideos = com.linksaver.app.domain.CandidateRanking.rank(
                probeResults.mapNotNull { it.candidate }
            )
            val verifiedImages = com.linksaver.app.domain.CandidateRanking.rank(
                imageProbeResults.mapNotNull { it.candidate }
            )
            val failedImageProbes = imageProbeResults.mapIndexedNotNull { index, result ->
                if (result.candidate == null) result to rawImageCandidates.getOrNull(index) else null
            }
            failedImageProbes.take(8).forEach { (result, source) ->
                val host = source?.let { runCatching { URI(it.url).host }.getOrNull() }.orEmpty()
                errors += "图片媒体探测失败：来源 ${source?.sourceField ?: "unknown"}，主机 ${host.ifBlank { "unknown" }}，HTTP ${result.httpStatus ?: "-"}，${result.contentType ?: "未知类型"}，${result.failure ?: "未知原因"}"
            }
            val failedProbes = probeResults.mapIndexedNotNull { index, result ->
                if (result.candidate == null) result to rawVideoCandidates.getOrNull(index) else null
            }
            failedProbes.take(8).forEach { (result, source) ->
                val host = source?.let { runCatching { URI(it.url).host }.getOrNull() }.orEmpty()
                errors += "视频媒体探测失败：来源 ${source?.sourceField ?: "unknown"}，主机 ${host.ifBlank { "unknown" }}，HTTP ${result.httpStatus ?: "-"}，${result.contentType ?: "未知类型"}，${result.failure ?: "未知原因"}"
            }

            // Preserve image-only and audio resources too: photo-note posts must not be
            // rejected just because they have no top-level video node.
            val finalCandidates = com.linksaver.app.domain.CandidateRanking.rank(
                verifiedVideos + verifiedImages + rawAudioCandidates
            ).distinctBy { it.kind.name + "|" + it.url }
            val videoCount = finalCandidates.count { it.kind == com.linksaver.app.domain.MediaKind.VIDEO }
            val imageCount = finalCandidates.count { it.kind == com.linksaver.app.domain.MediaKind.IMAGE }
            val audioCount = finalCandidates.count { it.kind == com.linksaver.app.domain.MediaKind.AUDIO }

            val output = JSONArray().apply { finalCandidates.forEach { put(it.toJson()) } }
            val diagnostics = JSONObject().apply {
                put("platform", currentPlatform?.name ?: "UNKNOWN")
                put("finalPageUrl", finalPageUrl ?: JSONObject.NULL)
                put("expectedAwemeId", expectedAwemeId ?: JSONObject.NULL)
                put("jsonResponses", jsonResponses)
                put("detailResponses", detailResponses)
                put("runtimeRootsFound", runtimeRootsFound)
                put("domVideos", domVideoCount)
                put("domImages", domImageCount)
                put("rawVideoCandidates", rawVideoCandidates.size)
                put("rawImageCandidates", rawImageCandidates.size)
                put("rawAudioCandidates", rawAudioCandidates.size)
                put("probeAttempts", probeResults.size)
                put("probePassed", verifiedVideos.size)
                put("probeFailed", failedProbes.size)
                put("imageProbeAttempts", imageProbeResults.size)
                put("imageProbePassed", verifiedImages.size)
                put("imageProbeFailed", failedImageProbes.size)
                put("rawVideoCandidateSummary", JSONArray().apply {
                    rawVideoCandidates.forEach { candidate ->
                        put(JSONObject().apply {
                            put("source", candidate.sourceField)
                            put("host", runCatching { URI(candidate.url).host }.getOrNull() ?: "unknown")
                            put("kind", candidate.kind.name)
                        })
                    }
                })
                put("failedProbeSummary", JSONArray().apply {
                    failedProbes.forEach { (result, source) ->
                        put(JSONObject().apply {
                            put("source", source?.sourceField ?: "unknown")
                            put("host", source?.let { runCatching { URI(it.url).host }.getOrNull() } ?: "unknown")
                            put("httpStatus", result.httpStatus ?: JSONObject.NULL)
                            put("contentType", result.contentType ?: JSONObject.NULL)
                            put("failure", result.failure ?: JSONObject.NULL)
                        })
                    }
                })
                put("failedImageProbeSummary", JSONArray().apply {
                    failedImageProbes.forEach { (result, source) ->
                        put(JSONObject().apply {
                            put("source", source?.sourceField ?: "unknown")
                            put("host", source?.let { runCatching { URI(it.url).host }.getOrNull() } ?: "unknown")
                            put("httpStatus", result.httpStatus ?: JSONObject.NULL)
                            put("contentType", result.contentType ?: JSONObject.NULL)
                            put("failure", result.failure ?: JSONObject.NULL)
                        })
                    }
                })
                put("mediaCandidates", finalCandidates.size)
                put("videoCount", videoCount)
                put("imageCount", imageCount)
                put("audioCount", audioCount)
                put("watermarkClear", rawVideoCandidates.count { it.watermark == com.linksaver.app.domain.WatermarkStatus.PLATFORM_MARKED_CLEAR })
                put("watermarkUnknown", rawVideoCandidates.count { it.watermark == com.linksaver.app.domain.WatermarkStatus.UNKNOWN })
                put("watermarkMarked", rawVideoCandidates.count { it.watermark == com.linksaver.app.domain.WatermarkStatus.PLATFORM_MARKED_WATERMARKED })
                put("candidateSummary", JSONArray().apply {
                    finalCandidates.take(24).forEach { candidate ->
                        put(JSONObject().apply {
                            put("kind", candidate.kind.name)
                            put("source", candidate.sourceField)
                            put("watermark", candidate.watermark.name)
                            put("resolution", candidate.resolutionLabel)
                            put("host", runCatching { URI(candidate.url).host }.getOrNull() ?: "unknown")
                        })
                    }
                })
                put("errors", JSONArray(errors.take(20)))
            }
            val finalMessage = when {
                finalCandidates.isNotEmpty() -> {
                    val videoSummary = when {
                        videoCount > 0 -> "视频 ${videoCount} 项（已通过媒体内容检查）"
                        rawVideoCandidates.isNotEmpty() -> "视频 0 项（当前 ${rawVideoCandidates.size} 个候选均未通过媒体内容检查）"
                        else -> "视频 0 项（未捕获到可验证的视频地址）"
                    }
                    val imageSummary = when {
                        imageCount > 0 -> "图片 ${imageCount} 张（已通过图片内容检查）"
                        rawImageCandidates.isNotEmpty() -> "图片 0 张（${rawImageCandidates.size} 个候选均未通过图片内容检查）"
                        else -> "图片 0 张（没有捕获到图片地址）"
                    }
                    "${currentPlatform?.label ?: "平台"}页面请求捕获完成：${videoSummary}，${imageSummary}，音频 ${audioCount} 项。"
                }
                jsonResponses == 0 ->
                    "没有捕获到${currentPlatform?.label ?: "平台"}作品详情请求。可能是页面验证未完成、页面结构变化或网络限制。"
                rawVideoCandidates.isNotEmpty() || rawImageCandidates.isNotEmpty() ->
                    "已捕获媒体候选，但内容检查未通过：视频候选 ${rawVideoCandidates.size} 个，图片候选 ${rawImageCandidates.size} 个，音频 ${rawAudioCandidates.size} 个。请查看诊断信息中的 HTTP、MIME 和资源来源。"
                else ->
                    "捕获到 ${jsonResponses} 个公开 JSON 响应（详情相关 ${detailResponses} 个），但没有提取到可直接下载的媒体资源。"
            }
            val data = Intent().apply {
                putExtra(EXTRA_CANDIDATES_JSON, output.toString())
                putExtra(EXTRA_PAGE_URL, finalPageUrl)
                putExtra(EXTRA_MESSAGE, finalMessage)
                putExtra(EXTRA_ERRORS, errors.take(12).joinToString("\\n"))
                putExtra(EXTRA_DIAGNOSTICS, diagnostics.toString())
                putExtra(EXTRA_TITLE, workTitle)
                putExtra(EXTRA_AUTHOR, workAuthor)
                putExtra(EXTRA_COVER_URL, workCoverUrl)
                putExtra(EXTRA_DURATION_MS, workDurationMs ?: -1L)
            }
            runCatching {
                webView.stopLoading()
                webView.loadUrl("about:blank")
                webView.destroy()
            }
            setResult(if (finalCandidates.isNotEmpty()) Activity.RESULT_OK else Activity.RESULT_CANCELED, data)
            finish()
            overridePendingTransition(0, 0)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (::webView.isInitialized && !settled) runCatching { webView.stopLoading(); webView.destroy() }
        super.onDestroy()
    }

    private fun safeHost(value: String): String = runCatching { URI(value).host.orEmpty() }.getOrDefault("")

    companion object {
        private const val MAX_VIDEO_PROBES = 16
        private const val MAX_IMAGE_PROBES = 80
        private const val MAX_AUDIO_CANDIDATES = 20
        private const val MAX_PARALLEL_PROBES = 4
        const val EXTRA_SHARE_TEXT = "share_text"
        const val EXTRA_CANDIDATES_JSON = "candidates_json"
        const val EXTRA_PAGE_URL = "page_url"
        const val EXTRA_MESSAGE = "message"
        const val EXTRA_ERRORS = "errors"
        const val EXTRA_DIAGNOSTICS = "diagnostics"
        const val EXTRA_ERROR = "error"
        const val EXTRA_TITLE = "work_title"
        const val EXTRA_AUTHOR = "work_author"
        const val EXTRA_COVER_URL = "work_cover_url"
        const val EXTRA_DURATION_MS = "work_duration_ms"
    }
}
