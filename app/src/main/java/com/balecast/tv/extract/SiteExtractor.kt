package com.balecast.tv.extract

import com.balecast.tv.server.SourceItem

data class PlaybackHeaders(
    val referer: String = "",
    val origin: String = "",
    val userAgent: String = "",
    val cookie: String = ""
)

data class ExtractionRequest(
    val url: String,
    val forceSource: Boolean = false,
    val fetcher: PageLoader,
    val prober: StreamProber
)

sealed class ExtractionResult {
    data class Playable(
        val streamUrl: String,
        val title: String?,
        val source: String,
        val pageUrl: String,
        val playlist: EpisodePlaylist = EpisodePlaylist(),
        val sources: List<SourceItem> = emptyList(),
        val sourceName: String = "",
        val quality: String = "",
        val headers: PlaybackHeaders = PlaybackHeaders(),
        val backups: List<String> = emptyList(),
        val seriesKey: String = "",
        val seriesTitle: String = "",
        val episodeLabel: String = ""
    ) : ExtractionResult()

    data class Fallback(
        val title: String?,
        val detail: String,
        val playlist: EpisodePlaylist = EpisodePlaylist(),
        val sources: List<SourceItem> = emptyList(),
        val seriesKey: String = "",
        val seriesTitle: String = "",
        val episodeLabel: String = ""
    ) : ExtractionResult()

    fun toResolveResult(): ResolveResult {
        return when (this) {
            is Playable -> ResolveResult.Found(
                streamUrl = streamUrl,
                title = title,
                source = source,
                pageUrl = pageUrl,
                playlist = playlist,
                sources = sources,
                sourceName = sourceName,
                quality = quality,
                referer = headers.referer,
                userAgent = headers.userAgent,
                origin = headers.origin,
                cookie = headers.cookie,
                seriesKey = seriesKey,
                seriesTitle = seriesTitle,
                episodeLabel = episodeLabel
            )
            is Fallback -> ResolveResult.NeedWebView(
                title = title,
                detail = detail,
                playlist = playlist,
                sources = sources,
                seriesKey = seriesKey,
                seriesTitle = seriesTitle,
                episodeLabel = episodeLabel
            )
        }
    }
}

interface SiteExtractor {
    val id: String
    val claimsExclusively: Boolean
        get() = false

    fun canHandle(url: String): Boolean

    fun extract(request: ExtractionRequest): ExtractionResult?
}
