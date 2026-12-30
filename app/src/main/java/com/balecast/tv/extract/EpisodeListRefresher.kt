package com.balecast.tv.extract

fun interface EpisodeListRefresher {
    fun refresh(pageUrl: String): EpisodePlaylist?
}

class HttpEpisodeListRefresher(
    private val fetcher: PageLoader = PageFetcher(),
    private val bilibiliPlaylists: BilibiliPlaylistExtractor = BilibiliPlaylistExtractor(fetcher),
    private val olevodApiBase: String = "https://api.olelive.com",
    private val clockSeconds: () -> Long = { System.currentTimeMillis() / 1000L }
) : EpisodeListRefresher {
    override fun refresh(pageUrl: String): EpisodePlaylist? {
        val cleanUrl = pageUrl.trim()
        if (cleanUrl.isBlank()) return null
        return try {
            val playlist = when {
                BilibiliUrls.isBilibili(cleanUrl) -> bilibiliPlaylists.extract(cleanUrl)
                OlevodUrls.isOlevod(cleanUrl) -> refreshOlevod(cleanUrl)
                else -> refreshHtml(cleanUrl)
            }
            playlist.takeIf { it.episodes.size > 1 }
        } catch (_: Exception) {
            null
        }
    }

    private fun refreshHtml(pageUrl: String): EpisodePlaylist {
        val fetchUrl = OnclickEpisodeExtractor.fetchUrl(pageUrl)
        val fetched = fetcher.fetch(fetchUrl)
        if (fetched !is FetchResult.Ok) return EpisodePlaylist()
        val onclick = OnclickEpisodeExtractor.extract(fetched.body, fetchUrl, pageUrl)
        if (onclick.episodes.size > 1) return onclick.withCurrent(pageUrl)
        val ajax = AjaxEpisodeExtractor.extract(fetched.body, pageUrl, fetchUrl)
        if (ajax.episodes.size > 1) return ajax
        return EpisodeExtractor.extract(fetched.body, fetchUrl).withCurrent(pageUrl)
    }

    private fun refreshOlevod(pageUrl: String): EpisodePlaylist {
        val target = OlevodUrls.parse(pageUrl)
            ?: OlevodUrls.parsePath(OlevodUrls.hostOf(pageUrl), OlevodUrls.pathOf(pageUrl), pageUrl)
            ?: return EpisodePlaylist()
        val apiUrl = "$olevodApiBase/v1/pub/vod/detail/${target.vodId}/true?_vv=${OlevodSigner.vv(clockSeconds())}"
        val fetched = fetcher.fetch(apiUrl)
        if (fetched !is FetchResult.Ok) return EpisodePlaylist()
        val detail = OlevodDetailParser.parse(fetched.body) ?: return EpisodePlaylist()
        return OlevodDetailParser.playlist(detail, target).withCurrent(pageUrl)
    }
}
