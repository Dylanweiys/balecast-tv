package com.balecast.tv.sniff

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.balecast.tv.PlaybackCoordinator
import com.balecast.tv.extract.HtmlStreamExtractor

class WebViewSniffer(
    private val host: ViewGroup,
    private val onFound: (StreamCandidate, String?) -> Unit,
    private val onFailed: (String) -> Unit
) {
    private val main = Handler(Looper.getMainLooper())
    private val engine = SnifferEngine()
    private var webView: WebView? = null
    private var pageUrl: String = ""
    private var running = false
    private var lastError: String = ""
    private val timeoutTick = Runnable {
        try {
            if (running) handle(engine.onTick(System.currentTimeMillis() + 25_000L))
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
        lastError = ""
        engine.start(System.currentTimeMillis())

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
                    super.shouldInterceptRequest(view, request)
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
                    val urlStr = WebViewSniffGuard.urlOf(url)
                    if (urlStr.isNotBlank()) inspect(urlStr, null, emptyMap())
                } catch (_: Throwable) {
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                try {
                    probeDom(view)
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

        view.loadUrl(url)
        main.post(ticker)
        main.postDelayed(timeoutTick, 25_000L)
    }

    fun cancel() {
        if (!running) return
        running = false
        main.removeCallbacks(ticker)
        main.removeCallbacks(timeoutTick)
        main.removeCallbacks(domProbe)
        stop(destroy = true)
    }

    private fun probeDom(view: WebView?) {
        if (!running || view == null) return
        view.evaluateJavascript(PROBE_JS) { raw ->
            try {
                if (!running) return@evaluateJavascript
                val value = unwrapJs(raw)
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
        val safeUrl = WebViewSniffGuard.urlOf(url)
        if (safeUrl.isBlank()) return
        val headersMap = WebViewSniffGuard.headersOf(requestHeaders)
        HtmlStreamExtractor.nestedStreamFromUrl(safeUrl)?.let { nested ->
            if (nested != safeUrl) {
                inspect(nested, mimeType, headersMap)
                return
            }
        }
        val headers = CapturedHeaders(
            referer = header(headersMap, "Referer")
                ?: (PlaybackCoordinator.originOf(pageUrl)?.plus("/") ?: pageUrl),
            origin = header(headersMap, "Origin") ?: PlaybackCoordinator.originOf(pageUrl),
            userAgent = header(headersMap, "User-Agent") ?: PlaybackCoordinator.DEFAULT_UA,
            cookie = cookieFor(safeUrl)
        )
        val decision = engine.onResource(safeUrl, mimeType, System.currentTimeMillis(), headers)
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
            is SnifferDecision.Play -> {
                running = false
                main.removeCallbacks(ticker)
                main.removeCallbacks(timeoutTick)
                main.removeCallbacks(domProbe)
                val cookie = cookieFor(decision.candidate.url) ?: cookieFor(pageUrl)
                stop(destroy = true)
                onFound(decision.candidate, cookie)
            }
            SnifferDecision.Timeout -> {
                running = false
                main.removeCallbacks(ticker)
                main.removeCallbacks(timeoutTick)
                main.removeCallbacks(domProbe)
                stop(destroy = true)
                val detail = lastError.ifBlank { "25 秒内未找到可播放的视频流" }
                onFailed("解析超时：$detail")
            }
            SnifferDecision.Continue, SnifferDecision.Ignored -> Unit
        }
    }

    private fun stop(destroy: Boolean) {
        val view = webView ?: return
        try {
            view.stopLoading()
            view.onPause()
            view.pauseTimers()
            view.loadUrl("about:blank")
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

    companion object {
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
