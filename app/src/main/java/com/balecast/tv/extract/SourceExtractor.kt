package com.balecast.tv.extract

import com.balecast.tv.server.SourceItem
import java.net.URI

data class DiscoveredSource(
    val name: String,
    val url: String,
    val sourceId: String,
    val original: Boolean
)

object SourceExtractor {
    private val anchor = Regex(
        """<a\b([^>]*)>(.*?)</a>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val hrefAttr = Regex("""href\s*=\s*['"]([^'"]+)['"]""", RegexOption.IGNORE_CASE)
    private val feifei = Regex("""^(.*)/play/(\d+)/(\d+)-(\d+)(\.html?)$""", RegexOption.IGNORE_CASE)
    private val maccms = Regex("""^(.*)/(vodplay|play)/(\d+)-(\d+)-(\d+)(\.html?)$""", RegexOption.IGNORE_CASE)
    private val tabHref = Regex("""^#(?:player|playlist|con_playlist_|tab)?[_-]?(\d+)$""", RegexOption.IGNORE_CASE)
    private val htmlTag = Regex("<[^>]+>")
    private val whitespace = Regex("\\s+")

    fun discover(html: String, pageUrl: String): List<DiscoveredSource> {
        val current = canonicalize(pageUrl, pageUrl)
        val path = pathOf(current)
        val labels = tabLabels(html)
        val links = parseLinks(html, pageUrl)
        val siblings = when {
            feifei.matchEntire(path) != null -> feifeiSiblings(path, current, links, labels)
            maccms.matchEntire(path) != null -> maccmsSiblings(path, current, links, labels)
            else -> emptyList()
        }
        if (siblings.isNotEmpty()) return siblings
        return listOf(
            DiscoveredSource(
                name = labels.values.firstOrNull().orEmpty().ifBlank { "默认线路" },
                url = current,
                sourceId = "1",
                original = true
            )
        )
    }

    fun toSourceItems(discovered: List<DiscoveredSource>): List<SourceItem> {
        return discovered.map {
            SourceItem(name = it.name, url = it.url, original = it.original)
        }
    }

    private fun feifeiSiblings(
        path: String,
        current: String,
        links: List<Pair<String, String>>,
        labels: Map<Int, String>
    ): List<DiscoveredSource> {
        val match = feifei.matchEntire(path) ?: return emptyList()
        val prefix = match.groupValues[1]
        val showId = match.groupValues[2]
        val currentSource = match.groupValues[3]
        val episode = match.groupValues[4]
        val suffix = match.groupValues[5]
        val found = LinkedHashMap<String, String>()
        links.forEach { (url, _) ->
            val siblingPath = pathOf(url)
            val sibling = feifei.matchEntire(siblingPath) ?: return@forEach
            if (sibling.groupValues[1].equals(prefix, true) &&
                sibling.groupValues[2] == showId &&
                sibling.groupValues[4] == episode &&
                sibling.groupValues[5].equals(suffix, true)
            ) {
                found.putIfAbsent(sibling.groupValues[3], url)
            }
        }
        found.putIfAbsent(currentSource, current)
        return found.entries
            .sortedBy { it.key.toIntOrNull() ?: Int.MAX_VALUE }
            .mapIndexed { index, entry ->
                val sourceNum = entry.key.toIntOrNull() ?: (index + 1)
                DiscoveredSource(
                    name = labels[sourceNum] ?: labels[index + 1] ?: "线路$sourceNum",
                    url = entry.value,
                    sourceId = entry.key,
                    original = EpisodePlaylist.sameUrl(entry.value, current)
                )
            }
    }

    private fun maccmsSiblings(
        path: String,
        current: String,
        links: List<Pair<String, String>>,
        labels: Map<Int, String>
    ): List<DiscoveredSource> {
        val match = maccms.matchEntire(path) ?: return emptyList()
        val prefix = match.groupValues[1]
        val route = match.groupValues[2]
        val showId = match.groupValues[3]
        val currentSource = match.groupValues[4]
        val episode = match.groupValues[5]
        val suffix = match.groupValues[6]
        val found = LinkedHashMap<String, String>()
        links.forEach { (url, _) ->
            val siblingPath = pathOf(url)
            val sibling = maccms.matchEntire(siblingPath) ?: return@forEach
            if (sibling.groupValues[1].equals(prefix, true) &&
                sibling.groupValues[2].equals(route, true) &&
                sibling.groupValues[3] == showId &&
                sibling.groupValues[5] == episode &&
                sibling.groupValues[6].equals(suffix, true)
            ) {
                found.putIfAbsent(sibling.groupValues[4], url)
            }
        }
        found.putIfAbsent(currentSource, current)
        return found.entries
            .sortedBy { it.key.toIntOrNull() ?: Int.MAX_VALUE }
            .mapIndexed { index, entry ->
                val sourceNum = entry.key.toIntOrNull() ?: (index + 1)
                DiscoveredSource(
                    name = labels[sourceNum] ?: labels[index + 1] ?: "线路$sourceNum",
                    url = entry.value,
                    sourceId = entry.key,
                    original = EpisodePlaylist.sameUrl(entry.value, current)
                )
            }
    }

    private fun tabLabels(html: String): Map<Int, String> {
        val labels = LinkedHashMap<Int, String>()
        var sequential = 1
        anchor.findAll(html).forEach { match ->
            val href = hrefAttr.find(match.groupValues[1])?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val title = cleanLabel(match.groupValues[2])
            if (title.isBlank()) return@forEach
            val tab = tabHref.matchEntire(href)
            if (tab != null) {
                val index = tab.groupValues[1].toIntOrNull() ?: sequential
                labels.putIfAbsent(index, title)
                sequential++
                return@forEach
            }
            if (href.startsWith("#") && title.length <= 12) {
                labels.putIfAbsent(sequential, title)
                sequential++
            }
        }
        return labels
    }

    private fun parseLinks(html: String, pageUrl: String): List<Pair<String, String>> {
        val result = ArrayList<Pair<String, String>>()
        anchor.findAll(html).forEach { match ->
            val href = hrefAttr.find(match.groupValues[1])?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (href.isBlank() || href.startsWith("#") || href.startsWith("javascript:", ignoreCase = true)) return@forEach
            val absolute = canonicalize(href, pageUrl)
            if (absolute.isBlank()) return@forEach
            result.add(absolute to cleanLabel(match.groupValues[2]))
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
}
