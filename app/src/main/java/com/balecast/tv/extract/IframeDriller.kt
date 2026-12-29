package com.balecast.tv.extract

import com.balecast.tv.sniff.AdFilter
import com.balecast.tv.sniff.StreamClassifier
import java.util.Locale

data class IframeDrillHit(
    val streamUrl: String,
    val pageUrl: String,
    val referer: String,
    val cookie: String,
    val title: String?,
    val source: String
)

object IframeDriller {
    const val MAX_DEPTH = 2

    private val iframeTag = Regex(
        """<iframe\b([^>]*)>""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val srcAttr = Regex(
        """\bsrc\s*=\s*["']([^"']+)["']""",
        RegexOption.IGNORE_CASE
    )
    private val skipMarkers = listOf(
        "googleads",
        "doubleclick",
        "googlesyndication",
        "googletagmanager",
        "google-analytics",
        "disqus",
        "facebook.com",
        "facebook.net",
        "analytics",
        "recaptcha",
        "twitter.com",
        "platform.twitter",
        "adservice",
        "adnxs",
        "scorecardresearch"
    )

    fun drill(
        html: String,
        pageUrl: String,
        fetcher: PageLoader,
        cookie: String = "",
        depth: Int = 0
    ): IframeDrillHit? {
        if (depth >= MAX_DEPTH) return null
        val candidates = candidateIframes(html, pageUrl)
        for (iframeUrl in candidates) {
            HtmlStreamExtractor.nestedStreamFromUrl(iframeUrl)?.let { nested ->
                return IframeDrillHit(
                    streamUrl = nested,
                    pageUrl = pageUrl,
                    referer = pageUrl,
                    cookie = cookie,
                    title = HtmlStreamExtractor.extractTitle(html),
                    source = "iframe-query"
                )
            }
            if (StreamClassifier.isDirectStream(iframeUrl) && !AdFilter.shouldReject(iframeUrl)) {
                return IframeDrillHit(
                    streamUrl = iframeUrl,
                    pageUrl = pageUrl,
                    referer = pageUrl,
                    cookie = cookie,
                    title = HtmlStreamExtractor.extractTitle(html),
                    source = "iframe"
                )
            }
            val fetched = fetcher.fetch(
                iframeUrl,
                FetchContext(referer = pageUrl, cookie = cookie)
            )
            if (fetched !is FetchResult.Ok) continue
            val nextCookie = HeaderPropagator.mergeCookies(cookie, fetched.setCookies)
            val extracted = HtmlStreamExtractor.extract(fetched.body, fetched.finalUrl.ifBlank { iframeUrl })
            val stream = extracted.streamUrl
            if (!stream.isNullOrBlank()) {
                return IframeDrillHit(
                    streamUrl = stream,
                    pageUrl = iframeUrl,
                    referer = iframeUrl,
                    cookie = nextCookie,
                    title = extracted.title ?: HtmlStreamExtractor.extractTitle(html),
                    source = extracted.source.ifBlank { "iframe" }
                )
            }
            drill(
                html = fetched.body,
                pageUrl = fetched.finalUrl.ifBlank { iframeUrl },
                fetcher = fetcher,
                cookie = nextCookie,
                depth = depth + 1
            )?.let { nested ->
                return nested.copy(
                    title = nested.title ?: extracted.title ?: HtmlStreamExtractor.extractTitle(html)
                )
            }
        }
        return null
    }

    fun candidateIframes(html: String, pageUrl: String): List<String> {
        val found = LinkedHashSet<String>()
        iframeTag.findAll(html).forEach { match ->
            val src = srcAttr.find(match.groupValues[1])?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (src.isBlank() || src.startsWith("javascript:", true) || src.startsWith("about:", true)) {
                return@forEach
            }
            val absolute = PlayerUrlDecoder.absolutize(PlayerUrlDecoder.unescape(src), pageUrl)
            if (!StreamClassifier.isHttpUrl(absolute)) return@forEach
            if (shouldSkip(absolute)) return@forEach
            found.add(absolute)
        }
        return found.toList()
    }

    fun shouldSkip(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        if (AdFilter.shouldReject(url)) return true
        return skipMarkers.any { lower.contains(it) }
    }
}
