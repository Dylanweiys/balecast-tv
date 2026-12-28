package com.balecast.tv.extract

import com.balecast.tv.net.SiteHttpPolicies

class BilibiliSiteExtractor(
    private val directFactory: (PageLoader) -> BilibiliDirectExtractor = { BilibiliDirectExtractor(it) },
    private val playlistFactory: (PageLoader) -> BilibiliPlaylistExtractor = { BilibiliPlaylistExtractor(it) }
) : SiteExtractor {
    override val id: String = "bilibili"
    override val claimsExclusively: Boolean = true

    override fun canHandle(url: String): Boolean = BilibiliUrls.isBilibili(url)

    override fun extract(request: ExtractionRequest): ExtractionResult {
        val playlists = playlistFactory(request.fetcher)
        val target = resolveTarget(request) ?: return ExtractionResult.Fallback(
            title = null,
            detail = "Bilibili 短链跳转失败，改用网页嗅探",
            playlist = playlists.extract(request.url),
            seriesKey = SeriesKeys.infer(request.url)
        )
        if (!BilibiliUrls.isBilibili(target)) {
            return ExtractionResult.Fallback(
                title = null,
                detail = "Bilibili 跳转结果无法识别，改用网页嗅探",
                playlist = playlists.extract(request.url),
                seriesKey = SeriesKeys.infer(request.url)
            )
        }
        val resolved = try {
            directFactory(request.fetcher).resolve(target)
        } catch (_: Exception) {
            null
        }
        if (resolved == null) {
            return ExtractionResult.Fallback(
                title = null,
                detail = "Bilibili 直链解析失败，改用网页嗅探",
                playlist = playlists.extract(target),
                seriesKey = SeriesKeys.infer(target)
            )
        }
        val headers = SiteHttpPolicies.playbackHeaders(resolved.streamUrl).let { base ->
            if (base.referer.isNotBlank()) base else SiteHttpPolicies.playbackHeaders(target)
        }
        val candidates = listOf(resolved.streamUrl) + resolved.backups
        val prober = SourceProber(request.prober)
        val playable = prober.firstPlayable(candidates, headers)
        val streamUrl = playable?.first ?: resolved.streamUrl
        val measured = if (playable != null) {
            val quality = playable.second.quality
            if (quality.height > 0 || quality.width > 0) quality else QualityParser.parse(streamUrl, streamUrl)
        } else {
            prober.measure(streamUrl, headers)
        }
        val playlist = resolved.playlist.withCurrent(BilibiliUrls.canonicalEpisodeUrl(resolved.pageUrl))
        return ExtractionResult.Playable(
            streamUrl = streamUrl,
            title = resolved.title.ifBlank { null },
            source = "bilibili",
            pageUrl = resolved.pageUrl,
            playlist = playlist,
            sourceName = "Bilibili",
            quality = measured.label,
            headers = headers,
            backups = candidates.filter { it != streamUrl },
            seriesKey = resolved.seriesKey.ifBlank { SeriesKeys.infer(resolved.pageUrl) },
            seriesTitle = resolved.seriesTitle.ifBlank { resolved.title },
            episodeLabel = resolved.episodeLabel
        )
    }

    private fun resolveTarget(request: ExtractionRequest): String? {
        val pageUrl = request.url
        val host = BilibiliUrls.hostOf(pageUrl)
        val needsRedirect = host == "b23.tv" || host.endsWith(".b23.tv") ||
            (BilibiliUrls.bvidOf(pageUrl).isNullOrBlank() &&
                BilibiliUrls.epIdOf(pageUrl).isNullOrBlank() &&
                BilibiliUrls.seasonIdOf(pageUrl).isNullOrBlank() &&
                BilibiliUrls.aidOf(pageUrl).isNullOrBlank())
        if (!needsRedirect) return pageUrl
        return when (val fetched = request.fetcher.fetch(pageUrl)) {
            is FetchResult.Ok -> fetched.finalUrl.ifBlank { pageUrl }
            else -> null
        }
    }
}
