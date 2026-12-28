package com.balecast.tv.extract

import java.net.URI

data class OlevodTarget(
    val host: String,
    val typeId: String,
    val vodId: String,
    val episodeIndex: Int?,
    val pageUrl: String
)

object OlevodUrls {
    private val player = Regex(
        """^/player/vod/(\d+)-(\d+)-(\d+)(?:\.html?)?$""",
        RegexOption.IGNORE_CASE
    )
    private val detailSlash = Regex(
        """^/detail/(\d+)-(\d+)(?:\.html?)?$""",
        RegexOption.IGNORE_CASE
    )
    private val detailsDash = Regex(
        """^/details-(\d+)-(\d+)(?:\.html?)?$""",
        RegexOption.IGNORE_CASE
    )
    private val detailPlain = Regex(
        """^/detail/(\d+)(?:\.html?)?$""",
        RegexOption.IGNORE_CASE
    )

    fun isOlevod(url: String): Boolean {
        val host = hostOf(url)
        return host == "olevod.com" || host.endsWith(".olevod.com") ||
            host == "olevod.tv" || host.endsWith(".olevod.tv") ||
            host == "olelive.com" || host.endsWith(".olelive.com")
    }

    fun parse(url: String): OlevodTarget? {
        if (!isOlevod(url)) return null
        return parsePath(hostOf(url).ifBlank { "www.olevod.com" }, pathOf(url), url)
    }

    fun parsePath(host: String, path: String, pageUrl: String = ""): OlevodTarget? {
        val url = pageUrl
        player.matchEntire(path)?.let { match ->
            return OlevodTarget(host, match.groupValues[1], match.groupValues[2], match.groupValues[3].toIntOrNull(), url)
        }
        detailSlash.matchEntire(path)?.let { match ->
            return OlevodTarget(host, match.groupValues[1], match.groupValues[2], null, url)
        }
        detailsDash.matchEntire(path)?.let { match ->
            return OlevodTarget(host, match.groupValues[1], match.groupValues[2], null, url)
        }
        detailPlain.matchEntire(path)?.let { match ->
            return OlevodTarget(host, "1", match.groupValues[1], null, url)
        }
        return null
    }

    fun episodeUrl(host: String, typeId: String, vodId: String, episodeIndex: Int): String {
        val safeHost = host.ifBlank { "www.olevod.com" }
        return "https://$safeHost/player/vod/$typeId-$vodId-$episodeIndex.html"
    }

    fun seriesKey(vodId: String): String = "olevod:$vodId"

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
}
