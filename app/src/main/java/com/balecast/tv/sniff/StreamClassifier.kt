package com.balecast.tv.sniff

import java.net.URI
import java.util.Locale

enum class StreamKind {
    HLS,
    DASH,
    PROGRESSIVE,
    UNKNOWN
}

object StreamClassifier {
    private val progressiveExt = setOf("mp4", "flv", "mkv", "webm", "m4v", "mov")
    private val hlsMime = setOf(
        "application/vnd.apple.mpegurl",
        "application/x-mpegurl",
        "application/mpegurl",
        "audio/mpegurl",
        "audio/x-mpegurl",
        "application/x-mpeg"
    )
    private val dashMime = setOf(
        "application/dash+xml",
        "video/vnd.mpeg.dash.mpd"
    )
    private val videoMimePrefixes = listOf("video/")
    private val decoyMediaExt = setOf("mp4", "webm", "mov", "m4v")
    private val decoyBasename = Regex(
        "^(?:test|blank|dummy|empty|sample|probe|silent|placeholder|pixel|black|loading|intro[_-]?test)(?:[_-]?\\d+)?$"
    )

    fun isDirectStream(url: String): Boolean {
        val kind = classify(url, mimeType = null)
        return kind == StreamKind.HLS || kind == StreamKind.DASH || kind == StreamKind.PROGRESSIVE
    }

    fun isDecoyMedia(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        val lower = trimmed.lowercase(Locale.US)
        val path = pathOf(lower)
        val ext = extensionOf(path)
        if (ext !in decoyMediaExt) return false
        val filename = path.substringAfterLast('/')
        val base = filename.substringBeforeLast('.')
        if (base.isBlank()) return false
        return decoyBasename.matches(base)
    }

    fun classify(url: String, mimeType: String?): StreamKind {
        if (isDecoyMedia(url)) return StreamKind.UNKNOWN
        val mime = mimeType?.substringBefore(';')?.trim()?.lowercase(Locale.US).orEmpty()
        if (mime in hlsMime || mime.contains("mpegurl")) return StreamKind.HLS
        if (mime in dashMime || mime.contains("dash+xml")) return StreamKind.DASH
        if (videoMimePrefixes.any { mime.startsWith(it) } && mime != "video/mp2t") {
            if (looksLikeHls(url)) return StreamKind.HLS
            return StreamKind.PROGRESSIVE
        }

        val normalized = url.trim()
        if (normalized.isEmpty()) return StreamKind.UNKNOWN
        if (looksLikeHls(normalized)) return StreamKind.HLS
        if (looksLikeDash(normalized)) return StreamKind.DASH
        if (looksLikeProgressive(normalized)) return StreamKind.PROGRESSIVE
        return StreamKind.UNKNOWN
    }

    fun looksLikeHls(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        val path = pathOf(lower)
        val query = queryOf(lower)
        if (path.endsWith(".m3u8") || path.contains(".m3u8/") || path.endsWith(".m3u")) return true
        if (query.contains("type=m3u8") || query.contains("format=m3u8") || query.contains("application/vnd.apple.mpegurl")) return true
        if (path.contains("/hls/") && (path.contains("playlist") || path.endsWith("/index") || path.endsWith(".m3u8"))) return true
        return false
    }

    fun looksLikeDash(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        val path = pathOf(lower)
        val query = queryOf(lower)
        return path.endsWith(".mpd") || query.contains("dash+xml")
    }

    fun looksLikeProgressive(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        val path = pathOf(lower)
        val ext = extensionOf(path)
        return ext in progressiveExt
    }

    fun hostOf(url: String): String {
        return try {
            URI(url).host?.lowercase(Locale.US).orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    fun isHttpUrl(url: String): Boolean {
        val trimmed = url.trim()
        return trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
    }

    private fun pathOf(lowerUrl: String): String {
        val noFragment = lowerUrl.substringBefore('#')
        val noQuery = noFragment.substringBefore('?')
        val schemeIdx = noQuery.indexOf("://")
        val pathStart = if (schemeIdx >= 0) {
            val slash = noQuery.indexOf('/', schemeIdx + 3)
            if (slash >= 0) slash else noQuery.length
        } else {
            0
        }
        return if (pathStart < noQuery.length) noQuery.substring(pathStart) else "/"
    }

    private fun queryOf(lowerUrl: String): String {
        val noFragment = lowerUrl.substringBefore('#')
        val idx = noFragment.indexOf('?')
        return if (idx >= 0) noFragment.substring(idx + 1) else ""
    }

    private fun extensionOf(path: String): String {
        val last = path.substringAfterLast('/')
        val dot = last.lastIndexOf('.')
        return if (dot >= 0 && dot < last.length - 1) last.substring(dot + 1) else ""
    }
}
