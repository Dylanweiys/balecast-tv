package com.balecast.tv.net

import android.util.Log
import com.balecast.tv.extract.BilibiliUrls
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

object BilibiliSession {
    const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.6099.210 Safari/537.36"
    const val REFERER = "https://www.bilibili.com/"
    const val ORIGIN = "https://www.bilibili.com"

    private val cookies = ConcurrentHashMap<String, String>()
    @Volatile private var ready = false

    val cookieJar: CookieJar = object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            cookies.forEach { cookie ->
                if (cookie.name.isNotBlank() && cookie.value.isNotBlank()) {
                    BilibiliSession.cookies[cookie.name] = cookie.value
                }
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            if (!isBilibiliHost(url.host)) return emptyList()
            return cookies.mapNotNull { (name, value) ->
                Cookie.Builder()
                    .name(name)
                    .value(value)
                    .domain(cookieDomain(url.host))
                    .path("/")
                    .build()
            }
        }
    }

    fun isBilibiliRequest(url: String): Boolean {
        val host = BilibiliUrls.hostOf(url)
        return BilibiliUrls.isBilibili(url) ||
            host.contains("bilibili.com") ||
            host.contains("bilivideo.com") ||
            host.contains("hdslb.com") ||
            host == "b23.tv"
    }

    fun cookieHeader(): String {
        return cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    @Synchronized
    fun ensureCookies() {
        if (ready && cookies["buvid3"].orEmpty().isNotBlank()) return
        fetchSpi()
        if (cookies["buvid3"].isNullOrBlank()) {
            fetchHome()
        }
        if (cookies["b_nut"].isNullOrBlank()) {
            cookies["b_nut"] = (System.currentTimeMillis() / 1000L).toString()
        }
        ready = cookies["buvid3"].orEmpty().isNotBlank()
        Log.d(ConscryptSupport.TAG, "Bilibili cookies ready=$ready buvid3=${!cookies["buvid3"].isNullOrBlank()}")
    }

    fun apply(builder: Request.Builder, url: String, ensure: Boolean = true): Request.Builder {
        if (!isBilibiliRequest(url)) return builder
        if (ensure) ensureCookies()
        builder.header("User-Agent", DESKTOP_UA)
        builder.header("Referer", REFERER)
        builder.header("Origin", ORIGIN)
        builder.header("Accept-Language", "zh-CN,zh;q=0.9")
        val cookie = cookieHeader()
        if (cookie.isNotBlank()) builder.header("Cookie", cookie)
        return builder
    }

    fun parseSpi(json: String) {
        try {
            val data = JSONObject(json).optJSONObject("data") ?: return
            val buvid3 = data.optString("b_3")
            val buvid4 = data.optString("b_4")
            if (buvid3.isNotBlank()) cookies["buvid3"] = buvid3
            if (buvid4.isNotBlank()) cookies["buvid4"] = buvid4
        } catch (_: Exception) {
        }
    }

    private fun fetchSpi() {
        fetchText("https://api.bilibili.com/x/frontend/finger/spi")?.let { parseSpi(it) }
    }

    private fun fetchHome() {
        fetchText("https://www.bilibili.com/")
    }

    private fun fetchText(url: String): String? {
        return try {
            val request = apply(
                Request.Builder().url(url).get().header("Accept", "*/*"),
                url,
                ensure = false
            ).build()
            ResolveSession.execute(HttpClients.html(), request).use { response ->
                response.headers("Set-Cookie").forEach { raw ->
                    val pair = raw.substringBefore(';')
                    val name = pair.substringBefore('=').trim()
                    val value = pair.substringAfter('=', "").trim()
                    if (name.isNotBlank() && value.isNotBlank()) cookies[name] = value
                }
                response.body?.string()
            }
        } catch (e: Exception) {
            Log.e(ConscryptSupport.TAG, "Bilibili cookie fetch failed $url :: ${TlsLog.exceptionChain(e)}")
            null
        }
    }

    private fun isBilibiliHost(host: String): Boolean {
        val value = host.lowercase()
        return value.contains("bilibili.com") || value.contains("bilivideo.com") || value.contains("hdslb.com") || value == "b23.tv"
    }

    private fun cookieDomain(host: String): String {
        return if (host.contains("bilibili.com")) "bilibili.com" else host
    }
}
