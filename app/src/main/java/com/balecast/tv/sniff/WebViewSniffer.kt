package com.balecast.tv.sniff

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.balecast.tv.PlaybackCoordinator
import com.balecast.tv.extract.AjaxEpisodeExtractor
import com.balecast.tv.extract.EpisodePlaylist
import com.balecast.tv.extract.HtmlStreamExtractor
import com.balecast.tv.extract.OnclickEpisodeExtractor
import com.balecast.tv.extract.StreamProbe
import com.balecast.tv.extract.StreamProber
import com.balecast.tv.net.HttpClients
import com.balecast.tv.server.SourceItem
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.nio.charset.Charset
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

data class SniffFound(
    val candidate: StreamCandidate,
    val cookie: String?,
    val sources: List<SourceItem> = emptyList(),
    val quality: String = "",
    val sourceName: String = "",
    val playlist: EpisodePlaylist = EpisodePlaylist()
)

class WebViewSniffer(
    private val host: ViewGroup,
    private val onFound: (SniffFound) -> Unit,
    private val onFailed: (String) -> Unit,
    private val prober: StreamProber = StreamProbe()
) {
    private val main = Handler(Looper.getMainLooper())
    private val engine = SnifferEngine()
    private val adBlocklist = PageAdBlocklist()
    private val probeExecutor = Executors.newSingleThreadExecutor()
    private val probeGeneration = AtomicInteger(0)
    private var webView: WebView? = null
    private var pageUrl: String = ""
    private var running = false
    private var probing = false
    private var lastError: String = ""
    private var episodePlaylist: EpisodePlaylist = EpisodePlaylist()
    private var activeEpisodeKey: String = ""
    private var pendingFound: SniffFound? = null
    private var clickedEpisodeSlug: String = ""
    private var episodeClickAttempts: Int = 0
    private var requestedEpisodeSlug: String = ""
    private var episodeClickSatisfied: Boolean = true
    private var pageFinishedAt: Long = 0L
    private val episodeClickGateTick = Runnable {
        try {
            if (running) releaseEpisodeClickGate()
        } catch (_: Throwable) {
        }
    }
    private val episodeSettleTick = Runnable {
        try {
            flushPendingPlay()
        } catch (_: Throwable) {
        }
    }
    private val timeoutTick = Runnable {
        try {
            if (running) handle(engine.onTick(System.currentTimeMillis() + 25_000L))
        } catch (_: Throwable) {
        }
    }
    private val injectTick = Runnable {
        try {
            if (running) injectScripts(webView)
        } catch (_: Throwable) {
        }
    }
    private val domProbe = Runnable {
        try {
            if (running) probeDom(webView)
        } catch (_: Throwable) {
        }
    }

    private val ticker = object : Runnable {
        override fun run() {
            try {
                if (!running) return
                handle(engine.onTick(System.currentTimeMillis()))
                if (running) main.postDelayed(this, 200L)
            } catch (_: Throwable) {
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun start(url: String) {
        stop(destroy = true)
        pageUrl = url
        running = true
        probing = false
        lastError = ""
        probeGeneration.incrementAndGet()
        engine.start(System.currentTimeMillis())
        adBlocklist.clear()
        episodePlaylist = EpisodePlaylist()
        activeEpisodeKey = AjaxEpisodeExtractor.episodeKeyFromUrl(url)
        pendingFound = null
        clickedEpisodeSlug = ""
        episodeClickAttempts = 0
        requestedEpisodeSlug = OnclickEpisodeExtractor.slugOf(url)
        episodeClickSatisfied = requestedEpisodeSlug.isBlank()
        pageFinishedAt = 0L
        main.removeCallbacks(episodeSettleTick)
        main.removeCallbacks(episodeClickGateTick)

        val view = WebView(host.context)
        webView = view
        host.removeAllViews()
        view.isFocusable = false
        view.isFocusableInTouchMode = false
        host.isFocusable = false
        host.addView(
            view,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, true)

        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            userAgentString = PlaybackCoordinator.DEFAULT_UA
            cacheMode = WebSettings.LOAD_NO_CACHE
            loadsImagesAutomatically = false
            blockNetworkImage = true
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            useWideViewPort = true
            loadWithOverviewMode = true
        }

        view.addJavascriptInterface(AjaxBridge(), LegacyWebViewScripts.BRIDGE_NAME)

        view.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: android.os.Message?
            ): Boolean {
                return try {
                    false
                } catch (_: Throwable) {
                    false
                }
            }
        }

        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                return try {
                    val urlStr = WebViewSniffGuard.urlOf(request.url?.toString())
                    val headers = WebViewSniffGuard.headersOf(request.requestHeaders)
                    inspect(urlStr, mimeType = null, requestHeaders = headers)
                    WebViewSniffGuard.shouldBlockNavigation(urlStr)
                } catch (_: Throwable) {
                    true
                }
            }

            @Deprecated("Deprecated in Java")
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
                return try {
                    val urlStr = WebViewSniffGuard.urlOf(url)
                    inspect(urlStr, mimeType = null, requestHeaders = emptyMap())
                    WebViewSniffGuard.shouldBlockNavigation(urlStr)
                } catch (_: Throwable) {
                    true
                }
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                return try {
                    val urlStr = WebViewSniffGuard.urlOf(request.url?.toString())
                    val headers = WebViewSniffGuard.headersOf(request.requestHeaders)
                    inspect(urlStr, mimeType = null, requestHeaders = headers)
                    injectHtmlIfNeeded(request) ?: super.shouldInterceptRequest(view, request)
                } catch (_: Throwable) {
                    null
                }
            }

            @Deprecated("Deprecated in Java")
            override fun shouldInterceptRequest(view: WebView, url: String): WebResourceResponse? {
                return try {
                    inspect(WebViewSniffGuard.urlOf(url), mimeType = null, requestHeaders = emptyMap())
                    super.shouldInterceptRequest(view, url)
                } catch (_: Throwable) {
                    null
                }
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                try {
                    injectScripts(view)
                    val urlStr = WebViewSniffGuard.urlOf(url)
                    if (urlStr.isNotBlank()) inspect(urlStr, null, emptyMap())
                } catch (_: Throwable) {
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                try {
                    injectScripts(view)
                    pageFinishedAt = System.currentTimeMillis()
                    clickOnclickEpisode(view)
                    dumpOnclickPlaylist(view)
                    probeDom(view)
                    scheduleEpisodeClickGate()
                } catch (_: Throwable) {
                }
            }

            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                try {
                    lastError = "WebView TLS/证书错误：${error?.primaryError ?: "unknown"} ${error?.url ?: ""}".trim()
                    handler?.proceed()
                } catch (_: Throwable) {
                    try {
                        handler?.cancel()
                    } catch (_: Throwable) {
                    }
                }
            }

            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                try {
                    if (request?.isForMainFrame == true) {
                        lastError = "WebView 加载失败：${error?.errorCode ?: "?"} ${error?.description ?: ""}".trim()
                    }
                } catch (_: Throwable) {
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onReceivedError(
                view: WebView?,
                errorCode: Int,
                description: String?,
                failingUrl: String?
            ) {
                try {
                    lastError = "WebView 加载失败：$errorCode ${description.orEmpty()}".trim()
                } catch (_: Throwable) {
                }
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest?,
                errorResponse: WebResourceResponse?
            ) {
                try {
                    if (request?.isForMainFrame == true) {
                        lastError = "WebView HTTP ${errorResponse?.statusCode ?: "?"}"
                    }
                } catch (_: Throwable) {
                }
            }
        }

        injectScripts(view)
        view.loadUrl(url)
        main.post(injectTick)
        main.post(ticker)
        main.postDelayed(timeoutTick, 25_000L)
    }

    fun cancel() {
        if (!running) return
        running = false
        probing = false
        probeGeneration.incrementAndGet()
        main.removeCallbacks(ticker)
        main.removeCallbacks(timeoutTick)
        main.removeCallbacks(domProbe)
        main.removeCallbacks(injectTick)
        main.removeCallbacks(episodeSettleTick)
        main.removeCallbacks(episodeClickGateTick)
        pendingFound = null
        stop(destroy = true)
    }

    private inner class AjaxBridge {
        @JavascriptInterface
        fun onAjaxPayload(text: String?, baseUrl: String?) {
            try {
                if (!running) return
                val payload = text.orEmpty()
                if (payload.isBlank()) return
                val base = baseUrl.orEmpty().ifBlank { pageUrl }
                main.post {
                    try {
                        if (running) ingestEpisodePayload(payload, base)
                    } catch (_: Throwable) {
                    }
                }
                if (!episodeSniffAllowed()) return
                val urls = adBlocklist.ingestAjax(payload, base)
                if (urls.isEmpty()) {
                    if (!AdFilter.isAdApiUrl(base)) {
                        HtmlStreamExtractor.extractFromJsValue(payload, base)?.let { nested ->
                            inspect(nested, mimeType = null, requestHeaders = emptyMap())
                        }
                    }
                    return
                }
                val headers = pageHeaders(urls.first())
                urls.forEach { inspect(it, mimeType = null, requestHeaders = emptyMap()) }
                if (!running) return
                dispatch(engine.onBatch(urls, System.currentTimeMillis(), headers))
            } catch (_: Throwable) {
            }
        }
    }

    private fun injectScripts(view: WebView?) {
        if (!running || view == null) return
        view.evaluateJavascript(LegacyWebViewScripts.BOOTSTRAP_JS, null)
        main.removeCallbacks(injectTick)
        main.postDelayed(injectTick, 400L)
    }

    private fun injectHtmlIfNeeded(request: WebResourceRequest): WebResourceResponse? {
        if (!request.method.equals("GET", ignoreCase = true)) return null
        val url = request.url?.toString().orEmpty()
        if (!WebViewSniffGuard.isHttpOrHttps(url)) return null
        if (StreamClassifier.isDirectStream(url)) return null
        val accept = header(request.requestHeaders ?: emptyMap(), "Accept").orEmpty()
        val looksDocument = request.isForMainFrame ||
            accept.contains("text/html", ignoreCase = true) ||
            url.substringBefore('?').let { path ->
                path.endsWith(".html", true) || path.endsWith(".htm", true) || path.endsWith(".php", true) ||
                    !path.substringAfterLast('/').contains('.')
            }
        if (!looksDocument) return null
        val fetched = fetchHtml(url, request.requestHeaders ?: emptyMap()) ?: return null
        if (fetched.redirected) return null
        if (!LegacyWebViewScripts.looksLikeHtml(fetched.contentType, fetched.body.take(256))) return null
        ingestOnclickHtml(fetched.body)
        val injected = LegacyWebViewScripts.injectIntoHtml(fetched.body)
        val mime = fetched.contentType?.substringBefore(';')?.trim().orEmpty().ifBlank { "text/html" }
        val encoding = fetched.charset.ifBlank { "utf-8" }
        return WebResourceResponse(mime, encoding, ByteArrayInputStream(injected.toByteArray(Charset.forName(encodingSafe(encoding)))))
    }

    private fun fetchHtml(url: String, requestHeaders: Map<String, String>): FetchedHtml? {
        val builder = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", header(requestHeaders, "User-Agent") ?: PlaybackCoordinator.DEFAULT_UA)
            .header("Accept", header(requestHeaders, "Accept") ?: "text/html,application/xhtml+xml,*/*")
        header(requestHeaders, "Referer")?.let { builder.header("Referer", it) }
        cookieFor(url)?.let { builder.header("Cookie", it) }
        return try {
            HttpClients.html().newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.string() ?: return null
                val contentType = response.header("Content-Type")
                val charset = contentType?.substringAfter("charset=", missingDelimiterValue = "")
                    ?.substringBefore(';')
                    ?.trim()
                    .orEmpty()
                FetchedHtml(
                    body = body,
                    contentType = contentType,
                    charset = charset,
                    redirected = response.request.url.toString() != url
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun probeDom(view: WebView?) {
        if (!running || view == null) return
        clickOnclickEpisode(view)
        view.evaluateJavascript(PROBE_JS) { raw ->
            try {
                if (!running) return@evaluateJavascript
                val value = unwrapJs(raw)
                val extracted = StreamUrlExtractor.extract(value, pageUrl)
                if (extracted.isNotEmpty()) {
                    extracted.forEach { inspect(it, mimeType = null, requestHeaders = emptyMap()) }
                }
                val stream = HtmlStreamExtractor.extractFromJsValue(value, pageUrl)
                if (!stream.isNullOrBlank()) {
                    inspect(stream, mimeType = null, requestHeaders = emptyMap())
                } else if (value.isNotBlank()) {
                    inspect(value, mimeType = null, requestHeaders = emptyMap())
                }
            } catch (_: Throwable) {
            }
        }
        main.removeCallbacks(domProbe)
        main.postDelayed(domProbe, 600L)
    }

    private fun inspect(url: String, mimeType: String?, requestHeaders: Map<String, String>?) {
        if (!running) return
        if (!episodeSniffAllowed()) return
        val safeUrl = WebViewSniffGuard.urlOf(url)
        if (safeUrl.isBlank()) return
        if (adBlocklist.shouldIgnoreMedia(safeUrl)) return
        val headersMap = WebViewSniffGuard.headersOf(requestHeaders)
        HtmlStreamExtractor.nestedStreamFromUrl(safeUrl)?.let { nested ->
            if (nested != safeUrl) {
                inspect(nested, mimeType, headersMap)
                return
            }
        }
        val nestedUrls = StreamUrlExtractor.extract(safeUrl, pageUrl)
        nestedUrls.filter { it != safeUrl }.forEach { nested ->
            inspect(nested, mimeType, headersMap)
        }
        val headers = pageHeaders(safeUrl, headersMap)
        dispatch(engine.onResource(safeUrl, mimeType, System.currentTimeMillis(), headers))
    }

    private fun dispatch(decision: SnifferDecision) {
        if (decision is SnifferDecision.Continue || decision is SnifferDecision.Ignored) return
        main.post {
            try {
                handle(decision)
            } catch (_: Throwable) {
            }
        }
    }

    private fun handle(decision: SnifferDecision) {
        if (!running) return
        when (decision) {
            is SnifferDecision.Probe -> startProbe(decision.candidates)
            is SnifferDecision.Play -> finishPlay(
                SniffFound(
                    candidate = decision.candidate,
                    cookie = cookieFor(decision.candidate.url) ?: cookieFor(pageUrl)
                )
            )
            SnifferDecision.Timeout -> finishTimeout()
            SnifferDecision.Continue, SnifferDecision.Ignored -> Unit
        }
    }

    private fun startProbe(candidates: List<StreamCandidate>) {
        if (!running || probing || candidates.isEmpty()) return
        probing = true
        engine.markProbing()
        val generation = probeGeneration.incrementAndGet()
        probeExecutor.execute {
            val results = try {
                SniffCandidateSelector.probeAll(candidates, prober)
            } catch (_: Exception) {
                emptyMap()
            }
            main.post {
                try {
                    if (!running || generation != probeGeneration.get()) return@post
                    probing = false
                    val selection = SniffCandidateSelector.fromResults(candidates, results)
                    val chosen = selection.selected
                    if (chosen != null) {
                        engine.onProbeSucceeded()
                        val cookie = cookieFor(chosen.url) ?: cookieFor(pageUrl)
                        finishPlay(
                            SniffFound(
                                candidate = chosen.copy(
                                    headers = chosen.headers.copy(cookie = cookie ?: chosen.headers.cookie)
                                ),
                                cookie = cookie,
                                sources = selection.sources,
                                quality = selection.quality,
                                sourceName = selection.sourceName
                            )
                        )
                    } else {
                        handle(engine.onProbeFailed(candidates.map { it.url }, System.currentTimeMillis()))
                    }
                } catch (_: Throwable) {
                    probing = false
                }
            }
        }
    }

    private fun ingestOnclickHtml(html: String) {
        if (!running || html.isBlank()) return
        val extracted = OnclickEpisodeExtractor.extract(
            html,
            OnclickEpisodeExtractor.fetchUrl(pageUrl),
            pageUrl
        )
        if (extracted.episodes.size > 1 && extracted.episodes.size >= episodePlaylist.episodes.size) {
            episodePlaylist = extracted
        }
    }

    private fun dumpOnclickPlaylist(view: WebView?) {
        if (!running || view == null) return
        if (episodePlaylist.episodes.size > 1) return
        view.evaluateJavascript(HTML_DUMP_JS) { raw ->
            try {
                if (!running) return@evaluateJavascript
                ingestOnclickHtml(unwrapJs(raw))
            } catch (_: Throwable) {
            }
        }
    }

    private fun clickOnclickEpisode(view: WebView?) {
        if (!running || view == null) return
        val slug = OnclickEpisodeExtractor.slugOf(pageUrl)
        if (slug.isBlank() || slug == clickedEpisodeSlug) return
        if (episodeClickAttempts >= MAX_EPISODE_CLICKS) return
        episodeClickAttempts++
        view.evaluateJavascript(OnclickEpisodeExtractor.episodeClickJs(slug)) { raw ->
            try {
                if (!running) return@evaluateJavascript
                if (unwrapJs(raw) == "1") {
                    clickedEpisodeSlug = slug
                    episodeClickSatisfied = true
                    main.removeCallbacks(episodeClickGateTick)
                    engine.start(System.currentTimeMillis())
                }
            } catch (_: Throwable) {
            }
        }
    }

    private fun episodeSniffAllowed(): Boolean {
        if (requestedEpisodeSlug.isBlank() || episodeClickSatisfied) return true
        if (pageFinishedAt > 0L && System.currentTimeMillis() - pageFinishedAt >= EPISODE_CLICK_GATE_MS) {
            releaseEpisodeClickGate()
            return true
        }
        return false
    }

    private fun scheduleEpisodeClickGate() {
        if (requestedEpisodeSlug.isBlank() || episodeClickSatisfied) return
        main.removeCallbacks(episodeClickGateTick)
        main.postDelayed(episodeClickGateTick, EPISODE_CLICK_GATE_MS)
    }

    private fun releaseEpisodeClickGate() {
        if (episodeClickSatisfied) return
        episodeClickSatisfied = true
        main.removeCallbacks(episodeClickGateTick)
    }

    private fun ingestEpisodePayload(payload: String, requestUrl: String) {
        if (AdFilter.isAdApiUrl(requestUrl)) return
        val detailKey = AjaxEpisodeExtractor.activeKeyFromDetail(payload, requestUrl)
        if (detailKey.isNotBlank()) activeEpisodeKey = detailKey
        val extracted = AjaxEpisodeExtractor.extract(payload, pageUrl, requestUrl, activeEpisodeKey)
        episodePlaylist = AjaxEpisodeExtractor.preferLarger(episodePlaylist, extracted)
        if (pendingFound != null && episodePlaylist.episodes.size > 1) {
            main.post { flushPendingPlay() }
        }
    }

    private fun finishPlay(found: SniffFound) {
        val ready = found.copy(playlist = currentPlaylist())
        if (ready.playlist.episodes.size <= 1 && pendingFound == null) {
            pendingFound = ready
            main.removeCallbacks(episodeSettleTick)
            main.postDelayed(episodeSettleTick, EPISODE_SETTLE_MS)
            return
        }
        completePlay(ready)
    }

    private fun flushPendingPlay() {
        val pending = pendingFound ?: return
        completePlay(pending.copy(playlist = currentPlaylist()))
    }

    private fun currentPlaylist(): EpisodePlaylist {
        if (episodePlaylist.episodes.size <= 1) return episodePlaylist
        val key = activeEpisodeKey.ifBlank { AjaxEpisodeExtractor.episodeKeyFromUrl(pageUrl) }
        if (key.isBlank()) return episodePlaylist.withCurrent(pageUrl)
        val synthesized = AjaxEpisodeExtractor.synthesizeEpisodeUrl(pageUrl, key)
        val index = episodePlaylist.episodes.indexOfFirst { EpisodePlaylist.sameUrl(it.url, synthesized) }
        return if (index >= 0) {
            EpisodePlaylist(
                episodes = episodePlaylist.episodes.mapIndexed { i, item -> item.copy(current = i == index) },
                currentEpisodeIndex = index
            )
        } else {
            episodePlaylist.withCurrent(pageUrl)
        }
    }

    private fun completePlay(found: SniffFound) {
        pendingFound = null
        running = false
        probing = false
        probeGeneration.incrementAndGet()
        main.removeCallbacks(ticker)
        main.removeCallbacks(timeoutTick)
        main.removeCallbacks(domProbe)
        main.removeCallbacks(injectTick)
        main.removeCallbacks(episodeSettleTick)
        main.removeCallbacks(episodeClickGateTick)
        stop(destroy = true)
        onFound(found)
    }

    private fun finishTimeout() {
        if (pendingFound != null) {
            flushPendingPlay()
            return
        }
        running = false
        probing = false
        probeGeneration.incrementAndGet()
        main.removeCallbacks(ticker)
        main.removeCallbacks(timeoutTick)
        main.removeCallbacks(domProbe)
        main.removeCallbacks(injectTick)
        main.removeCallbacks(episodeClickGateTick)
        stop(destroy = true)
        val detail = lastError.ifBlank { "25 秒内未找到可播放的视频流" }
        onFailed("解析超时：$detail")
    }

    private fun stop(destroy: Boolean) {
        val view = webView ?: return
        try {
            view.stopLoading()
            view.onPause()
            view.pauseTimers()
            view.loadUrl("about:blank")
            view.removeJavascriptInterface(LegacyWebViewScripts.BRIDGE_NAME)
            view.webViewClient = WebViewClient()
            view.webChromeClient = null
            host.removeView(view)
            if (destroy) {
                view.removeAllViews()
                view.destroy()
            }
        } catch (_: Throwable) {
        }
        webView = null
    }

    private fun pageHeaders(url: String, headersMap: Map<String, String> = emptyMap()): CapturedHeaders {
        return CapturedHeaders(
            referer = header(headersMap, "Referer")
                ?: (PlaybackCoordinator.originOf(pageUrl)?.plus("/") ?: pageUrl),
            origin = header(headersMap, "Origin") ?: PlaybackCoordinator.originOf(pageUrl),
            userAgent = header(headersMap, "User-Agent") ?: PlaybackCoordinator.DEFAULT_UA,
            cookie = cookieFor(url) ?: cookieFor(pageUrl)
        )
    }

    private fun cookieFor(url: String): String? {
        return try {
            CookieManager.getInstance().getCookie(url)
        } catch (_: Throwable) {
            null
        }
    }

    private fun header(headers: Map<String, String>, name: String): String? {
        headers[name]?.let { return it }
        return headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
    }

    private fun unwrapJs(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return ""
        var value = raw.trim()
        if (value.startsWith("\"") && value.endsWith("\"") && value.length >= 2) {
            value = value.substring(1, value.length - 1)
                .replace("\\\"", "\"")
                .replace("\\/", "/")
                .replace("\\\\", "\\")
        }
        return value
    }

    private fun encodingSafe(encoding: String): String {
        return try {
            Charset.forName(encoding)
            encoding
        } catch (_: Exception) {
            "utf-8"
        }
    }

    private data class FetchedHtml(
        val body: String,
        val contentType: String?,
        val charset: String,
        val redirected: Boolean
    )

    companion object {
        private const val EPISODE_SETTLE_MS = 1_800L
        private const val EPISODE_CLICK_GATE_MS = 3_500L
        private const val MAX_EPISODE_CLICKS = 8
        private const val HTML_DUMP_JS = """
            (function(){
              try { return document.documentElement ? document.documentElement.outerHTML : ''; }
              catch (e) { return ''; }
            })();
        """
        private const val PROBE_JS = """
            (function(){
              try {
                if (window.cms_player && window.cms_player.url) return String(window.cms_player.url);
                if (window.player_aaaa) return JSON.stringify(window.player_aaaa);
                if (window.player_data) return JSON.stringify(window.player_data);
                var v = document.querySelector('video');
                if (v && (v.currentSrc || v.src)) return String(v.currentSrc || v.src);
                var source = document.querySelector('video source, source');
                if (source && source.src) return String(source.src);
                var iframe = document.querySelector('iframe');
                if (iframe && iframe.src) return String(iframe.src);
              } catch (e) {}
              return '';
            })();
        """
    }
}
