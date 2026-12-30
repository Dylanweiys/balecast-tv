package com.balecast.tv.sniff

import com.balecast.tv.extract.PlayerUrlDecoder
import java.net.URI
import java.util.Locale

object StreamUrlExtractor {
    private val absoluteUrl = Regex(
        """https?:\\?/\\?/[^\s"'<>\\]+""",
        RegexOption.IGNORE_CASE
    )
    private val protocolRelative = Regex(
        """(?<!:)//[A-Za-z0-9][^\s"'<>\\]+"""
    )
    private val relativeStream = Regex(
        """(?:\.\./|\./|/)[^\s"'<>\\]*\.(?:m3u8|m3u|mpd|mp4|flv|mkv|webm|m4v|mov)(?:\?[^\s"'<>\\]*)?""",
        RegexOption.IGNORE_CASE
    )
    private val imageExt = setOf("jpg", "jpeg", "png", "gif", "webp", "svg", "ico", "bmp", "avif")
    private val thumbnailMarkers = listOf(
        "/thumb",
        "/thumbnail",
        "/poster",
        "/sprite",
        "/preview.jpg",
        "/preview.png",
        "thumbnail.",
        "thumb."
    )

    fun extract(text: String, baseUrl: String = ""): List<String> {
        if (text.isBlank()) return emptyList()
        val unescaped = unescapePayload(text)
        val hits = ArrayList<Pair<Int, String>>()
        collectHits(absoluteUrl, unescaped, hits)
        collectHits(protocolRelative, unescaped, hits)
        collectHits(relativeStream, unescaped, hits, relative = true)
        val found = LinkedHashSet<String>()
        hits.sortedBy { it.first }.forEach { (_, raw) ->
            val cleaned = cleanCandidate(raw)
            val resolved = resolve(cleaned, baseUrl) ?: return@forEach
            if (accept(resolved)) found.add(resolved)
        }
        return found.toList()
    }

    fun isObviousNonStream(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        val path = lower.substringBefore('#').substringBefore('?')
        val ext = path.substringAfterLast('.', missingDelimiterValue = "")
        if (ext in imageExt) return true
        if (thumbnailMarkers.any { lower.contains(it) } && ext in imageExt) return true
        if (thumbnailMarkers.any { lower.contains(it) } && !StreamClassifier.isDirectStream(url)) return true
        if (StreamClassifier.isDecoyMedia(url)) return true
        return false
    }

    private fun collectHits(
        pattern: Regex,
        text: String,
        into: MutableList<Pair<Int, String>>,
        relative: Boolean = false
    ) {
        pattern.findAll(text).forEach { match ->
            if (relative && match.range.first > 0) {
                val prev = text[match.range.first - 1]
                if (prev.isLetterOrDigit() || prev == '.' || prev == '/' || prev == ':') return@forEach
            }
            into.add(match.range.first to match.value)
        }
    }

    private fun accept(url: String): Boolean {
        if (!StreamClassifier.isHttpUrl(url)) return false
        if (isObviousNonStream(url)) return false
        if (AdFilter.shouldReject(url)) return false
        return StreamClassifier.isDirectStream(url)
    }

    private fun cleanCandidate(raw: String): String {
        return PlayerUrlDecoder.unescape(raw.trim())
            .trimEnd('\\', '"', '\'', ',', ';', ')', ']', '}', '>')
            .trim()
    }

    private fun resolve(raw: String, baseUrl: String): String? {
        if (raw.isBlank()) return null
        val value = when {
            raw.startsWith("//") -> {
                val scheme = schemeOf(baseUrl).ifBlank { "https" }
                "$scheme:$raw"
            }
            else -> raw
        }
        if (StreamClassifier.isHttpUrl(value)) return value.substringBefore('#')
        if (baseUrl.isBlank()) return null
        return try {
            URI(baseUrl).resolve(value).toString().substringBefore('#')
        } catch (_: Exception) {
            null
        }
    }

    private fun schemeOf(url: String): String {
        return try {
            URI(url).scheme.orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    private fun unescapePayload(text: String): String {
        return PlayerUrlDecoder.unescape(text)
            .replace("\\u0026", "&", ignoreCase = true)
            .replace("&amp;", "&")
    }
}
