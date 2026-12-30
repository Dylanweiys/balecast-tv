package com.balecast.tv.extract

import com.balecast.tv.net.HttpClients
import com.balecast.tv.server.LanServerService
import com.balecast.tv.sniff.StreamClassifier
import okhttp3.Request
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class M3u8ProxySession(
    val streamUrl: String,
    val headers: PlaybackHeaders
)

object M3u8Proxy {
    const val CACHE_TTL_MS = 45_000L
    const val CACHE_MAX_ENTRIES = 32

    private val sessions = ConcurrentHashMap<String, M3u8ProxySession>()
    private val playlistCache = object : LinkedHashMap<String, CachedPlaylist>(CACHE_MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedPlaylist>?): Boolean {
            return size > CACHE_MAX_ENTRIES
        }
    }
    @Volatile
    internal var clock: () -> Long = { System.currentTimeMillis() }

    fun playbackUrl(streamUrl: String, headers: PlaybackHeaders, port: Int = LanServerService.port): String {
        if (!StreamClassifier.looksLikeHls(streamUrl) && !streamUrl.contains(".m3u8", ignoreCase = true)) {
            return streamUrl
        }
        if (isProxyUrl(streamUrl)) return streamUrl
        val bound = if (port > 0) port else 8080
        val token = register(streamUrl, headers)
        return "http://127.0.0.1:$bound/proxy/m3u8?id=$token&url=${encode(streamUrl)}"
    }

    fun isProxyUrl(url: String): Boolean {
        return url.contains("/proxy/m3u8")
    }

    fun register(streamUrl: String, headers: PlaybackHeaders): String {
        val token = UUID.randomUUID().toString().replace("-", "")
        sessions[token] = M3u8ProxySession(streamUrl, headers)
        sessions[streamUrl] = M3u8ProxySession(streamUrl, headers)
        return token
    }

    fun resolve(query: Map<String, String>): M3u8ProxySession? {
        val token = query["id"].orEmpty()
        if (token.isNotBlank()) sessions[token]?.let { return it }
        val url = query["url"].orEmpty()
        if (url.isBlank() || !StreamClassifier.isHttpUrl(url)) return null
        sessions[url]?.let { return it }
        return M3u8ProxySession(
            streamUrl = url,
            headers = PlaybackHeaders(
                referer = query["referer"].orEmpty(),
                origin = query["origin"].orEmpty(),
                userAgent = query["ua"].orEmpty(),
                cookie = query["cookie"].orEmpty()
            )
        )
    }

    fun render(session: M3u8ProxySession, fetchPlaylist: (String, PlaybackHeaders) -> String? = ::fetchRemote): String? {
        val key = cacheKey(session)
        cachedPlaylist(key)?.let { return it }
        val body = try {
            fetchPlaylist(session.streamUrl, session.headers)
        } catch (_: Exception) {
            null
        } ?: return null
        if (!body.trimStart().startsWith("#EXTM3U")) return null
        val filtered = M3u8AdFilter.filter(body, session.streamUrl)
        val playlist = if (M3u8AdFilter.isMasterPlaylist(filtered.playlist)) {
            rewriteMasterVariants(filtered.playlist, session)
        } else {
            filtered.playlist
        }
        storePlaylist(key, playlist)
        return playlist
    }

    fun rewriteMasterVariants(playlist: String, session: M3u8ProxySession): String {
        val port = LanServerService.port.takeIf { it > 0 } ?: 8080
        return playlist.lineSequence().joinToString("\n") { raw ->
            val line = raw.trim()
            if (line.isNotEmpty() && !line.startsWith("#")) {
                val absolute = M3u8AdFilter.absolutize(line, session.streamUrl)
                playbackUrl(absolute, session.headers, port)
            } else {
                raw
            }
        }
    }

    fun fetchRemote(url: String, headers: PlaybackHeaders): String? {
        val builder = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", headers.userAgent.ifBlank { HttpClients.CHROME_MOBILE_UA })
            .header("Accept", "*/*")
        if (headers.referer.isNotBlank()) builder.header("Referer", headers.referer)
        if (headers.origin.isNotBlank()) builder.header("Origin", headers.origin)
        if (headers.cookie.isNotBlank()) builder.header("Cookie", headers.cookie)
        com.balecast.tv.net.SiteHttpPolicies.apply(builder, url)
        return try {
            HttpClients.probe().newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) return null
                response.body?.string()
            }
        } catch (_: Exception) {
            null
        }
    }

    internal fun cacheKey(session: M3u8ProxySession): String {
        val normalized = session.streamUrl.trim().substringBefore('#')
        val headers = session.headers
        return listOf(
            normalized,
            headers.referer,
            headers.origin,
            headers.userAgent,
            headers.cookie
        ).joinToString("|")
    }

    internal fun clearCache() {
        synchronized(playlistCache) {
            playlistCache.clear()
        }
    }

    internal fun cacheSize(): Int {
        synchronized(playlistCache) {
            return playlistCache.size
        }
    }

    private fun cachedPlaylist(key: String): String? {
        val now = clock()
        synchronized(playlistCache) {
            val entry = playlistCache[key] ?: return null
            if (now - entry.storedAtMs >= CACHE_TTL_MS) {
                playlistCache.remove(key)
                return null
            }
            return entry.playlist
        }
    }

    private fun storePlaylist(key: String, playlist: String) {
        synchronized(playlistCache) {
            playlistCache[key] = CachedPlaylist(playlist, clock())
        }
    }

    private fun encode(value: String): String {
        return URLEncoder.encode(value, StandardCharsets.UTF_8.name())
    }

    private data class CachedPlaylist(
        val playlist: String,
        val storedAtMs: Long
    )
}
