package com.balecast.tv.extract

import com.balecast.tv.net.ResolveSession

sealed class ResolveResult {
    data class Found(
        val streamUrl: String,
        val title: String?,
        val source: String,
        val pageUrl: String,
        val playlist: EpisodePlaylist = EpisodePlaylist(),
        val sources: List<com.balecast.tv.server.SourceItem> = emptyList(),
        val sourceName: String = "",
        val quality: String = "",
        val referer: String = "",
        val userAgent: String = "",
        val origin: String = "",
        val cookie: String = "",
        val seriesKey: String = "",
        val seriesTitle: String = "",
        val episodeLabel: String = ""
    ) : ResolveResult()

    data class NeedWebView(
        val title: String?,
        val detail: String,
        val playlist: EpisodePlaylist = EpisodePlaylist(),
        val sources: List<com.balecast.tv.server.SourceItem> = emptyList(),
        val seriesKey: String = "",
        val seriesTitle: String = "",
        val episodeLabel: String = ""
    ) : ResolveResult()
}

class PageResolver(
    private val fetcher: PageLoader = PageFetcher(),
    private val prober: StreamProber = StreamProbe(),
    private val registry: SiteExtractorRegistry = SiteExtractorRegistry.default()
) {
    fun cancel() {
        ResolveSession.cancelAll()
    }

    fun resolve(pageUrl: String, forceSource: Boolean = false): ResolveResult {
        val token = ResolveSession.begin()
        val extracted = registry.extract(
            ExtractionRequest(
                url = pageUrl,
                forceSource = forceSource,
                fetcher = fetcher,
                prober = prober
            )
        )
        val result = extracted.toResolveResult()
        return if (ResolveSession.isActive(token)) result else ResolveResult.NeedWebView(null, "已取消解析")
    }

    companion object {
        const val MAX_PROBE = GenericCmsSiteExtractor.MAX_PROBE
        const val MAX_CONCURRENT_PROBES = GenericCmsSiteExtractor.MAX_CONCURRENT_PROBES
    }
}
