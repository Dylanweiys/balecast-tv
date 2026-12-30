package com.balecast.tv.extract

import com.balecast.tv.net.ResolveSession
import com.balecast.tv.server.SourceItem
import com.balecast.tv.sniff.StreamClassifier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class GenericCmsSiteExtractor : SiteExtractor {
    override val id: String = "generic-cms"
    override val claimsExclusively: Boolean = true

    override fun canHandle(url: String): Boolean = StreamClassifier.isHttpUrl(url)

    override fun extract(request: ExtractionRequest): ExtractionResult {
        val fetcher = request.fetcher
        val pageUrl = request.url
        val fetchUrl = OnclickEpisodeExtractor.fetchUrl(pageUrl)
        val result = when (val fetched = fetcher.fetch(fetchUrl)) {
            is FetchResult.Ok -> resolveHtml(request, fetched)
            is FetchResult.HttpError -> ExtractionResult.Fallback(
                title = null,
                detail = "页面请求失败：HTTP ${fetched.code}",
                playlist = playlistForPage(pageUrl, "")
            )
            is FetchResult.NetworkError -> ExtractionResult.Fallback(
                title = null,
                detail = fetched.message,
                playlist = playlistForPage(pageUrl, "")
            )
        }
        return attachSeries(result, pageUrl)
    }

    private fun attachSeries(result: ExtractionResult, pageUrl: String): ExtractionResult {
        return when (result) {
            is ExtractionResult.Playable -> {
                val meta = seriesMeta(result.pageUrl.ifBlank { pageUrl }, result.title, result.playlist)
                result.copy(
                    seriesKey = meta.seriesKey,
                    seriesTitle = meta.seriesTitle,
                    episodeLabel = meta.episodeLabel
                )
            }
            is ExtractionResult.Fallback -> {
                val meta = seriesMeta(pageUrl, result.title, result.playlist)
                result.copy(
                    seriesKey = meta.seriesKey,
                    seriesTitle = meta.seriesTitle,
                    episodeLabel = meta.episodeLabel
                )
            }
        }
    }

    private fun resolveHtml(request: ExtractionRequest, fetched: FetchResult.Ok): ExtractionResult {
        val fetcher = request.fetcher
        val prober = request.prober
        val pageUrl = request.url
        val html = fetched.body
        val finalUrl = pageUrl.ifBlank { fetched.finalUrl }
        val fetchUrl = OnclickEpisodeExtractor.fetchUrl(finalUrl)
        val onclick = OnclickEpisodeExtractor.resolve(html, fetchUrl, request.url)
        if (onclick != null) {
            return resolveOnclick(request, fetched, html, onclick)
        }
        val extracted = extractPage(html, fetchUrl, fetcher, fetched.cookie)
        val discovered = SourceExtractor.discover(html, fetchUrl)
        val playlist = playlistForPage(request.url.ifBlank { finalUrl }, html)
        if (discovered.size <= 1) {
            return singleSource(request, finalUrl, extracted, playlist, discovered)
        }
        val probed = probeSources(fetcher, prober, discovered, finalUrl, extracted)
        val selected = if (request.forceSource) {
            probed.firstOrNull { EpisodePlaylist.sameUrl(it.url, finalUrl) } ?: probed.firstOrNull()
        } else {
            SourceRanker.selectBest(probed) ?: probed.firstOrNull { EpisodePlaylist.sameUrl(it.url, finalUrl) }
        }
        val marked = probed.map { it.copy(current = selected != null && EpisodePlaylist.sameUrl(it.url, selected.url)) }
        if (request.forceSource) {
            val forced = marked.firstOrNull { it.current } ?: marked.first()
            return playSelected(request, forced, extracted, playlist, marked, finalUrl)
        }
        if (selected != null && selected.playable && selected.streamUrl.isNotBlank()) {
            val selectedPlaylist = playlistFor(fetcher, selected.url, finalUrl, playlist)
            return playableResult(
                streamUrl = selected.streamUrl,
                title = extracted.title,
                source = selected.name,
                pageUrl = selected.url,
                playlist = selectedPlaylist,
                sources = marked,
                sourceName = selected.name,
                quality = selected.quality,
                headers = extracted.headers
            )
        }
        return singleSource(request, finalUrl, extracted, playlist, discovered, marked)
    }

    private fun playSelected(
        request: ExtractionRequest,
        selected: SourceItem,
        originalExtract: ExtractedPage,
        originalPlaylist: EpisodePlaylist,
        sources: List<SourceItem>,
        originalUrl: String
    ): ExtractionResult {
        val fetcher = request.fetcher
        if (selected.streamUrl.isNotBlank()) {
            return playableResult(
                streamUrl = selected.streamUrl,
                title = originalExtract.title,
                source = selected.name,
                pageUrl = selected.url,
                playlist = playlistFor(fetcher, selected.url, originalUrl, originalPlaylist),
                sources = sources,
                sourceName = selected.name,
                quality = selected.quality,
                headers = originalExtract.headers
            )
        }
        val fetched = fetcher.fetch(selected.url)
        if (fetched is FetchResult.Ok) {
            val extracted = extractPage(fetched.body, selected.url, fetcher, fetched.cookie)
            val stream = extracted.streamUrl
            if (!stream.isNullOrBlank()) {
                return playableResult(
                    streamUrl = stream,
                    title = extracted.title ?: originalExtract.title,
                    source = selected.name,
                    pageUrl = selected.url,
                    playlist = playlistForPage(selected.url, fetched.body),
                    sources = sources,
                    sourceName = selected.name,
                    quality = selected.quality,
                    headers = extracted.headers
                )
            }
            return ExtractionResult.Fallback(
                extracted.title ?: originalExtract.title,
                "页面已下载，但未直接解析到播放地址，改用网页嗅探",
                playlistForPage(selected.url, fetched.body),
                sources
            )
        }
        return ExtractionResult.Fallback(
            originalExtract.title,
            "线路页面请求失败，改用网页嗅探",
            originalPlaylist,
            sources
        )
    }

    private fun singleSource(
        request: ExtractionRequest,
        pageUrl: String,
        extracted: ExtractedPage,
        playlist: EpisodePlaylist,
        discovered: List<DiscoveredSource>,
        probed: List<SourceItem> = emptyList()
    ): ExtractionResult {
        val stream = extracted.streamUrl
        val headers = extracted.headers.takeIf { it.referer.isNotBlank() }
            ?: HeaderPropagator.playbackHeaders(pageUrl)
        val measured = if (!stream.isNullOrBlank() && probed.isEmpty()) {
            SourceProber(request.prober).measure(stream, headers)
        } else {
            QualityInfo()
        }
        val sources = probed.ifEmpty {
            discovered.map {
                val current = EpisodePlaylist.sameUrl(it.url, pageUrl)
                SourceItem(
                    name = it.name,
                    url = it.url,
                    quality = if (current) measured.label else "",
                    playable = !stream.isNullOrBlank() && current,
                    current = current,
                    streamUrl = if (current) stream.orEmpty() else "",
                    width = if (current) measured.width else 0,
                    height = if (current) measured.height else 0,
                    bandwidth = if (current) measured.bandwidth else 0,
                    original = it.original,
                    measured = current && measured.measured
                )
            }
        }
        return if (!stream.isNullOrBlank()) {
            playableResult(
                streamUrl = stream,
                title = extracted.title,
                source = extracted.source,
                pageUrl = pageUrl,
                playlist = playlist,
                sources = sources,
                sourceName = sources.firstOrNull { it.current }?.name.orEmpty(),
                quality = sources.firstOrNull { it.current }?.quality.orEmpty().ifBlank { measured.label },
                headers = headers
            )
        } else {
            ExtractionResult.Fallback(
                extracted.title,
                "页面已下载，但未直接解析到播放地址，改用网页嗅探",
                playlist,
                sources
            )
        }
    }

    private fun probeSources(
        fetcher: PageLoader,
        prober: StreamProber,
        discovered: List<DiscoveredSource>,
        originalUrl: String,
        originalExtract: ExtractedPage
    ): List<SourceItem> {
        val capped = capCandidates(discovered)
        val pool = Executors.newFixedThreadPool(MAX_CONCURRENT_PROBES.coerceAtMost(capped.size.coerceAtLeast(1)))
        val token = ResolveSession.current()
        return try {
            val futures = capped.map { candidate ->
                pool.submit<SourceItem> {
                    if (!ResolveSession.isActive(token)) {
                        unplayable(candidate, "已取消解析")
                    } else {
                        probeOne(fetcher, prober, candidate, originalUrl, originalExtract)
                    }
                }
            }
            val results = arrayOfNulls<SourceItem>(capped.size)
            var waited = 0L
            var fast1080At = -1L
            while (waited < PROBE_WAIT_MS && ResolveSession.isActive(token)) {
                var pending = false
                futures.forEachIndexed { index, future ->
                    if (results[index] != null) return@forEachIndexed
                    if (future.isDone) {
                        results[index] = try {
                            future.get()
                        } catch (_: Exception) {
                            unplayable(capped[index], "探测失败")
                        }
                    } else {
                        pending = true
                    }
                }
                val ready = results.filterNotNull()
                val has1080 = ready.any { item ->
                    val tier = SourceRanker.tier(item)
                    item.playable && (tier == SourceRanker.TIER_1080 || tier == SourceRanker.TIER_ABOVE_1080)
                }
                if (has1080 && fast1080At < 0L) fast1080At = waited
                if (!pending) break
                if (has1080 && fast1080At >= 0L && waited - fast1080At >= FAST_1080_GRACE_MS) break
                try {
                    Thread.sleep(80L)
                } catch (_: InterruptedException) {
                    break
                }
                waited += 80L
            }
            futures.forEachIndexed { index, future ->
                if (results[index] == null) {
                    future.cancel(true)
                    results[index] = unplayable(capped[index], "探测超时")
                }
            }
            results.map { it!! }
        } finally {
            pool.shutdownNow()
        }
    }

    private fun probeOne(
        fetcher: PageLoader,
        prober: StreamProber,
        candidate: DiscoveredSource,
        originalUrl: String,
        originalExtract: ExtractedPage
    ): SourceItem {
        val extracted: ExtractedPage
        if (EpisodePlaylist.sameUrl(candidate.url, originalUrl)) {
            extracted = originalExtract
        } else {
            when (val fetched = fetcher.fetch(candidate.url, FetchContext(referer = originalUrl))) {
                is FetchResult.Ok -> {
                    extracted = extractPage(fetched.body, candidate.url, fetcher, fetched.cookie)
                }
                is FetchResult.HttpError -> return unplayable(candidate, "HTTP ${fetched.code}")
                is FetchResult.NetworkError -> return unplayable(candidate, fetched.message)
            }
        }
        val stream = extracted.streamUrl
        if (stream.isNullOrBlank()) {
            return unplayable(candidate, "未解析到播放地址")
        }
        if (!ResolveSession.isActive(ResolveSession.current())) {
            return unplayable(candidate, "已取消解析", stream)
        }
        val probe = prober.probeWithHeaders(
            stream,
            extracted.headers.takeIf { it.referer.isNotBlank() }
                ?: HeaderPropagator.playbackHeaders(candidate.url)
        )
        if (!probe.playable) {
            return unplayable(candidate, probe.detail.ifBlank { "不可用" }, stream)
        }
        val quality = measuredQuality(probe.quality, stream)
        return SourceItem(
            name = candidate.name,
            url = candidate.url,
            quality = SourceRanker.displayQuality(
                SourceItem(
                    name = candidate.name,
                    url = candidate.url,
                    quality = quality.label,
                    playable = true,
                    width = quality.width,
                    height = quality.height
                )
            ).ifBlank { quality.label },
            playable = true,
            streamUrl = stream,
            width = quality.width,
            height = quality.height,
            bandwidth = quality.bandwidth,
            original = candidate.original,
            measured = quality.measured
        )
    }

    private fun measuredQuality(quality: QualityInfo, stream: String): QualityInfo {
        return if (quality.height > 0 || quality.width > 0) quality else QualityParser.parse(stream, stream)
    }

    private fun playlistFor(
        fetcher: PageLoader,
        selectedUrl: String,
        originalUrl: String,
        originalPlaylist: EpisodePlaylist
    ): EpisodePlaylist {
        if (EpisodePlaylist.sameUrl(selectedUrl, originalUrl)) {
            return originalPlaylist.withCurrent(selectedUrl)
        }
        return when (val fetched = fetcher.fetch(selectedUrl)) {
            is FetchResult.Ok -> playlistForPage(selectedUrl, fetched.body).withCurrent(selectedUrl)
            else -> originalPlaylist
        }
    }

    private fun playlistForPage(pageUrl: String, html: String): EpisodePlaylist {
        val onclick = OnclickEpisodeExtractor.extract(html, OnclickEpisodeExtractor.fetchUrl(pageUrl), pageUrl)
        if (onclick.episodes.size > 1) return onclick
        return EpisodeExtractor.extract(html, OnclickEpisodeExtractor.fetchUrl(pageUrl))
    }

    private fun resolveOnclick(
        request: ExtractionRequest,
        fetched: FetchResult.Ok,
        html: String,
        plan: OnclickEpisodePlan
    ): ExtractionResult {
        val title = HtmlStreamExtractor.extractTitle(html)
        val headers = HeaderPropagator.playbackHeaders(
            pageUrl = plan.pageUrl,
            referer = OnclickEpisodeExtractor.fetchUrl(plan.pageUrl),
            cookie = fetched.cookie
        )
        val api = request.fetcher.fetch(
            plan.apiUrl,
            FetchContext(referer = OnclickEpisodeExtractor.fetchUrl(plan.pageUrl), cookie = fetched.cookie)
        )
        if (api !is FetchResult.Ok) {
            return ExtractionResult.Fallback(
                title = title,
                detail = "剧集接口请求失败，改用网页嗅探",
                playlist = plan.playlist,
                sources = emptyList()
            )
        }
        val streams = LinkedHashSet<String>()
        com.balecast.tv.sniff.StreamUrlExtractor.extract(api.body, plan.apiUrl).forEach { streams.add(it) }
        HtmlStreamExtractor.extract(api.body, plan.apiUrl).streamUrl?.let { streams.add(it) }
        if (streams.isEmpty()) {
            return ExtractionResult.Fallback(
                title = title,
                detail = "剧集接口未返回播放地址，改用网页嗅探",
                playlist = plan.playlist
            )
        }
        val candidates = streams.map { url ->
            com.balecast.tv.sniff.StreamCandidate(
                url = url,
                kind = StreamClassifier.classify(url, null),
                headers = com.balecast.tv.sniff.CapturedHeaders(
                    referer = headers.referer,
                    origin = headers.origin,
                    userAgent = headers.userAgent,
                    cookie = headers.cookie
                )
            )
        }
        val selection = com.balecast.tv.sniff.SniffCandidateSelector.select(candidates, request.prober)
        val chosen = selection.selected
        if (chosen == null) {
            return ExtractionResult.Fallback(
                title = title,
                detail = "剧集线路探测失败，改用网页嗅探",
                playlist = plan.playlist,
                sources = selection.sources
            )
        }
        return playableResult(
            streamUrl = chosen.url,
            title = title,
            source = "onclick-ajax",
            pageUrl = plan.pageUrl,
            playlist = plan.playlist,
            sources = selection.sources,
            sourceName = selection.sourceName,
            quality = selection.quality,
            headers = headers
        )
    }

    private fun extractPage(
        html: String,
        pageUrl: String,
        fetcher: PageLoader,
        cookie: String
    ): ExtractedPage {
        val extracted = HtmlStreamExtractor.extract(html, pageUrl)
        val headers = HeaderPropagator.playbackHeaders(pageUrl, cookie = cookie)
        if (!extracted.streamUrl.isNullOrBlank()) {
            return extracted.copy(headers = headers)
        }
        val drilled = IframeDriller.drill(html, pageUrl, fetcher, cookie) ?: return extracted.copy(headers = headers)
        return ExtractedPage(
            title = drilled.title ?: extracted.title,
            streamUrl = drilled.streamUrl,
            source = drilled.source,
            headers = HeaderPropagator.playbackHeaders(
                pageUrl = drilled.pageUrl,
                referer = drilled.referer,
                cookie = drilled.cookie.ifBlank { cookie }
            )
        )
    }

    private fun playableResult(
        streamUrl: String,
        title: String?,
        source: String,
        pageUrl: String,
        playlist: EpisodePlaylist,
        sources: List<SourceItem>,
        sourceName: String,
        quality: String,
        headers: PlaybackHeaders
    ): ExtractionResult.Playable {
        return ExtractionResult.Playable(
            streamUrl = streamUrl,
            title = title,
            source = source,
            pageUrl = pageUrl,
            playlist = playlist,
            sources = sources,
            sourceName = sourceName,
            quality = quality,
            headers = headers.takeIf { it.referer.isNotBlank() } ?: HeaderPropagator.playbackHeaders(pageUrl)
        )
    }

    private fun capCandidates(discovered: List<DiscoveredSource>): List<DiscoveredSource> {
        if (discovered.size <= MAX_PROBE) return discovered
        val original = discovered.filter { it.original }
        val others = discovered.filterNot { it.original }
        return (original + others).take(MAX_PROBE)
    }

    private fun unplayable(
        candidate: DiscoveredSource,
        @Suppress("UNUSED_PARAMETER") detail: String,
        streamUrl: String = ""
    ): SourceItem {
        return SourceItem(
            name = candidate.name,
            url = candidate.url,
            quality = "不可用",
            playable = false,
            streamUrl = streamUrl,
            original = candidate.original
        )
    }

    companion object {
        const val MAX_PROBE = 6
        const val MAX_CONCURRENT_PROBES = 4
        const val PROBE_WAIT_MS = 8_000L
        const val FAST_1080_GRACE_MS = 700L

        fun seriesMeta(pageUrl: String, title: String?, playlist: EpisodePlaylist): SeriesMeta {
            val seriesTitle = title?.trim().orEmpty()
            val episodeLabel = com.balecast.tv.data.EpisodeLabel.fromPlaylist(playlist)
            val key = SeriesKeys.cmsKey(pageUrl) ?: SeriesKeys.infer(pageUrl)
            return SeriesMeta(key, seriesTitle, episodeLabel)
        }
    }
}
