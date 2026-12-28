package com.balecast.tv.extract

import com.balecast.tv.server.EpisodeItem
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

object BilibiliUrls {
    private val bvid = Regex("""BV[0-9A-Za-z]+""", RegexOption.IGNORE_CASE)
    private val aid = Regex("""(?:/video/av|[?&]aid=)(\d+)""", RegexOption.IGNORE_CASE)
    private val epId = Regex("""/bangumi/play/ep(\d+)""", RegexOption.IGNORE_CASE)
    private val seasonId = Regex("""/bangumi/play/ss(\d+)""", RegexOption.IGNORE_CASE)

    fun isBilibili(url: String): Boolean {
        val host = hostOf(url)
        return host.contains("bilibili.com") || host == "b23.tv" || host.endsWith(".b23.tv")
    }

    fun bvidOf(url: String): String? = bvid.find(url)?.value

    fun aidOf(url: String): String? = aid.find(url)?.groupValues?.getOrNull(1)

    fun pageOf(url: String): Int {
        val query = url.substringAfter('?', missingDelimiterValue = "").substringBefore('#')
        val page = query.split('&').firstOrNull { it.startsWith("p=") }?.substringAfter("=")?.toIntOrNull()
        return page?.coerceAtLeast(1) ?: 1
    }

    fun epIdOf(url: String): String? = epId.find(url)?.groupValues?.getOrNull(1)

    fun seasonIdOf(url: String): String? = seasonId.find(url)?.groupValues?.getOrNull(1)

    fun canonicalEpisodeUrl(url: String): String {
        val bvid = bvidOf(url)
        if (!bvid.isNullOrBlank() && epIdOf(url) == null) {
            return "https://www.bilibili.com/video/$bvid?p=${pageOf(url)}"
        }
        val ep = epIdOf(url)
        if (!ep.isNullOrBlank()) return "https://www.bilibili.com/bangumi/play/ep$ep"
        return url.substringBefore('#')
    }

    fun hostOf(url: String): String {
        return try {
            URI(url).host?.lowercase().orEmpty()
        } catch (_: Exception) {
            ""
        }
    }
}

object BilibiliPlaylistParser {
    fun fromViewJson(json: String, pageUrl: String): EpisodePlaylist {
        val root = JSONObject(json)
        val data = root.optJSONObject("data") ?: return EpisodePlaylist()
        val bvid = data.optString("bvid").ifBlank { BilibiliUrls.bvidOf(pageUrl).orEmpty() }
        val pages = data.optJSONArray("pages") ?: JSONArray()
        if (pages.length() > 1 && bvid.isNotBlank()) {
            val currentPage = BilibiliUrls.pageOf(pageUrl)
            val episodes = buildList {
                for (i in 0 until pages.length()) {
                    val page = pages.optJSONObject(i) ?: continue
                    val index = page.optInt("page", i + 1)
                    val part = page.optString("part").trim()
                    val title = pageTitle(index, part)
                    add(
                        EpisodeItem(
                            title = title,
                            url = "https://www.bilibili.com/video/$bvid?p=$index",
                            current = index == currentPage
                        )
                    )
                }
            }
            val currentIndex = episodes.indexOfFirst { it.current }.coerceAtLeast(0)
            return EpisodePlaylist(episodes.mapIndexed { i, item -> item.copy(current = i == currentIndex) }, currentIndex)
        }
        val season = data.optJSONObject("ugc_season") ?: return EpisodePlaylist()
        val sections = season.optJSONArray("sections") ?: return EpisodePlaylist()
        val currentBvid = BilibiliUrls.bvidOf(pageUrl) ?: bvid
        val episodes = buildList {
            for (s in 0 until sections.length()) {
                val list = sections.optJSONObject(s)?.optJSONArray("episodes") ?: continue
                for (i in 0 until list.length()) {
                    val ep = list.optJSONObject(i) ?: continue
                    val epBvid = ep.optString("bvid")
                    if (epBvid.isBlank()) continue
                    val title = ep.optString("title").ifBlank { ep.optJSONObject("arc")?.optString("title").orEmpty() }
                        .ifBlank { "第${size + 1}集" }
                    add(
                        EpisodeItem(
                            title = title.trim(),
                            url = "https://www.bilibili.com/video/$epBvid",
                            current = epBvid.equals(currentBvid, ignoreCase = true)
                        )
                    )
                }
            }
        }
        if (episodes.size <= 1) return EpisodePlaylist()
        val currentIndex = episodes.indexOfFirst { it.current }.coerceAtLeast(0)
        return EpisodePlaylist(episodes.mapIndexed { i, item -> item.copy(current = i == currentIndex) }, currentIndex)
    }

    fun fromSeasonJson(json: String, pageUrl: String): EpisodePlaylist {
        val root = JSONObject(json)
        val result = root.optJSONObject("result") ?: root.optJSONObject("data") ?: return EpisodePlaylist()
        val list = result.optJSONArray("episodes") ?: return EpisodePlaylist()
        val currentEp = BilibiliUrls.epIdOf(pageUrl)
        val episodes = buildList {
            for (i in 0 until list.length()) {
                val ep = list.optJSONObject(i) ?: continue
                val id = ep.opt("id")?.toString()?.substringBefore('.') ?: continue
                val shortTitle = ep.optString("title").trim()
                val longTitle = ep.optString("long_title").trim()
                val title = listOf(shortTitle, longTitle).filter { it.isNotBlank() }.joinToString(" ")
                    .ifBlank { "第${i + 1}集" }
                add(
                    EpisodeItem(
                        title = title,
                        url = "https://www.bilibili.com/bangumi/play/ep$id",
                        current = currentEp != null && currentEp == id
                    )
                )
            }
        }
        if (episodes.size <= 1) return EpisodePlaylist()
        val currentIndex = episodes.indexOfFirst { it.current }.let { if (it >= 0) it else 0 }
        return EpisodePlaylist(episodes.mapIndexed { i, item -> item.copy(current = i == currentIndex) }, currentIndex)
    }

    fun fromInitialState(html: String, pageUrl: String): EpisodePlaylist {
        val json = extractInitialState(html) ?: return EpisodePlaylist()
        return try {
            val root = JSONObject(json)
            val videoData = root.optJSONObject("videoData")
            if (videoData != null) {
                val wrapped = JSONObject().put("data", videoData).toString()
                val parsed = fromViewJson(wrapped, pageUrl)
                if (parsed.episodes.size > 1) return parsed
            }
            val epList = root.optJSONArray("epList")
            if (epList != null) {
                val wrapped = JSONObject().put("result", JSONObject().put("episodes", epList)).toString()
                val parsed = fromSeasonJson(wrapped, pageUrl)
                if (parsed.episodes.size > 1) return parsed
            }
            EpisodePlaylist()
        } catch (_: Exception) {
            EpisodePlaylist()
        }
    }

    fun extractInitialState(html: String): String? {
        val markers = listOf("window.__INITIAL_STATE__=", "window.__INITIAL_STATE__ =")
        val startMarker = markers.firstOrNull { html.contains(it) } ?: return null
        val start = html.indexOf(startMarker) + startMarker.length
        val from = html.indexOf('{', start)
        if (from < 0) return null
        var depth = 0
        var inString = false
        var escape = false
        for (i in from until html.length) {
            val ch = html[i]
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
                    if (depth == 0) return html.substring(from, i + 1)
                }
            }
        }
        return null
    }

    fun apiOk(json: String): Boolean {
        return try {
            JSONObject(json).optInt("code", -1) == 0
        } catch (_: Exception) {
            false
        }
    }

    fun titleOf(json: String): String {
        return try {
            JSONObject(json).optJSONObject("data")?.optString("title").orEmpty().trim()
        } catch (_: Exception) {
            ""
        }
    }

    fun cidForPage(json: String, page: Int): Long {
        return try {
            val data = JSONObject(json).optJSONObject("data") ?: return 0L
            val pages = data.optJSONArray("pages") ?: JSONArray()
            for (i in 0 until pages.length()) {
                val item = pages.optJSONObject(i) ?: continue
                if (item.optInt("page", i + 1) == page) {
                    val cid = item.optLong("cid")
                    if (cid > 0L) return cid
                }
            }
            data.optLong("cid")
        } catch (_: Exception) {
            0L
        }
    }

    fun playUrls(json: String): List<String> {
        return try {
            val root = JSONObject(json)
            val data = root.optJSONObject("data") ?: root.optJSONObject("result") ?: return emptyList()
            val durl = data.optJSONArray("durl") ?: return emptyList()
            val urls = ArrayList<String>()
            for (i in 0 until durl.length()) {
                val item = durl.optJSONObject(i) ?: continue
                val primary = item.optString("url").trim()
                if (primary.isNotBlank()) urls.add(primary)
                val backups = item.optJSONArray("backup_url") ?: item.optJSONArray("backupUrl")
                if (backups != null) {
                    for (j in 0 until backups.length()) {
                        val backup = backups.optString(j).trim()
                        if (backup.isNotBlank()) urls.add(backup)
                    }
                }
            }
            urls.distinct()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun bangumiCid(json: String, pageUrl: String): Pair<String, Long> {
        return try {
            val root = JSONObject(json)
            val result = root.optJSONObject("result") ?: root.optJSONObject("data") ?: return "" to 0L
            val episodes = result.optJSONArray("episodes") ?: return "" to 0L
            val currentEp = BilibiliUrls.epIdOf(pageUrl)
            var fallbackId = ""
            var fallbackCid = 0L
            for (i in 0 until episodes.length()) {
                val ep = episodes.optJSONObject(i) ?: continue
                val id = ep.opt("id")?.toString()?.substringBefore('.').orEmpty()
                val cid = ep.optLong("cid")
                if (fallbackId.isBlank()) {
                    fallbackId = id
                    fallbackCid = cid
                }
                if (currentEp != null && currentEp == id) return id to cid
            }
            fallbackId to fallbackCid
        } catch (_: Exception) {
            "" to 0L
        }
    }

    fun seriesMetaFromView(json: String, pageUrl: String): SeriesMeta {
        return try {
            val data = JSONObject(json).optJSONObject("data") ?: return SeriesMeta()
            val bvid = data.optString("bvid").ifBlank { BilibiliUrls.bvidOf(pageUrl).orEmpty() }
            val title = data.optString("title").trim()
            val pages = data.optJSONArray("pages") ?: JSONArray()
            val page = BilibiliUrls.pageOf(pageUrl)
            var part = ""
            for (i in 0 until pages.length()) {
                val item = pages.optJSONObject(i) ?: continue
                if (item.optInt("page", i + 1) == page) {
                    part = item.optString("part").trim()
                    break
                }
            }
            val season = data.optJSONObject("ugc_season")
            val pagesAreSeries = pages.length() > 1
            if (!pagesAreSeries && season != null) {
                val seasonId = season.opt("id")?.toString()?.substringBefore('.').orEmpty()
                    .ifBlank { season.opt("season_id")?.toString()?.substringBefore('.').orEmpty() }
                val seasonTitle = season.optString("title").trim().ifBlank { title }
                val episodeLabel = currentUgcEpisodeTitle(season, BilibiliUrls.bvidOf(pageUrl) ?: bvid)
                    .ifBlank { part.ifBlank { title } }
                val key = if (seasonId.isNotBlank()) "bilibili:ugc_season:$seasonId" else SeriesKeys.infer(pageUrl)
                return SeriesMeta(key, seasonTitle, episodeLabel)
            }
            val episodeLabel = part.ifBlank { if (pagesAreSeries) "P$page" else "" }
            val key = if (bvid.isNotBlank()) "bilibili:bv:${bvid.lowercase()}" else SeriesKeys.infer(pageUrl)
            SeriesMeta(key, title, episodeLabel)
        } catch (_: Exception) {
            SeriesMeta()
        }
    }

    fun seriesMetaFromSeason(json: String, pageUrl: String): SeriesMeta {
        return try {
            val root = JSONObject(json)
            val result = root.optJSONObject("result") ?: root.optJSONObject("data") ?: return SeriesMeta()
            val seasonId = result.opt("season_id")?.toString()?.substringBefore('.').orEmpty()
                .ifBlank { BilibiliUrls.seasonIdOf(pageUrl).orEmpty() }
            val seasonTitle = result.optString("season_title").trim()
                .ifBlank { result.optString("title").trim() }
            val episodes = result.optJSONArray("episodes") ?: JSONArray()
            val currentEp = BilibiliUrls.epIdOf(pageUrl)
            var episodeLabel = ""
            for (i in 0 until episodes.length()) {
                val ep = episodes.optJSONObject(i) ?: continue
                val id = ep.opt("id")?.toString()?.substringBefore('.').orEmpty()
                if (currentEp != null && currentEp != id) continue
                val longTitle = ep.optString("long_title").trim()
                val shortTitle = ep.optString("title").trim()
                episodeLabel = longTitle.ifBlank { shortTitle }
                if (currentEp != null) break
            }
            val key = if (seasonId.isNotBlank()) "bilibili:bangumi:$seasonId" else SeriesKeys.infer(pageUrl)
            SeriesMeta(key, seasonTitle, episodeLabel)
        } catch (_: Exception) {
            SeriesMeta()
        }
    }

    private fun currentUgcEpisodeTitle(season: JSONObject, bvid: String): String {
        val sections = season.optJSONArray("sections") ?: return ""
        for (s in 0 until sections.length()) {
            val list = sections.optJSONObject(s)?.optJSONArray("episodes") ?: continue
            for (i in 0 until list.length()) {
                val ep = list.optJSONObject(i) ?: continue
                if (ep.optString("bvid").equals(bvid, ignoreCase = true)) {
                    return ep.optString("title").ifBlank { ep.optJSONObject("arc")?.optString("title").orEmpty() }.trim()
                }
            }
        }
        return ""
    }

    fun pageTitle(page: Int, part: String): String {
        val trimmed = part.trim()
        if (trimmed.isBlank()) return "P$page"
        val looksNamed = trimmed.startsWith("第") || trimmed.contains("集") ||
            trimmed.startsWith("P$page", ignoreCase = true)
        return if (looksNamed) trimmed else "P$page $trimmed".trim()
    }
}

data class BilibiliDirect(
    val title: String,
    val pageUrl: String,
    val streamUrl: String,
    val backups: List<String> = emptyList(),
    val playlist: EpisodePlaylist = EpisodePlaylist(),
    val seriesKey: String = "",
    val seriesTitle: String = "",
    val episodeLabel: String = ""
)

class BilibiliDirectExtractor(
    private val fetcher: PageLoader = PageFetcher()
) {
    fun resolve(pageUrl: String): BilibiliDirect? {
        val canonical = BilibiliUrls.canonicalEpisodeUrl(pageUrl)
        val epId = BilibiliUrls.epIdOf(pageUrl)
        val seasonId = BilibiliUrls.seasonIdOf(pageUrl)
        if (!epId.isNullOrBlank() || !seasonId.isNullOrBlank()) {
            return resolveBangumi(pageUrl, canonical, epId, seasonId)
        }
        val bvid = BilibiliUrls.bvidOf(pageUrl)
        val aid = BilibiliUrls.aidOf(pageUrl)
        if (bvid.isNullOrBlank() && aid.isNullOrBlank()) return null
        val viewUrl = if (!bvid.isNullOrBlank()) {
            "https://api.bilibili.com/x/web-interface/view?bvid=$bvid"
        } else {
            "https://api.bilibili.com/x/web-interface/view?aid=$aid"
        }
        val viewJson = fetchJson(viewUrl) ?: return null
        val resolvedBvid = BilibiliUrls.bvidOf(pageUrl)
            ?: try {
                org.json.JSONObject(viewJson).optJSONObject("data")?.optString("bvid").orEmpty()
            } catch (_: Exception) {
                ""
            }
        if (resolvedBvid.isBlank()) return null
        val page = BilibiliUrls.pageOf(pageUrl)
        val cid = BilibiliPlaylistParser.cidForPage(viewJson, page)
        if (cid <= 0L) return null
        val playJson = fetchJson(
            "https://api.bilibili.com/x/player/playurl?bvid=$resolvedBvid&cid=$cid&qn=80&fnval=1&platform=html5&high_quality=1"
        ) ?: return null
        val urls = BilibiliPlaylistParser.playUrls(playJson)
        val stream = urls.firstOrNull() ?: return null
        val playlist = BilibiliPlaylistParser.fromViewJson(viewJson, canonical)
        val title = BilibiliPlaylistParser.titleOf(viewJson)
        val meta = BilibiliPlaylistParser.seriesMetaFromView(viewJson, canonical)
        return BilibiliDirect(
            title = meta.seriesTitle.ifBlank { title },
            pageUrl = "https://www.bilibili.com/video/$resolvedBvid?p=$page",
            streamUrl = stream,
            backups = urls.drop(1),
            playlist = playlist,
            seriesKey = meta.seriesKey,
            seriesTitle = meta.seriesTitle.ifBlank { title },
            episodeLabel = meta.episodeLabel
        )
    }

    private fun resolveBangumi(
        @Suppress("UNUSED_PARAMETER") pageUrl: String,
        canonical: String,
        epId: String?,
        seasonId: String?
    ): BilibiliDirect? {
        val api = if (!epId.isNullOrBlank()) {
            "https://api.bilibili.com/pgc/view/web/season?ep_id=$epId"
        } else {
            "https://api.bilibili.com/pgc/view/web/season?season_id=$seasonId"
        }
        val seasonJson = fetchJson(api) ?: return null
        val (resolvedEp, cid) = BilibiliPlaylistParser.bangumiCid(seasonJson, canonical)
        val playEp = epId ?: resolvedEp
        if (playEp.isBlank() && cid <= 0L) return null
        val playUrl = if (playEp.isNotBlank()) {
            "https://api.bilibili.com/pgc/player/web/playurl?ep_id=$playEp&qn=80&fnval=1&platform=html5"
        } else {
            "https://api.bilibili.com/pgc/player/web/playurl?cid=$cid&qn=80&fnval=1&platform=html5"
        }
        val playJson = fetchJson(playUrl) ?: return null
        val urls = BilibiliPlaylistParser.playUrls(playJson)
        val stream = urls.firstOrNull() ?: return null
        val playlist = BilibiliPlaylistParser.fromSeasonJson(seasonJson, canonical)
        val title = try {
            val result = org.json.JSONObject(seasonJson).optJSONObject("result")
                ?: org.json.JSONObject(seasonJson).optJSONObject("data")
            result?.optString("title").orEmpty().ifBlank { result?.optString("season_title").orEmpty() }
        } catch (_: Exception) {
            ""
        }
        val resolvedPage = if (playEp.isNotBlank()) {
            "https://www.bilibili.com/bangumi/play/ep$playEp"
        } else {
            canonical
        }
        val meta = BilibiliPlaylistParser.seriesMetaFromSeason(seasonJson, canonical)
        return BilibiliDirect(
            title = meta.seriesTitle.ifBlank { title },
            pageUrl = resolvedPage,
            streamUrl = stream,
            backups = urls.drop(1),
            playlist = playlist,
            seriesKey = meta.seriesKey,
            seriesTitle = meta.seriesTitle.ifBlank { title },
            episodeLabel = meta.episodeLabel
        )
    }

    private fun fetchJson(url: String): String? {
        val body = when (val fetched = fetcher.fetch(url)) {
            is FetchResult.Ok -> fetched.body
            else -> null
        } ?: return null
        return if (BilibiliPlaylistParser.apiOk(body)) body else null
    }
}

class BilibiliPlaylistExtractor(
    private val fetcher: PageLoader = PageFetcher()
) {
    fun extract(pageUrl: String, html: String = ""): EpisodePlaylist {
        val canonical = BilibiliUrls.canonicalEpisodeUrl(pageUrl)
        val epId = BilibiliUrls.epIdOf(pageUrl)
        val seasonId = BilibiliUrls.seasonIdOf(pageUrl)
        if (!epId.isNullOrBlank() || !seasonId.isNullOrBlank()) {
            val api = if (!epId.isNullOrBlank()) {
                "https://api.bilibili.com/pgc/view/web/season?ep_id=$epId"
            } else {
                "https://api.bilibili.com/pgc/view/web/season?season_id=$seasonId"
            }
            fetchJson(api)?.let { json ->
                val parsed = BilibiliPlaylistParser.fromSeasonJson(json, canonical)
                if (parsed.episodes.size > 1) return parsed
            }
        }
        val bvid = BilibiliUrls.bvidOf(pageUrl)
        if (!bvid.isNullOrBlank()) {
            fetchJson("https://api.bilibili.com/x/web-interface/view?bvid=$bvid")?.let { json ->
                val parsed = BilibiliPlaylistParser.fromViewJson(json, canonical)
                if (parsed.episodes.size > 1) return parsed
            }
        }
        if (html.isNotBlank()) {
            val fallback = BilibiliPlaylistParser.fromInitialState(html, canonical)
            if (fallback.episodes.size > 1) return fallback
        }
        return EpisodePlaylist()
    }

    private fun fetchJson(url: String): String? {
        val body = when (val fetched = fetcher.fetch(url)) {
            is FetchResult.Ok -> fetched.body
            else -> null
        } ?: return null
        return if (BilibiliPlaylistParser.apiOk(body)) body else null
    }
}
