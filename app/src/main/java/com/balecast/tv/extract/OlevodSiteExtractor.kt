package com.balecast.tv.extract

import com.balecast.tv.server.SourceItem

class OlevodSiteExtractor(
    private val clockSeconds: () -> Long = { System.currentTimeMillis() / 1000L },
    private val apiBase: String = "https://api.olelive.com"
) : SiteExtractor {
    override val id: String = "olevod"
    override val claimsExclusively: Boolean = true

    override fun canHandle(url: String): Boolean = OlevodUrls.isOlevod(url)

    override fun extract(request: ExtractionRequest): ExtractionResult {
        val target = OlevodUrls.parse(request.url)
            ?: OlevodUrls.parsePath(OlevodUrls.hostOf(request.url), OlevodUrls.pathOf(request.url), request.url)
            ?: return ExtractionResult.Fallback(null, "无法识别欧乐影院链接")
        val apiUrl = "$apiBase/v1/pub/vod/detail/${target.vodId}/true?_vv=${OlevodSigner.vv(clockSeconds())}"
        val fetched = request.fetcher.fetch(apiUrl)
        val body = when (fetched) {
            is FetchResult.Ok -> fetched.body
            is FetchResult.HttpError -> return ExtractionResult.Fallback(null, "欧乐详情请求失败：HTTP ${fetched.code}")
            is FetchResult.NetworkError -> return ExtractionResult.Fallback(null, fetched.message)
        }
        val detail = OlevodDetailParser.parse(body)
            ?: return ExtractionResult.Fallback(null, "欧乐详情解析失败")
        val playlist = OlevodDetailParser.playlist(detail, target)
        val currentEpisode = detail.episodes.getOrNull(playlist.currentEpisodeIndex) ?: detail.episodes.first()
        val pageUrl = OlevodUrls.episodeUrl(target.host, target.typeId, detail.vodId, currentEpisode.index)
        val headers = PlaybackHeaders(
            referer = "https://${target.host.ifBlank { "www.olevod.com" }}/",
            origin = "https://${target.host.ifBlank { "www.olevod.com" }}",
            userAgent = com.balecast.tv.PlaybackCoordinator.DEFAULT_UA
        )
        val probed = probeStreams(request, currentEpisode.streams, pageUrl, headers)
        val selected = if (request.forceSource) {
            probed.firstOrNull { it.current } ?: probed.firstOrNull { it.playable }
        } else {
            SourceRanker.selectBest(probed) ?: probed.firstOrNull { it.playable }
        }
        if (selected == null || selected.streamUrl.isBlank()) {
            return ExtractionResult.Fallback(
                title = detail.title.ifBlank { null },
                detail = "欧乐未返回可播放地址",
                playlist = playlist,
                sources = probed,
                seriesKey = OlevodUrls.seriesKey(detail.vodId),
                seriesTitle = detail.title,
                episodeLabel = currentEpisode.title
            )
        }
        val marked = probed.map { it.copy(current = it.streamUrl == selected.streamUrl) }
        return ExtractionResult.Playable(
            streamUrl = selected.streamUrl,
            title = detail.title.ifBlank { null },
            source = id,
            pageUrl = pageUrl,
            playlist = playlist,
            sources = marked,
            sourceName = selected.name,
            quality = selected.quality,
            headers = headers,
            seriesKey = OlevodUrls.seriesKey(detail.vodId),
            seriesTitle = detail.title,
            episodeLabel = currentEpisode.title
        )
    }

    private fun probeStreams(
        request: ExtractionRequest,
        streams: List<Pair<String, String>>,
        pageUrl: String,
        headers: PlaybackHeaders
    ): List<SourceItem> {
        val prober = SourceProber(request.prober)
        return OlevodDetailParser.sourceItems(streams, pageUrl).map { item ->
            val probe = try {
                prober.probe(item.streamUrl, headers)
            } catch (_: Exception) {
                ProbeResult(false, detail = "探测失败")
            }
            if (!probe.playable) {
                item.copy(playable = false, quality = "不可用")
            } else {
                val quality = if (probe.quality.height > 0 || probe.quality.width > 0) {
                    probe.quality
                } else {
                    QualityParser.parse(item.streamUrl, item.streamUrl)
                }
                item.copy(
                    playable = true,
                    quality = quality.label.ifBlank { "可播放" },
                    width = quality.width,
                    height = quality.height,
                    bandwidth = quality.bandwidth,
                    measured = quality.measured
                )
            }
        }
    }
}
