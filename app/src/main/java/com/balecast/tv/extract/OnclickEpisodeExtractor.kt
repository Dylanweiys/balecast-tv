package com.balecast.tv.extract

import com.balecast.tv.server.EpisodeItem
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

data class OnclickEpisode(
    val slug: String,
    val title: String,
    val functionName: String,
    val active: Boolean
)

data class OnclickEpisodePlan(
    val playlist: EpisodePlaylist,
    val apiUrl: String,
    val slug: String,
    val pageUrl: String,
    val functionName: String
)

object OnclickEpisodeExtractor {
    const val HASH_KEY = "balecast_ep"

    private val onclickCall = Regex(
        """onclick\s*=\s*(?:"([^"]*)"|'([^']*)')""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val fnCall = Regex(
        """([A-Za-z_$][\w$]*)\s*\(\s*['"]([^'"]+)['"](?:\s*,\s*['"]([^'"]*)['"])?"""
    )
    private val classAttr = Regex("""class\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val activeClass = Regex("""(?:^|\s)(?:active|current|on|selected|cur)(?:\s|$)""", RegexOption.IGNORE_CASE)
    private val scriptBlock = Regex(
        """<script\b[^>]*>(.*?)</script>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val htmlTag = Regex("<[^>]+>")
    private val whitespace = Regex("\\s+")
    private val concatOpen = Regex(
        """(?:open|fetch)\s*\(\s*(?:['"]GET['"]\s*,\s*)?['"]([^'"]+)['"]\s*\+\s*[A-Za-z_$][\w$]*""",
        RegexOption.IGNORE_CASE
    )
    private val concatPlain = Regex("""['"]([^'"]+)['"]\s*\+\s*[A-Za-z_$][\w$]*""")
    private val templatePrefixRegex = Regex("""`([^`$]*)\$\{[A-Za-z_$][\w$]*\}[^`]*`""")
    private val functionStart = java.util.concurrent.ConcurrentHashMap<String, Regex>()
    private val topLevelCall = java.util.concurrent.ConcurrentHashMap<String, Regex>()

    fun slugOf(url: String): String {
        val hash = url.substringAfter('#', missingDelimiterValue = "")
        val query = url.substringBefore('#').substringAfter('?', missingDelimiterValue = "")
        slugFromPairs(hash)?.let { return it }
        slugFromPairs(query)?.let { return it }
        return ""
    }

    fun canonicalUrl(pageUrl: String, slug: String): String {
        val base = pageUrl.trim().substringBefore('#').trimEnd('/')
        return if (slug.isBlank()) base else "$base#$HASH_KEY=$slug"
    }

    fun fetchUrl(url: String): String = url.trim().substringBefore('#')

    fun extract(html: String, pageUrl: String, requestUrl: String = pageUrl): EpisodePlaylist {
        val plan = resolve(html, pageUrl, requestUrl) ?: return EpisodePlaylist()
        return plan.playlist
    }

    fun resolve(html: String, pageUrl: String, requestUrl: String = pageUrl): OnclickEpisodePlan? {
        val items = parseItems(html)
        if (items.size < 2) return null
        val grouped = items.groupBy { it.functionName }
            .filter { it.value.size >= 2 }
            .maxByOrNull { it.value.size }
            ?: return null
        val functionName = grouped.key
        val episodes = grouped.value.distinctBy { it.slug }
        if (episodes.size < 2) return null
        val prefix = apiPrefix(html, functionName) ?: return null
        val slug = currentSlug(episodes, html, functionName, requestUrl)
        val currentIndex = episodes.indexOfFirst { it.slug == slug }.let { if (it >= 0) it else 0 }
        val playlist = EpisodePlaylist(
            episodes = episodes.mapIndexed { index, item ->
                EpisodeItem(
                    title = item.title.ifBlank { item.slug },
                    url = canonicalUrl(pageUrl, item.slug),
                    current = index == currentIndex
                )
            },
            currentEpisodeIndex = currentIndex
        )
        val current = episodes[currentIndex]
        return OnclickEpisodePlan(
            playlist = playlist,
            apiUrl = absolutize(prefix + current.slug, pageUrl),
            slug = current.slug,
            pageUrl = canonicalUrl(pageUrl, current.slug),
            functionName = functionName
        )
    }

    fun apiUrlFor(html: String, pageUrl: String, requestUrl: String = pageUrl): String? {
        return resolve(html, pageUrl, requestUrl)?.apiUrl
    }

    private fun parseItems(html: String): List<OnclickEpisode> {
        val items = ArrayList<OnclickEpisode>()
        onclickCall.findAll(html).forEach { match ->
            val handler = match.groupValues[1].ifBlank { match.groupValues[2] }
            val call = fnCall.find(handler) ?: return@forEach
            val functionName = call.groupValues[1]
            val slug = call.groupValues[2].trim()
            if (slug.isBlank() || functionName in IGNORED_FUNCTIONS) return@forEach
            val explicitLabel = call.groupValues.getOrNull(3)?.trim().orEmpty()
            val windowStart = (match.range.first - 180).coerceAtLeast(0)
            val windowEnd = (match.range.last + 220).coerceAtMost(html.length)
            val window = html.substring(windowStart, windowEnd)
            val after = html.substring(match.range.last + 1, windowEnd)
            val inner = innerText(after)
            val title = explicitLabel.ifBlank { inner }.ifBlank { slug }
            val active = classAttr.find(window)?.groupValues?.getOrNull(1)?.let { activeClass.containsMatchIn(it) } == true
            items.add(OnclickEpisode(slug, cleanLabel(title), functionName, active))
        }
        return items
    }

    private fun currentSlug(
        episodes: List<OnclickEpisode>,
        html: String,
        functionName: String,
        requestUrl: String
    ): String {
        val override = slugOf(requestUrl)
        if (override.isNotBlank() && episodes.any { it.slug == override }) return override
        episodes.firstOrNull { it.active }?.slug?.let { return it }
        topLevelCallSlug(html, functionName, episodes)?.let { return it }
        return episodes.first().slug
    }

    private fun topLevelCallSlug(html: String, functionName: String, episodes: List<OnclickEpisode>): String? {
        val scripts = scriptBlock.findAll(html).joinToString("\n") { it.groupValues[1] }
        val source = scripts.ifBlank { html }
        val withoutFunctions = stripFunctionBodies(source, functionName)
        topLevelCall.getOrPut(functionName) {
            Regex(
                """(?:^|[^\w$])${Regex.escape(functionName)}\s*\(\s*['"]([^'"]+)['"]""",
                RegexOption.MULTILINE
            )
        }.findAll(withoutFunctions).forEach { match ->
            val slug = match.groupValues[1]
            if (episodes.any { it.slug == slug }) return slug
        }
        return null
    }

    private fun apiPrefix(html: String, functionName: String): String? {
        val body = functionBody(html, functionName) ?: return null
        concatPrefix(body)?.let { return it }
        templatePrefix(body)?.let { return it }
        return null
    }

    private fun concatPrefix(body: String): String? {
        val patterns = listOf(concatOpen, concatPlain)
        patterns.forEach { regex ->
            regex.find(body)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return null
    }

    private fun templatePrefix(body: String): String? {
        val match = templatePrefixRegex.find(body) ?: return null
        return match.groupValues[1].takeIf { it.isNotBlank() }
    }

    private fun functionBody(html: String, functionName: String): String? {
        val start = functionPattern(functionName).find(html) ?: return null
        val brace = html.indexOf('{', start.range.last)
        if (brace < 0) return null
        return sliceBalanced(html, brace)
    }

    private fun stripFunctionBodies(source: String, functionName: String): String {
        val start = functionPattern(functionName).find(source) ?: return source
        val brace = source.indexOf('{', start.range.last)
        if (brace < 0) return source
        val body = sliceBalanced(source, brace) ?: return source
        return source.replace(body, "{}")
    }

    private fun sliceBalanced(text: String, start: Int): String? {
        var depth = 0
        var inString: Char? = null
        var escape = false
        for (i in start until text.length) {
            val ch = text[i]
            if (inString != null) {
                when {
                    escape -> escape = false
                    ch == '\\' -> escape = true
                    ch == inString -> inString = null
                }
                continue
            }
            when (ch) {
                '"', '\'', '`' -> inString = ch
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return text.substring(start, i + 1)
                }
            }
        }
        return null
    }

    private fun innerText(after: String): String {
        val close = after.indexOf('>')
        val content = if (close >= 0) after.substring(close + 1) else after
        return cleanLabel(content.substringBefore('<'))
    }

    private fun cleanLabel(raw: String): String {
        return raw.replace(htmlTag, " ")
            .replace("&nbsp;", " ")
            .replace(whitespace, " ")
            .trim()
    }

    private fun functionPattern(functionName: String): Regex {
        return functionStart.getOrPut(functionName) {
            Regex("""function\s+${Regex.escape(functionName)}\s*\(""")
        }
    }

    private fun slugFromPairs(raw: String): String? {
        if (raw.isBlank()) return null
        raw.split('&', ';').forEach { part ->
            val key = part.substringBefore('=').trim()
            if (key.equals(HASH_KEY, ignoreCase = true)) {
                val value = part.substringAfter('=', missingDelimiterValue = "").trim()
                if (value.isNotBlank()) {
                    return try {
                        URLDecoder.decode(value, StandardCharsets.UTF_8.name())
                    } catch (_: Exception) {
                        value
                    }
                }
            }
        }
        return null
    }

    private fun absolutize(url: String, pageUrl: String): String {
        if (url.startsWith("http://", true) || url.startsWith("https://", true)) return url
        return try {
            URI(fetchUrl(pageUrl)).resolve(url).toString()
        } catch (_: Exception) {
            url
        }
    }

    private val IGNORED_FUNCTIONS = setOf("void", "return")
}
