package com.balecast.tv.extract

import com.balecast.tv.server.HttpParser
import com.balecast.tv.sniff.AdFilter
import com.balecast.tv.sniff.StreamClassifier
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

data class ExtractedPage(
    val title: String?,
    val streamUrl: String?,
    val source: String
)

object HtmlStreamExtractor {
    private val playerAssign = Regex(
        """(?:var|let|const)?\s*(cms_player|player_aaaa|player_data)\s*=\s*\{""",
        RegexOption.IGNORE_CASE
    )
    private val iframeSrc = Regex(
        """<iframe\b[^>]*\bsrc\s*=\s*["']([^"']+)["']""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val mediaSrc = Regex(
        """<(?:video|source)\b[^>]*\bsrc\s*=\s*["']([^"']+)["']""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val titleTag = Regex(
        """<title[^>]*>(.*?)</title>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val ogTitle = Regex(
        """<meta\b[^>]*(?:property|name)\s*=\s*["']og:title["'][^>]*content\s*=\s*["']([^"']+)["'][^>]*>|<meta\b[^>]*content\s*=\s*["']([^"']+)["'][^>]*(?:property|name)\s*=\s*["']og:title["'][^>]*>""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val absoluteUrl = Regex("""https?:\\?/\\?/[^"'\\\s<>]+""", RegexOption.IGNORE_CASE)
    private val nextKeys = listOf("next_url", "url_next", "link_next")

    fun extract(html: String, pageUrl: String = ""): ExtractedPage {
        val title = extractTitle(html)
        extractPlayerObject(html, "cms_player")?.let { obj ->
            playable(decodePlayerUrl(JsonFields.stringField(obj, "url").orEmpty(), encryptOf(obj)))
                ?.let { return ExtractedPage(title, absolutize(it, pageUrl), "cms_player") }
        }
        extractPlayerObject(html, "player_aaaa")?.let { obj ->
            playable(decodePlayerUrl(JsonFields.stringField(obj, "url").orEmpty(), encryptOf(obj)))
                ?.let { return ExtractedPage(title, absolutize(it, pageUrl), "player_aaaa") }
        }
        extractPlayerObject(html, "player_data")?.let { obj ->
            playable(decodePlayerUrl(JsonFields.stringField(obj, "url").orEmpty(), encryptOf(obj)))
                ?.let { return ExtractedPage(title, absolutize(it, pageUrl), "player_data") }
        }
        iframeSrc.findAll(html).forEach { match ->
            val src = unescape(match.groupValues[1])
            nestedStreamFromUrl(src)?.let { return ExtractedPage(title, it, "iframe") }
            playable(src)?.let { return ExtractedPage(title, absolutize(it, pageUrl), "iframe") }
        }
        mediaSrc.findAll(html).forEach { match ->
            playable(unescape(match.groupValues[1]))
                ?.let { return ExtractedPage(title, absolutize(it, pageUrl), "media") }
        }
        val excluded = nextStreamUrls(html)
        val candidates = absoluteUrl.findAll(html)
            .map { unescape(it.value).trimEnd('\\', '"', '\'', ',', ';') }
            .mapNotNull { playable(it) }
            .filter { it !in excluded }
            .toList()
        candidates.firstOrNull { StreamClassifier.looksLikeHls(it) }
            ?.let { return ExtractedPage(title, it, "html") }
        candidates.firstOrNull()
            ?.let { return ExtractedPage(title, it, "html") }
        return ExtractedPage(title, null, "none")
    }

    fun extractTitle(html: String): String? {
        val og = ogTitle.find(html)
        val ogRaw = og?.groupValues?.getOrNull(1).orEmpty().ifBlank { og?.groupValues?.getOrNull(2).orEmpty() }
        val ogClean = decodeHtml(ogRaw).replace(Regex("\\s+"), " ").trim()
        if (ogClean.isNotBlank()) return ogClean
        val raw = titleTag.find(html)?.groupValues?.getOrNull(1) ?: return null
        val cleaned = decodeHtml(raw).replace(Regex("\\s+"), " ").trim()
        return cleaned.ifBlank { null }
    }

    fun decodePlayerUrl(raw: String, encrypt: Int): String {
        var value = unescape(raw.trim())
        if (value.isEmpty()) return value
        value = when (encrypt) {
            1 -> urlDecode(value)
            2 -> {
                val decoded = decodeBase64(value)
                if (decoded != null) urlDecode(decoded) else urlDecode(value)
            }
            else -> value
        }
        return unescape(value).trim()
    }

    fun nestedStreamFromUrl(url: String): String? {
        val trimmed = unescape(url.trim())
        if (trimmed.isEmpty()) return null
        playable(trimmed)?.let { return it }
        val query = trimmed.substringAfter('?', missingDelimiterValue = "")
        if (query.isBlank()) return null
        val params = HttpParser.parseQuery(query.substringBefore('#'))
        val keys = listOf("url", "src", "play", "v", "video", "vid", "file", "source", "u")
        for (key in keys) {
            val raw = params[key] ?: continue
            val once = unescape(urlDecode(raw))
            playable(once)?.let { return it }
            val twice = unescape(urlDecode(once))
            playable(twice)?.let { return it }
        }
        return null
    }

    fun extractFromJsValue(raw: String, pageUrl: String = ""): String? {
        val value = unescape(raw.trim().trim('"'))
        if (value.isBlank() || value == "null" || value == "undefined") return null
        if (value.startsWith("{")) {
            val encrypt = encryptOf(value)
            playable(decodePlayerUrl(JsonFields.stringField(value, "url").orEmpty(), encrypt))
                ?.let { return absolutize(it, pageUrl) }
        }
        nestedStreamFromUrl(value)?.let { return absolutize(it, pageUrl) }
        return playable(value)?.let { absolutize(it, pageUrl) }
    }

    private fun extractPlayerObject(html: String, name: String): String? {
        playerAssign.findAll(html).forEach { match ->
            if (!match.groupValues[1].equals(name, ignoreCase = true)) return@forEach
            val start = html.indexOf('{', match.range.first)
            if (start < 0) return@forEach
            val obj = sliceObject(html, start) ?: return@forEach
            return obj
        }
        return null
    }

    private fun sliceObject(text: String, start: Int): String? {
        var depth = 0
        var inString = false
        var escape = false
        for (i in start until text.length) {
            val ch = text[i]
            if (inString) {
                when {
                    escape -> escape = false
                    ch == '\\' -> escape = true
                    ch == '"' -> inString = false
                }
                continue
            }
            when (ch) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return text.substring(start, i + 1)
                }
            }
        }
        return null
    }

    private fun encryptOf(obj: String): Int {
        return JsonFields.intField(obj, "encrypt") ?: 0
    }

    private fun nextStreamUrls(html: String): Set<String> {
        val result = LinkedHashSet<String>()
        nextKeys.forEach { key ->
            JsonFields.allStringFields(html, key).forEach { value ->
                playable(decodePlayerUrl(value, 0))?.let { result.add(it) }
            }
            val assign = Regex(
                """(?:var|let|const)?\s*$key\s*=\s*["']([^"']+)["']""",
                RegexOption.IGNORE_CASE
            )
            assign.findAll(html).forEach { match ->
                playable(decodePlayerUrl(match.groupValues[1], 0))?.let { result.add(it) }
            }
        }
        return result
    }

    private fun playable(url: String): String? {
        val cleaned = unescape(url.trim())
        if (!StreamClassifier.isHttpUrl(cleaned)) return null
        if (AdFilter.shouldReject(cleaned)) return null
        return if (StreamClassifier.isDirectStream(cleaned)) cleaned else null
    }

    private fun absolutize(url: String, pageUrl: String): String {
        if (StreamClassifier.isHttpUrl(url) || pageUrl.isBlank()) return url
        return try {
            java.net.URI(pageUrl).resolve(url).toString()
        } catch (_: Exception) {
            url
        }
    }

    fun unescape(value: String): String {
        return value
            .replace("\\/", "/")
            .replace("\\u002F", "/", ignoreCase = true)
            .replace("\\u002f", "/")
            .replace("&amp;", "&")
    }

    private fun urlDecode(value: String): String {
        return try {
            URLDecoder.decode(value, StandardCharsets.UTF_8.name())
        } catch (_: Exception) {
            value
        }
    }

    private fun decodeBase64(value: String): String? {
        val normalized = value.replace("\\s".toRegex(), "")
        return try {
            val bytes = try {
                java.util.Base64.getDecoder().decode(normalized)
            } catch (_: Throwable) {
                java.util.Base64.getMimeDecoder().decode(normalized)
            }
            String(bytes, StandardCharsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeHtml(value: String): String {
        return unescape(value)
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&nbsp;", " ")
            .replace(Regex("&#(\\d+);")) { match ->
                match.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: match.value
            }
            .replace(Regex("&#x([0-9a-fA-F]+);")) { match ->
                match.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: match.value
            }
    }
}

internal object JsonFields {
    fun stringField(json: String, key: String): String? {
        val regex = Regex(""""${Regex.escape(key)}"\s*:\s*"((?:\\.|[^"\\])*)"""")
        val match = regex.find(json) ?: return null
        return unescapeJson(match.groupValues[1])
    }

    fun intField(json: String, key: String): Int? {
        val regex = Regex(""""${Regex.escape(key)}"\s*:\s*"?(-?\d+)"?""")
        return regex.find(json)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    fun allStringFields(text: String, key: String): List<String> {
        val regex = Regex(""""${Regex.escape(key)}"\s*:\s*"((?:\\.|[^"\\])*)"""")
        return regex.findAll(text).map { unescapeJson(it.groupValues[1]) }.toList()
    }

    private fun unescapeJson(value: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            if (ch == '\\' && i + 1 < value.length) {
                when (val next = value[i + 1]) {
                    '/', '\\', '"' -> {
                        sb.append(next)
                        i += 2
                    }
                    'n' -> {
                        sb.append('\n'); i += 2
                    }
                    't' -> {
                        sb.append('\t'); i += 2
                    }
                    'u' -> {
                        if (i + 5 < value.length) {
                            val hex = value.substring(i + 2, i + 6)
                            val code = hex.toIntOrNull(16)
                            if (code != null) {
                                sb.append(code.toChar())
                                i += 6
                                continue
                            }
                        }
                        sb.append(next)
                        i += 2
                    }
                    else -> {
                        sb.append(next)
                        i += 2
                    }
                }
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }
}
