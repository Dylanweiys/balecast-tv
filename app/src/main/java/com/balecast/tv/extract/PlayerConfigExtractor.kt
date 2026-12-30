package com.balecast.tv.extract

import com.balecast.tv.sniff.AdFilter
import com.balecast.tv.sniff.StreamClassifier

data class PlayerConfigHit(
    val streamUrl: String,
    val source: String,
    val title: String? = null
)

object PlayerConfigExtractor {
    private val quotedUrl = """["']([^"']+)["']"""
    private val dplayer = Regex(
        """new\s+DPlayer\s*\(\s*\{[\s\S]{0,4000}?video\s*:\s*\{[\s\S]{0,2000}?url\s*:\s*$quotedUrl""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val artplayer = Regex(
        """new\s+Artplayer\s*\(\s*\{[\s\S]{0,4000}?\burl\s*:\s*$quotedUrl""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val ckplayer = Regex(
        """(?:ckplayer|videoObject|video\s*:)\s*[\s\S]{0,400}?$quotedUrl""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val videoJsSrc = Regex(
        """(?:player|videojs\([^)]*\))\.src\s*\(\s*(?:\{[\s\S]{0,400}?src\s*:\s*)?$quotedUrl""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val jwFile = Regex(
        """jwplayer\s*\([^)]*\)\s*\.setup\s*\(\s*\{[\s\S]{0,4000}?(?:file|src)\s*:\s*$quotedUrl""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val jwSources = Regex(
        """sources\s*:\s*\[\s*\{[\s\S]{0,800}?(?:file|src)\s*:\s*$quotedUrl""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val mediaSrc = Regex(
        """<(?:video|source)\b[^>]*\bsrc\s*=\s*["']([^"']+)["']""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val jsonKeys = listOf("url", "m3u8", "mpd", "file", "src", "source", "playUrl", "play_url", "videoUrl")
    private val excludedJsonKeys = setOf("next_url", "url_next", "link_next")
    private val playerObjectAssign = java.util.concurrent.ConcurrentHashMap<String, Regex>()

    fun extract(html: String, pageUrl: String = ""): PlayerConfigHit? {
        macCms(html, pageUrl)?.let { return it }
        firstMatch(dplayer, html, pageUrl, "dplayer")?.let { return it }
        firstMatch(artplayer, html, pageUrl, "artplayer")?.let { return it }
        firstMatch(jwFile, html, pageUrl, "jwplayer")?.let { return it }
        firstMatch(jwSources, html, pageUrl, "jwplayer")?.let { return it }
        firstMatch(videoJsSrc, html, pageUrl, "videojs")?.let { return it }
        ckplayerHit(html, pageUrl)?.let { return it }
        mediaSrc.findAll(html).forEach { match ->
            playable(match.groupValues[1], pageUrl)?.let { return PlayerConfigHit(it, "media") }
        }
        jsonHit(html, pageUrl)?.let { return it }
        return null
    }

    fun macCms(html: String, pageUrl: String = ""): PlayerConfigHit? {
        listOf("cms_player", "player_aaaa", "player_data").forEach { name ->
            extractPlayerObject(html, name)?.let { obj ->
                val decoded = PlayerUrlDecoder.decodePlayerUrl(
                    JsonFields.stringField(obj, "url").orEmpty(),
                    JsonFields.intField(obj, "encrypt") ?: 0
                )
                playable(decoded, pageUrl)?.let { return PlayerConfigHit(it, name) }
            }
        }
        return null
    }

    private fun ckplayerHit(html: String, pageUrl: String): PlayerConfigHit? {
        if (!html.contains("ckplayer", ignoreCase = true) &&
            !html.contains("videoObject", ignoreCase = true)
        ) {
            return null
        }
        ckplayer.findAll(html).forEach { match ->
            playable(match.groupValues[1], pageUrl)?.let { return PlayerConfigHit(it, "ckplayer") }
        }
        return null
    }

    private fun jsonHit(html: String, pageUrl: String): PlayerConfigHit? {
        jsonKeys.filterNot { it in excludedJsonKeys }.forEach { key ->
            JsonFields.allStringFields(html, key).forEach { value ->
                playable(PlayerUrlDecoder.decodePlayerUrl(value, 0), pageUrl)
                    ?.let { return PlayerConfigHit(it, "json-$key") }
            }
        }
        return null
    }

    private fun firstMatch(regex: Regex, html: String, pageUrl: String, source: String): PlayerConfigHit? {
        regex.findAll(html).forEach { match ->
            playable(match.groupValues[1], pageUrl)?.let { return PlayerConfigHit(it, source) }
        }
        return null
    }

    private fun extractPlayerObject(html: String, name: String): String? {
        playerObjectAssign.getOrPut(name) {
            Regex(
                """(?:var|let|const)?\s*$name\s*=\s*\{""",
                RegexOption.IGNORE_CASE
            )
        }.findAll(html).forEach { match ->
            val start = html.indexOf('{', match.range.first)
            if (start < 0) return@forEach
            sliceObject(html, start)?.let { return it }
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

    fun playable(raw: String, pageUrl: String): String? {
        val cleaned = PlayerUrlDecoder.unescape(raw.trim())
        val nested = HtmlStreamExtractor.nestedStreamFromUrl(cleaned)
        val candidate = nested ?: cleaned
        val absolute = PlayerUrlDecoder.absolutize(candidate, pageUrl)
        if (!StreamClassifier.isHttpUrl(absolute)) return null
        if (AdFilter.shouldReject(absolute)) return null
        return if (StreamClassifier.isDirectStream(absolute)) absolute else null
    }
}
