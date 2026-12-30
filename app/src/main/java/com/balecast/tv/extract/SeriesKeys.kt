package com.balecast.tv.extract

import java.net.URI

data class SeriesMeta(
    val seriesKey: String = "",
    val seriesTitle: String = "",
    val episodeLabel: String = ""
)

object SeriesKeys {
    private val feifei = Regex("""^(.*)/play/(\d+)/(\d+)-(\d+)(?:\.html?)?$""", RegexOption.IGNORE_CASE)
    private val maccms = Regex("""^(.*)/(vodplay|play)/(\d+)-(\d+)-(\d+)(?:\.html?)?$""", RegexOption.IGNORE_CASE)
    private val trailingEpisode = Regex("""^(.*?)(?:/|-|_)(\d+)(?:\.html?)?$""", RegexOption.IGNORE_CASE)

    fun normalizeUrl(url: String): String {
        return url.trim().substringBefore('#').trimEnd('/').lowercase()
    }

    fun infer(url: String): String {
        bilibiliKey(url)?.let { return it }
        olevodKey(url)?.let { return it }
        cmsKey(url)?.let { return it }
        val normalized = normalizeUrl(AjaxEpisodeExtractor.stripEpisodeQuery(url))
        return if (normalized.isBlank()) "" else "url:$normalized"
    }

    fun relatedUrls(pageUrl: String, playlist: EpisodePlaylist, sources: List<com.balecast.tv.server.SourceItem>): List<String> {
        val urls = LinkedHashSet<String>()
        if (pageUrl.isNotBlank()) urls.add(pageUrl)
        playlist.episodes.forEach { if (it.url.isNotBlank()) urls.add(it.url) }
        sources.forEach { if (it.url.isNotBlank()) urls.add(it.url) }
        return urls.toList()
    }

    fun olevodKey(url: String): String? {
        val target = OlevodUrls.parse(url) ?: return null
        return OlevodUrls.seriesKey(target.vodId)
    }

    fun cmsKey(url: String): String? {
        val host = hostOf(url)
        val path = pathOf(url)
        if (host.isBlank() || path.isBlank()) return null
        feifei.matchEntire(path)?.let { match ->
            val prefix = match.groupValues[1].trimEnd('/')
            val id = match.groupValues[2]
            val seriesPath = if (prefix.isBlank()) "/play/$id" else "$prefix/play/$id"
            return "cms:$host:$seriesPath"
        }
        maccms.matchEntire(path)?.let { match ->
            val prefix = match.groupValues[1].trimEnd('/')
            val kind = match.groupValues[2].lowercase()
            val id = match.groupValues[3]
            val seriesPath = if (prefix.isBlank()) "/$kind/$id" else "$prefix/$kind/$id"
            return "cms:$host:$seriesPath"
        }
        return null
    }

    fun bilibiliKey(url: String): String? {
        if (!BilibiliUrls.isBilibili(url)) return null
        BilibiliUrls.seasonIdOf(url)?.let { return "bilibili:bangumi:$it" }
        BilibiliUrls.bvidOf(url)?.let { return "bilibili:bv:${it.lowercase()}" }
        BilibiliUrls.aidOf(url)?.let { return "bilibili:av:$it" }
        BilibiliUrls.epIdOf(url)?.let { return "bilibili:ep:$it" }
        return "bilibili:url:${normalizeUrl(url)}"
    }

    fun hostOf(url: String): String {
        return try {
            URI(url).host?.lowercase().orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    fun pathOf(url: String): String {
        return try {
            URI(url).path.orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    fun stripEpisodeTail(path: String): String {
        val match = trailingEpisode.matchEntire(path) ?: return path
        return match.groupValues[1].ifBlank { path }
    }
}
