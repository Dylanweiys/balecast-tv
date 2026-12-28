package com.balecast.tv.net

import com.balecast.tv.extract.PlaybackHeaders
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.Request

interface SiteHttpPolicy {
    fun canHandle(url: String): Boolean

    fun apply(builder: Request.Builder, url: String)

    fun playbackHeaders(url: String): PlaybackHeaders

    fun probeReferer(streamUrl: String, referer: String): String? = null

    val cookieJar: CookieJar?
        get() = null
}

object BilibiliHttpPolicy : SiteHttpPolicy {
    override fun canHandle(url: String): Boolean = BilibiliSession.isBilibiliRequest(url)

    override fun apply(builder: Request.Builder, url: String) {
        BilibiliSession.apply(builder, url)
        if (url.contains("api.bilibili.com", ignoreCase = true)) {
            builder.header("Accept", "application/json, text/plain, */*")
        }
    }

    override fun playbackHeaders(url: String): PlaybackHeaders {
        return PlaybackHeaders(
            referer = BilibiliSession.REFERER,
            origin = BilibiliSession.ORIGIN,
            userAgent = BilibiliSession.DESKTOP_UA,
            cookie = BilibiliSession.cookieHeader()
        )
    }

    override fun probeReferer(streamUrl: String, referer: String): String = BilibiliSession.REFERER

    override val cookieJar: CookieJar = BilibiliSession.cookieJar
}

object SiteHttpPolicies {
    private val policies: List<SiteHttpPolicy> = listOf(BilibiliHttpPolicy)

    val cookieJar: CookieJar = object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<okhttp3.Cookie>) {
            policies.forEach { policy ->
                policy.cookieJar?.saveFromResponse(url, cookies)
            }
        }

        override fun loadForRequest(url: HttpUrl): List<okhttp3.Cookie> {
            return policies.flatMap { policy ->
                policy.cookieJar?.loadForRequest(url).orEmpty()
            }
        }
    }

    fun apply(builder: Request.Builder, url: String) {
        policies.firstOrNull { it.canHandle(url) }?.apply(builder, url)
    }

    fun playbackHeaders(url: String): PlaybackHeaders {
        return policies.firstOrNull { it.canHandle(url) }?.playbackHeaders(url) ?: PlaybackHeaders()
    }

    fun probeReferer(streamUrl: String, referer: String): String {
        policies.forEach { policy ->
            if (policy.canHandle(streamUrl) || policy.canHandle(referer)) {
                policy.probeReferer(streamUrl, referer)?.let { return it }
            }
        }
        return referer.ifBlank { streamUrl }
    }
}
