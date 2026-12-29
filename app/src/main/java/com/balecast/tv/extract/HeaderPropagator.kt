package com.balecast.tv.extract

import com.balecast.tv.PlaybackCoordinator
import java.net.URI

data class FetchContext(
    val referer: String = "",
    val cookie: String = "",
    val userAgent: String = ""
)

object HeaderPropagator {
    fun originOf(url: String): String {
        return try {
            val uri = URI(url)
            val scheme = uri.scheme ?: return ""
            val host = uri.host ?: return ""
            val port = uri.port
            if (port > 0 && port != 80 && port != 443) "$scheme://$host:$port" else "$scheme://$host"
        } catch (_: Exception) {
            ""
        }
    }

    fun playbackHeaders(
        pageUrl: String,
        referer: String = pageUrl,
        cookie: String = "",
        userAgent: String = PlaybackCoordinator.DEFAULT_UA,
        origin: String = originOf(referer.ifBlank { pageUrl })
    ): PlaybackHeaders {
        val resolvedReferer = referer.ifBlank { pageUrl }
        return PlaybackHeaders(
            referer = resolvedReferer,
            origin = origin.ifBlank { originOf(resolvedReferer) },
            userAgent = userAgent.ifBlank { PlaybackCoordinator.DEFAULT_UA },
            cookie = cookie
        )
    }

    fun mergeCookies(existing: String, setCookieHeaders: List<String>): String {
        val jar = LinkedHashMap<String, String>()
        parseCookieHeader(existing).forEach { (name, value) -> jar[name] = value }
        setCookieHeaders.forEach { header ->
            val pair = header.substringBefore(';').trim()
            val name = pair.substringBefore('=').trim()
            val value = pair.substringAfter('=', missingDelimiterValue = "").trim()
            if (name.isNotBlank()) jar[name] = value
        }
        return jar.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    fun parseCookieHeader(cookie: String): List<Pair<String, String>> {
        if (cookie.isBlank()) return emptyList()
        return cookie.split(';').mapNotNull { part ->
            val trimmed = part.trim()
            if (trimmed.isEmpty() || !trimmed.contains('=')) return@mapNotNull null
            trimmed.substringBefore('=').trim() to trimmed.substringAfter('=').trim()
        }
    }

    fun cookieHeaderFromSetCookie(setCookieHeaders: List<String>): String {
        return mergeCookies("", setCookieHeaders)
    }
}
