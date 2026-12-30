package com.balecast.tv.extract

import com.balecast.tv.server.EpisodeItem
import java.net.URI

data class EpisodePlaylist(
    val episodes: List<EpisodeItem> = emptyList(),
    val currentEpisodeIndex: Int = -1
) {
    fun withCurrent(pageUrl: String): EpisodePlaylist {
        if (episodes.isEmpty()) return this
        val index = episodes.indexOfFirst { sameUrl(it.url, pageUrl) }.let { if (it >= 0) it else currentEpisodeIndex }
        val safeIndex = index.coerceIn(0, episodes.lastIndex)
        return EpisodePlaylist(
            episodes = episodes.mapIndexed { i, item -> item.copy(current = i == safeIndex) },
            currentEpisodeIndex = safeIndex
        )
    }

    companion object {
        fun sameUrl(left: String, right: String): Boolean {
            return normalize(left) == normalize(right)
        }

        fun normalize(url: String): String {
            val trimmed = url.trim()
            val base = trimmed.substringBefore('#').trimEnd('/').lowercase()
            val slug = OnclickEpisodeExtractor.slugOf(trimmed)
            return if (slug.isBlank()) base else "$base#${OnclickEpisodeExtractor.HASH_KEY}=${slug.lowercase()}"
        }
    }
}

object EpisodeExtractor {
    private val anchor = Regex(
        """<a\b([^>]*)>(.*?)</a>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val hrefAttr = Regex("""href\s*=\s*['"]([^'"]+)['"]""", RegexOption.IGNORE_CASE)
    private val feifei = Regex("""^(.*)/play/(\d+)/(\d+)-(\d+)(\.html?)$""", RegexOption.IGNORE_CASE)
    private val maccms = Regex("""^(.*)/(vodplay|play)/(\d+)-(\d+)-(\d+)(\.html?)$""", RegexOption.IGNORE_CASE)
    private val generic = Regex("""^(.*?)(\d+)([^/\d]*)$""")
    private val htmlTag = Regex("<[^>]+>")
    private val whitespace = Regex("\\s+")

    fun extract(html: String, pageUrl: String): EpisodePlaylist {
        val current = canonicalize(pageUrl, pageUrl)
        val links = parseLinks(html, pageUrl)
        val matched = matchSiblings(current, links)
        val playlist = if (matched.size > 1) {
            matched
        } else {
            fallbackNext(html, pageUrl, current, links)
        }
        val deduped = dedupe(playlist)
        val index = deduped.indexOfFirst { EpisodePlaylist.sameUrl(it.url, current) }
        val withCurrent = if (index < 0 && current.isNotBlank()) {
            listOf(EpisodeItem(guessTitle(current), current, true)) + deduped
        } else {
            deduped
        }
        val currentIndex = withCurrent.indexOfFirst { EpisodePlaylist.sameUrl(it.url, current) }.coerceAtLeast(0)
        return EpisodePlaylist(
            episodes = withCurrent.mapIndexed { i, item -> item.copy(current = i == currentIndex) },
            currentEpisodeIndex = if (withCurrent.isEmpty()) -1 else currentIndex
        ).let { result ->
            if (result.episodes.size <= 1 && matched.isEmpty() && fallbackNext(html, pageUrl, current, links).size <= 1) {
                EpisodePlaylist()
            } else {
                result
            }
        }
    }

    private fun matchSiblings(currentUrl: String, links: List<EpisodeItem>): List<EpisodeItem> {
        val path = pathOf(currentUrl)
        feifei.matchEntire(path)?.let { match ->
            val prefix = "${match.groupValues[1]}/play/${match.groupValues[2]}/${match.groupValues[3]}-"
            val suffix = match.groupValues[5]
            return filterByPrefix(links, prefix, suffix)
        }
        maccms.matchEntire(path)?.let { match ->
            val prefix = "${match.groupValues[1]}/${match.groupValues[2]}/${match.groupValues[3]}-${match.groupValues[4]}-"
            val suffix = match.groupValues[6]
            return filterByPrefix(links, prefix, suffix)
        }
        generic.matchEntire(path)?.let { match ->
            val prefix = match.groupValues[1]
            val digits = match.groupValues[2]
            val suffix = match.groupValues[3]
            if (prefix.isNotBlank() && digits.length < 5 && !prefix.contains("/vod/", ignoreCase = true)) {
                val siblings = filterByPrefix(links, prefix, suffix)
                if (siblings.size > 1) return siblings
            }
        }
        return emptyList()
    }

    private fun filterByPrefix(links: List<EpisodeItem>, prefix: String, suffix: String): List<EpisodeItem> {
        val prefixLower = prefix.lowercase()
        val suffixLower = suffix.lowercase()
        return links.mapNotNull { item ->
            val path = pathOf(item.url)
            val lower = path.lowercase()
            if (!lower.startsWith(prefixLower) || (suffixLower.isNotBlank() && !lower.endsWith(suffixLower))) {
                return@mapNotNull null
            }
            val middle = path.substring(prefix.length, path.length - suffix.length)
            if (middle.length >= 5) return@mapNotNull null
            val episode = middle.toIntOrNull() ?: return@mapNotNull null
            item.copy(title = item.title.ifBlank { episode.toString().padStart(2, '0') }) to episode
        }.sortedBy { it.second }
            .map { it.first }
    }

    private fun fallbackNext(
        html: String,
        pageUrl: String,
        currentUrl: String,
        links: List<EpisodeItem>
    ): List<EpisodeItem> {
        val nextPath = nextPathFromHtml(html) ?: return emptyList()
        val nextUrl = canonicalize(nextPath, pageUrl)
        if (nextUrl.isBlank() || EpisodePlaylist.sameUrl(nextUrl, currentUrl)) return emptyList()
        val currentTitle = links.firstOrNull { EpisodePlaylist.sameUrl(it.url, currentUrl) }?.title ?: guessTitle(currentUrl)
        val nextTitle = links.firstOrNull { EpisodePlaylist.sameUrl(it.url, nextUrl) }?.title ?: "下一集"
        return listOf(
            EpisodeItem(currentTitle, currentUrl, true),
            EpisodeItem(nextTitle, nextUrl, false)
        )
    }

    private fun nextPathFromHtml(html: String): String? {
        val keys = listOf("next_path", "link_next")
        keys.forEach { key ->
            val value = JsonFields.stringField(html, key)?.trim().orEmpty()
            if (value.isNotBlank() && value != "/" && !value.startsWith("javascript:", ignoreCase = true)) {
                return HtmlStreamExtractor.unescape(value)
            }
        }
        return null
    }

    private fun parseLinks(html: String, pageUrl: String): List<EpisodeItem> {
        val result = ArrayList<EpisodeItem>()
        anchor.findAll(html).forEach { match ->
            val href = hrefAttr.find(match.groupValues[1])?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (href.isBlank() || href.startsWith("#") || href.startsWith("javascript:", ignoreCase = true)) return@forEach
            val absolute = canonicalize(href, pageUrl)
            if (absolute.isBlank()) return@forEach
            val title = cleanLabel(match.groupValues[2])
            result.add(EpisodeItem(title, absolute, false))
        }
        return result
    }

    private fun dedupe(items: List<EpisodeItem>): List<EpisodeItem> {
        val seen = LinkedHashSet<String>()
        val result = ArrayList<EpisodeItem>()
        items.forEach { item ->
            val key = EpisodePlaylist.normalize(item.url)
            if (seen.add(key)) result.add(item)
        }
        return result
    }

    private fun canonicalize(href: String, pageUrl: String): String {
        val raw = HtmlStreamExtractor.unescape(href.trim())
        if (raw.isBlank()) return ""
        return try {
            val resolved = if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) {
                URI(raw)
            } else {
                URI(pageUrl).resolve(raw)
            }
            resolved.toString().substringBefore('#')
        } catch (_: Exception) {
            raw
        }
    }

    private fun pathOf(url: String): String {
        return try {
            URI(url).path.orEmpty()
        } catch (_: Exception) {
            url.substringAfter("://").substringAfter('/', missingDelimiterValue = url).let { "/$it" }.substringBefore('?')
        }
    }

    private fun cleanLabel(raw: String): String {
        return raw.replace(htmlTag, " ")
            .replace("&nbsp;", " ")
            .replace(whitespace, " ")
            .trim()
    }

    private fun guessTitle(url: String): String {
        val path = pathOf(url)
        val segment = path.substringAfterLast('/')
        return if (segment.all { it.isDigit() } && segment.length >= 5) "" else segment
    }
}
