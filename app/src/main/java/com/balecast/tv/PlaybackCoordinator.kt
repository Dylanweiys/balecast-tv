package com.balecast.tv

import android.os.Handler
import android.os.Looper
import com.balecast.tv.data.CachedPlaybackSession
import com.balecast.tv.data.HistoryStore
import com.balecast.tv.data.MemoryStreamCacheStore
import com.balecast.tv.data.PlaybackTitle
import com.balecast.tv.data.ResumePolicy
import com.balecast.tv.data.ResumeStore
import com.balecast.tv.data.HistoryWrite
import com.balecast.tv.data.StreamCacheRecord
import com.balecast.tv.data.StreamCacheStore
import com.balecast.tv.extract.EpisodeListRefresher
import com.balecast.tv.extract.EpisodePlaylist
import com.balecast.tv.extract.QualityInfo
import com.balecast.tv.extract.SeriesKeys
import com.balecast.tv.extract.SourceRanker
import com.balecast.tv.server.EpisodeItem
import com.balecast.tv.server.HistoryItem
import com.balecast.tv.server.PlaybackGateway
import com.balecast.tv.server.PlaybackStatus
import com.balecast.tv.server.SourceItem
import com.balecast.tv.server.StatusSnapshot
import com.balecast.tv.sniff.CapturedHeaders
import com.balecast.tv.sniff.StreamCandidate
import com.balecast.tv.sniff.StreamClassifier
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

data class PlayRequest(
    val pageUrl: String,
    val title: String,
    val customTitle: Boolean = false,
    val forceSource: Boolean = false
)

data class ResolvedStream(
    val pageUrl: String,
    val title: String,
    val streamUrl: String,
    val headers: CapturedHeaders
)

interface CoordinatorListener {
    fun onStateChanged(snapshot: StatusSnapshot) {}
    fun onSniffRequested(request: PlayRequest) {}
    fun onPlayResolved(stream: ResolvedStream) {}
    fun onControl(action: String) {}
    fun onStopPlayback() {}
}

class PlaybackCoordinator(
    private val historyStore: HistoryStore,
    private val resumeStore: ResumeStore,
    private val streamCache: StreamCacheStore = MemoryStreamCacheStore(),
    private val episodeRefresher: EpisodeListRefresher? = null,
    private val refreshExecutor: Executor = defaultRefreshExecutor
) : PlaybackGateway {
    private val main: Handler? = try {
        Handler(Looper.getMainLooper())
    } catch (_: Throwable) {
        null
    }
    private val listeners = CopyOnWriteArrayList<CoordinatorListener>()

    @Volatile private var status: PlaybackStatus = PlaybackStatus.IDLE
    @Volatile private var title: String = ""
    @Volatile private var url: String = ""
    @Volatile private var message: String = ""
    @Volatile private var positionMs: Long = 0L
    @Volatile private var durationMs: Long = 0L
    @Volatile private var playing: Boolean = false
    @Volatile private var busy: Boolean = false
    @Volatile private var episodes: List<EpisodeItem> = emptyList()
    @Volatile private var currentEpisodeIndex: Int = -1
    @Volatile private var sources: List<SourceItem> = emptyList()
    @Volatile private var sourceName: String = ""
    @Volatile private var resolution: String = ""
    @Volatile private var forceSource: Boolean = false
    @Volatile private var failedSources: MutableSet<String> = linkedSetOf()
    @Volatile private var seriesKey: String = ""
    @Volatile private var seriesTitle: String = ""
    @Volatile private var episodeLabel: String = ""
    @Volatile private var relatedUrls: List<String> = emptyList()
    @Volatile private var customTitle: Boolean = false
    @Volatile private var lastStreamUrl: String = ""
    @Volatile private var lastHeaders: CapturedHeaders = CapturedHeaders()
    @Volatile private var bypassCacheOnce: Boolean = false
    private val cacheSession = CachedPlaybackSession(streamCache)
    private val refreshGeneration = AtomicInteger(0)

    fun addListener(listener: CoordinatorListener) {
        listeners.addIfAbsent(listener)
    }

    fun removeListener(listener: CoordinatorListener) {
        listeners.remove(listener)
    }

    override fun status(): StatusSnapshot = StatusSnapshot(
        status = status,
        title = title,
        url = url,
        message = message,
        positionMs = positionMs,
        durationMs = durationMs,
        playing = playing,
        episodes = episodes.mapIndexed { index, item -> item.copy(current = index == currentEpisodeIndex) },
        currentEpisodeIndex = currentEpisodeIndex,
        sources = visibleSources(),
        sourceName = sourceName,
        resolution = resolution
    )

    override fun play(url: String, title: String?): Boolean = play(url, title, false)

    override fun play(url: String, title: String?, forceSource: Boolean): Boolean {
        val cleanUrl = url.trim()
        if (!StreamClassifier.isHttpUrl(cleanUrl)) return false
        cancelEpisodeRefresh()
        if (forceSource && playSniffedLineIfNeeded(cleanUrl)) return true
        val inferredKey = SeriesKeys.infer(cleanUrl)
        val inPlaylist = episodes.any { EpisodePlaylist.sameUrl(it.url, cleanUrl) }
        val inSources = sources.any { sourceMatches(it, cleanUrl) }
        val sameSeries = seriesKey.isNotBlank() && inferredKey == seriesKey
        val continuingSeries = inPlaylist || inSources || sameSeries
        val existing = historyStore.findMatch(
            cleanUrl,
            if (continuingSeries) seriesKey.ifBlank { inferredKey } else inferredKey,
            if (continuingSeries) relatedUrls else listOf(cleanUrl)
        )
        val decision = PlaybackTitle.decide(
            incomingTitle = title,
            sessionCustomTitle = this.customTitle,
            sessionTitle = this.title,
            sessionSeriesTitle = this.seriesTitle,
            continuingSeries = continuingSeries,
            history = existing,
            url = cleanUrl
        )
        val displayTitle = decision.title
        this.url = cleanUrl
        this.title = displayTitle
        this.customTitle = decision.customTitle
        this.message = ""
        this.busy = true
        this.forceSource = forceSource
        if (!forceSource) {
            failedSources.clear()
            resolution = ""
        }
        val playlistIndex = episodes.indexOfFirst { EpisodePlaylist.sameUrl(it.url, cleanUrl) }
        if (playlistIndex >= 0) {
            currentEpisodeIndex = playlistIndex
            episodes = episodes.mapIndexed { index, item -> item.copy(current = index == playlistIndex) }
            episodeLabel = com.balecast.tv.data.EpisodeLabel.fromEpisodes(episodes, playlistIndex)
        } else if (!continuingSeries) {
            episodes = emptyList()
            currentEpisodeIndex = -1
            sources = emptyList()
            seriesKey = inferredKey
            seriesTitle = if (decision.customTitle) existing?.takeIf { !it.customTitle }?.title.orEmpty() else displayTitle
            episodeLabel = ""
            relatedUrls = listOf(cleanUrl)
        }
        relatedUrls = SeriesKeys.relatedUrls(cleanUrl, EpisodePlaylist(episodes, currentEpisodeIndex), sources)
            .ifEmpty { listOf(cleanUrl) }
        if (!continuingSeries || seriesKey.isBlank()) seriesKey = inferredKey
        val allowCache = !forceSource && !bypassCacheOnce
        bypassCacheOnce = false
        val cached = cacheSession.begin(cleanUrl, allowCache)
        if (cached != null) {
            restoreCache(cached)
            episodeLabel = com.balecast.tv.data.EpisodeLabel.fromEpisodes(episodes, currentEpisodeIndex)
            relatedUrls = SeriesKeys.relatedUrls(cleanUrl, EpisodePlaylist(episodes, currentEpisodeIndex), sources)
                .ifEmpty { listOf(cleanUrl) }
        }
        historyStore.upsert(
            HistoryWrite(
                title = displayTitle,
                url = cleanUrl,
                seriesKey = seriesKey.ifBlank { inferredKey },
                seriesTitle = seriesTitle.ifBlank { displayTitle },
                episodeLabel = episodeLabel,
                relatedUrls = relatedUrls,
                customTitle = decision.customTitle
            )
        )
        if (cached != null) {
            lastStreamUrl = cached.streamUrl
            lastHeaders = cached.headers
            setStatus(PlaybackStatus.PLAYING, "缓存续播")
            emitResolved(ResolvedStream(cleanUrl, displayTitle, cached.streamUrl, cached.headers))
            scheduleEpisodeRefresh(cleanUrl)
            return true
        }
        if (StreamClassifier.isDirectStream(cleanUrl)) {
            setStatus(PlaybackStatus.PLAYING, "直链播放")
            lastStreamUrl = cleanUrl
            lastHeaders = defaultHeaders(cleanUrl)
            emitResolved(ResolvedStream(cleanUrl, displayTitle, cleanUrl, lastHeaders))
        } else {
            setStatus(PlaybackStatus.SNIFFING, "正在读取页面配置")
            val request = PlayRequest(cleanUrl, displayTitle, decision.customTitle, forceSource)
            postMain {
                listeners.forEach { it.onSniffRequested(request) }
                notifyState()
            }
        }
        return true
    }

    override fun control(action: String): Boolean {
        if (status != PlaybackStatus.PLAYING && action != "stop") return false
        postMain {
            if (action == "stop") {
                listeners.forEach { it.onStopPlayback() }
            } else {
                listeners.forEach { it.onControl(action) }
            }
        }
        if (action == "stop") {
            markIdle("已停止")
        }
        return true
    }

    override fun history(): List<HistoryItem> = historyStore.list().map { item ->
        val resume = resumeStore.get(item.url)
        item.copy(
            positionMs = resume?.positionMs ?: item.positionMs,
            durationMs = resume?.durationMs ?: item.durationMs
        )
    }

    override fun clearHistory() {
        historyStore.clear()
        resumeStore.clearAll()
        streamCache.clearAll()
        postMain { notifyState() }
    }

    override fun deleteHistory(url: String): Boolean {
        val removed = historyStore.delete(url)
        resumeStore.clear(url)
        streamCache.clear(url)
        postMain { notifyState() }
        return removed
    }

    fun resumeKey(pageUrl: String, streamUrl: String = ""): String {
        return pageUrl.ifBlank { streamUrl }
    }

    fun resumePosition(pageUrl: String, streamUrl: String = ""): Long? {
        ResumePolicy.resumePosition(resumeStore.get(resumeKey(pageUrl, streamUrl)))?.let { return it }
        sources.forEach { source ->
            ResumePolicy.resumePosition(resumeStore.get(source.url))?.let { return it }
        }
        return null
    }

    fun saveProgress(pageUrl: String, streamUrl: String, positionMs: Long, durationMs: Long) {
        val key = resumeKey(pageUrl, streamUrl)
        if (key.isBlank()) return
        resumeStore.save(key, positionMs, durationMs)
        historyStore.updateProgress(key, positionMs, durationMs)
    }

    fun clearProgress(pageUrl: String, streamUrl: String = "") {
        val key = resumeKey(pageUrl, streamUrl)
        if (key.isNotBlank()) resumeStore.clear(key)
    }

    fun applySources(next: List<SourceItem>, selectedUrl: String, name: String = "", quality: String = "") {
        applySourceSelection(next, selectedUrl, selectedUrl, name, quality)
    }

    fun applySniffedSources(
        pageUrl: String,
        next: List<SourceItem>,
        selectedStream: String,
        name: String = "",
        quality: String = ""
    ) {
        applySourceSelection(next, selectedStream, pageUrl, name, quality)
    }

    private fun applySourceSelection(
        next: List<SourceItem>,
        selected: String,
        pageUrl: String,
        name: String,
        quality: String
    ) {
        sources = next.map { item -> item.copy(current = sourceMatches(item, selected)) }
        sourceName = name.ifBlank { sources.firstOrNull { it.current }?.name.orEmpty() }
        if (quality.isNotBlank()) resolution = quality
        if (pageUrl.isNotBlank()) url = pageUrl
        relatedUrls = SeriesKeys.relatedUrls(url, EpisodePlaylist(episodes, currentEpisodeIndex), sources)
        persistHistory()
        postMain { notifyState() }
    }

    fun updateResolution(width: Int, height: Int) {
        if (width <= 0 && height <= 0) return
        val label = QualityInfo.labelOf(width, height)
        if (label.isNotBlank()) resolution = label
        sources = sources.map { item ->
            if (sourceMatches(item, url) || (lastStreamUrl.isNotBlank() && sourceMatches(item, lastStreamUrl))) {
                item.copy(
                    width = width,
                    height = height,
                    quality = label.ifBlank { SourceRanker.displayQuality(item.copy(width = width, height = height)) },
                    playable = true,
                    measured = true
                )
            } else {
                item
            }
        }
        val switched = maybeVerifyBetterSource()
        if (!switched) postMain { notifyState() }
    }

    private fun maybeVerifyBetterSource(): Boolean {
        if (forceSource) return false
        val current = sources.firstOrNull {
            sourceMatches(it, url) || (lastStreamUrl.isNotBlank() && sourceMatches(it, lastStreamUrl))
        } ?: return false
        val currentTier = SourceRanker.tier(current)
        if (currentTier == SourceRanker.TIER_1080 || currentTier == SourceRanker.TIER_ABOVE_1080) return false
        val best = SourceRanker.selectBest(sources.filter { it.playable && it.streamUrl.isNotBlank() })
        if (best != null && !sourceMatches(best, lastStreamUrl.ifBlank { url }) && SourceRanker.tier(best) < currentTier) {
            switchToSource(best, "已切换到更清晰的线路 ${best.name}")
            return true
        }
        return false
    }

    private fun switchToSource(next: SourceItem, message: String) {
        sources = sources.map { item -> item.copy(current = sourceMatches(item, next.url) || sourceMatches(item, next.streamUrl)) }
        sourceName = next.name
        resolution = next.quality
        val sniffedLine = StreamClassifier.isDirectStream(next.url) ||
            (next.streamUrl.isNotBlank() && StreamClassifier.isDirectStream(next.streamUrl) && StreamClassifier.isDirectStream(next.url))
        if (!sniffedLine && next.url.isNotBlank()) url = next.url
        setStatus(PlaybackStatus.PLAYING, message)
        val playUrl = next.streamUrl.ifBlank { next.url }
        val headers = CapturedHeaders(
            referer = lastHeaders.referer ?: (originOf(url)?.plus("/") ?: url),
            origin = lastHeaders.origin ?: originOf(url),
            userAgent = lastHeaders.userAgent ?: DEFAULT_UA,
            cookie = lastHeaders.cookie
        )
        lastStreamUrl = playUrl
        lastHeaders = headers
        emitResolved(
            ResolvedStream(
                pageUrl = url.ifBlank { next.url },
                title = title,
                streamUrl = playUrl,
                headers = headers
            )
        )
    }

    private fun visibleSources(): List<SourceItem> {
        return SourceRanker.playableVisible(sources).map { item ->
            item.copy(
                current = sourceMatches(item, url) ||
                    (lastStreamUrl.isNotBlank() && sourceMatches(item, lastStreamUrl))
            )
        }
    }

    fun tryFallbackSource(): SourceItem? {
        if (forceSource) return null
        val current = url
        if (current.isNotBlank()) failedSources.add(EpisodePlaylist.normalize(current))
        if (lastStreamUrl.isNotBlank()) failedSources.add(EpisodePlaylist.normalize(lastStreamUrl))
        val next = SourceRanker.ranked(sources).firstOrNull { source ->
            source.playable &&
                source.streamUrl.isNotBlank() &&
                EpisodePlaylist.normalize(source.url) !in failedSources &&
                EpisodePlaylist.normalize(source.streamUrl) !in failedSources
        } ?: return null
        sources = sources.map { item ->
            if (EpisodePlaylist.normalize(item.url) in failedSources ||
                (item.streamUrl.isNotBlank() && EpisodePlaylist.normalize(item.streamUrl) in failedSources)
            ) {
                item.copy(playable = false, quality = "不可用", current = false)
            } else {
                item.copy(current = sourceMatches(item, next.url) || sourceMatches(item, next.streamUrl))
            }
        }
        switchToSource(next, "正在切换备用线路 ${next.name}")
        return next
    }

    fun applyPlaylist(playlist: EpisodePlaylist, pageUrl: String) {
        if (playlist.episodes.size > 1) {
            val aligned = playlist.withCurrent(pageUrl)
            episodes = aligned.episodes
            currentEpisodeIndex = aligned.currentEpisodeIndex
        } else {
            val existingIndex = episodes.indexOfFirst { EpisodePlaylist.sameUrl(it.url, pageUrl) }
            if (existingIndex >= 0) {
                currentEpisodeIndex = existingIndex
                episodes = episodes.mapIndexed { index, item -> item.copy(current = index == existingIndex) }
            }
        }
        episodeLabel = com.balecast.tv.data.EpisodeLabel.fromEpisodes(episodes, currentEpisodeIndex)
        relatedUrls = SeriesKeys.relatedUrls(pageUrl, EpisodePlaylist(episodes, currentEpisodeIndex), sources)
        persistHistory()
        postMain { notifyState() }
    }

    fun applySeriesMeta(
        pageUrl: String,
        key: String?,
        title: String?,
        @Suppress("UNUSED_PARAMETER") label: String?
    ) {
        if (!key.isNullOrBlank()) seriesKey = key
        if (!title.isNullOrBlank()) {
            seriesTitle = title.trim()
            if (!customTitle) this.title = seriesTitle
        }
        episodeLabel = com.balecast.tv.data.EpisodeLabel.fromEpisodes(episodes, currentEpisodeIndex)
        relatedUrls = SeriesKeys.relatedUrls(pageUrl, EpisodePlaylist(episodes, currentEpisodeIndex), sources)
        persistHistory()
    }

    fun hasNextEpisode(): Boolean {
        return currentEpisodeIndex >= 0 && currentEpisodeIndex + 1 < episodes.size
    }

    fun playNextEpisode(): Boolean {
        if (!hasNextEpisode()) return false
        val next = episodes[currentEpisodeIndex + 1]
        return play(next.url, null)
    }

    fun applyPageTitle(request: PlayRequest, pageTitle: String?): PlayRequest {
        if (customTitle || request.customTitle) {
            customTitle = true
            return request.copy(title = title.ifBlank { request.title }, customTitle = true)
        }
        val extracted = seriesTitle.ifBlank { pageTitle?.trim().orEmpty() }
        if (extracted.isBlank()) return request
        val cleaned = PlaybackTitle.afterExtraction(false, title, seriesTitle, pageTitle, request.pageUrl)
        if (cleaned.isBlank()) return request
        if (episodeLabel.isNotBlank() && cleaned == episodeLabel && title.isNotBlank() && title != episodeLabel) {
            return request.copy(title = title)
        }
        title = cleaned
        seriesTitle = cleaned
        historyStore.updateTitle(request.pageUrl, cleaned, seriesTitle = cleaned, episodeLabel = episodeLabel)
        persistHistory()
        return request.copy(title = cleaned)
    }

    private fun playSniffedLineIfNeeded(cleanUrl: String): Boolean {
        if (!StreamClassifier.isDirectStream(cleanUrl)) return false
        val match = sources.firstOrNull { sourceMatches(it, cleanUrl) } ?: return false
        val stream = match.streamUrl.ifBlank { match.url }
        if (!StreamClassifier.isDirectStream(stream)) return false
        if (url.isBlank() || StreamClassifier.isDirectStream(url)) return false
        this.forceSource = true
        this.busy = true
        sources = sources.map { item -> item.copy(current = sourceMatches(item, stream) || sourceMatches(item, match.url)) }
        sourceName = match.name
        if (match.quality.isNotBlank()) resolution = match.quality
        val headers = lastHeaders.copy(
            userAgent = lastHeaders.userAgent ?: DEFAULT_UA,
            referer = lastHeaders.referer ?: (originOf(url)?.plus("/") ?: url),
            origin = lastHeaders.origin ?: originOf(url)
        )
        lastStreamUrl = stream
        lastHeaders = headers
        setStatus(PlaybackStatus.PLAYING, "开始播放")
        emitResolved(ResolvedStream(url, title, stream, headers))
        return true
    }

    private fun sourceMatches(item: SourceItem, target: String): Boolean {
        if (target.isBlank()) return false
        return EpisodePlaylist.sameUrl(item.url, target) ||
            (item.streamUrl.isNotBlank() && EpisodePlaylist.sameUrl(item.streamUrl, target))
    }

    private fun defaultHeaders(pageUrl: String): CapturedHeaders {
        val origin = originOf(pageUrl)
        return CapturedHeaders(
            referer = origin?.plus("/") ?: pageUrl,
            origin = origin,
            userAgent = DEFAULT_UA
        )
    }

    private fun emitResolved(stream: ResolvedStream) {
        postMain {
            listeners.forEach { it.onPlayResolved(stream) }
            notifyState()
        }
    }

    private fun persistHistory() {
        if (url.isBlank()) return
        historyStore.upsert(
            HistoryWrite(
                title = title,
                url = url,
                seriesKey = seriesKey.ifBlank { SeriesKeys.infer(url) },
                seriesTitle = seriesTitle.ifBlank { title },
                episodeLabel = episodeLabel,
                relatedUrls = relatedUrls.ifEmpty { listOf(url) },
                customTitle = customTitle
            )
        )
    }

    fun updateResolvingMessage(detail: String) {
        if (status == PlaybackStatus.SNIFFING) {
            message = detail
            postMain { notifyState() }
        }
    }

    fun onStreamFound(request: PlayRequest, candidate: StreamCandidate, cookie: String?) {
        if (status != PlaybackStatus.SNIFFING) return
        val headers = candidate.headers.copy(
            cookie = cookie ?: candidate.headers.cookie,
            userAgent = candidate.headers.userAgent ?: DEFAULT_UA,
            referer = candidate.headers.referer ?: (originOf(request.pageUrl)?.plus("/") ?: request.pageUrl),
            origin = candidate.headers.origin ?: originOf(request.pageUrl)
        )
        lastStreamUrl = candidate.url
        lastHeaders = headers
        setStatus(PlaybackStatus.PLAYING, "开始播放")
        emitResolved(ResolvedStream(request.pageUrl, request.title.ifBlank { title }, candidate.url, headers))
    }

    fun onSniffFailed(reason: String) {
        if (status != PlaybackStatus.SNIFFING) return
        busy = false
        playing = false
        setStatus(PlaybackStatus.ERROR, reason)
        postMain { notifyState() }
    }

    fun onSniffCancelled() {
        markIdle("已取消解析")
    }

    fun updateProgress(positionMs: Long, durationMs: Long, playing: Boolean) {
        this.positionMs = positionMs
        this.durationMs = durationMs
        this.playing = playing
        if (status != PlaybackStatus.PLAYING) {
            setStatus(PlaybackStatus.PLAYING, message)
        }
    }

    fun onPlaybackEnded() {
        clearProgress(url)
        cancelEpisodeRefresh()
        markIdle("播放结束")
    }

    fun onPlaybackError(reason: String) {
        busy = false
        playing = false
        setStatus(PlaybackStatus.ERROR, reason)
        postMain { notifyState() }
    }

    fun markPlaybackStarted() {
        cacheSession.markStarted()
        savePlaybackCache()
    }

    fun onCachedStreamFailed(): Boolean {
        if (!cacheSession.consumeFailureFallback()) return false
        bypassCacheOnce = true
        val page = url
        val replayTitle = title.takeIf { customTitle }
        if (page.isBlank()) return false
        return play(page, replayTitle, false)
    }

    private fun restoreCache(cached: StreamCacheRecord) {
        if (cached.episodes.isNotEmpty()) {
            episodes = cached.episodes
            currentEpisodeIndex = cached.episodes.indexOfFirst { it.current }.let { index ->
                if (index >= 0) index else cached.episodes.indexOfFirst { EpisodePlaylist.sameUrl(it.url, cached.pageUrl) }
            }
            episodeLabel = com.balecast.tv.data.EpisodeLabel.fromEpisodes(episodes, currentEpisodeIndex)
        }
        if (cached.sources.isNotEmpty()) {
            sources = cached.sources
        }
        if (cached.sourceName.isNotBlank()) sourceName = cached.sourceName
        if (cached.resolution.isNotBlank()) resolution = cached.resolution
    }

    private fun cancelEpisodeRefresh() {
        refreshGeneration.incrementAndGet()
    }

    private fun scheduleEpisodeRefresh(pageUrl: String) {
        val refresher = episodeRefresher ?: return
        if (pageUrl.isBlank() || StreamClassifier.isDirectStream(pageUrl)) return
        val generation = refreshGeneration.get()
        val series = seriesKey.ifBlank { SeriesKeys.infer(pageUrl) }
        refreshExecutor.execute {
            val playlist = try {
                refresher.refresh(pageUrl)
            } catch (_: Exception) {
                null
            }
            applyEpisodeRefresh(generation, pageUrl, series, playlist)
        }
    }

    private fun applyEpisodeRefresh(
        generation: Int,
        pageUrl: String,
        series: String,
        playlist: EpisodePlaylist?
    ) {
        if (generation != refreshGeneration.get()) return
        if (status != PlaybackStatus.PLAYING) return
        if (!stillWatchingSeries(pageUrl, series)) return
        if (playlist == null || playlist.episodes.size <= 1) return
        if (episodes.size > 1 && playlist.episodes.size < episodes.size) return
        val playingUrl = url.ifBlank { pageUrl }
        val aligned = playlist.withCurrent(playingUrl)
        val currentIndex = aligned.episodes.indexOfFirst { EpisodePlaylist.sameUrl(it.url, playingUrl) }.let { index ->
            if (index >= 0) index else aligned.currentEpisodeIndex
        }
        if (currentIndex < 0) return
        episodes = aligned.episodes.mapIndexed { index, item -> item.copy(current = index == currentIndex) }
        currentEpisodeIndex = currentIndex
        episodeLabel = com.balecast.tv.data.EpisodeLabel.fromEpisodes(episodes, currentEpisodeIndex)
        relatedUrls = SeriesKeys.relatedUrls(playingUrl, EpisodePlaylist(episodes, currentEpisodeIndex), sources)
            .ifEmpty { listOf(playingUrl) }
        persistHistory()
        savePlaybackCache()
        postMain { notifyState() }
    }

    private fun stillWatchingSeries(pageUrl: String, series: String): Boolean {
        if (url.isBlank()) return false
        if (EpisodePlaylist.sameUrl(url, pageUrl)) return true
        if (seriesKey.isNotBlank() && series.isNotBlank() && seriesKey == series) return true
        if (relatedUrls.any { EpisodePlaylist.sameUrl(it, pageUrl) || EpisodePlaylist.sameUrl(it, url) }) return true
        return SeriesKeys.infer(url) == SeriesKeys.infer(pageUrl)
    }

    private fun savePlaybackCache() {
        val page = url
        val stream = lastStreamUrl
        if (page.isBlank() || stream.isBlank()) return
        streamCache.save(
            StreamCacheRecord(
                pageUrl = page,
                streamUrl = stream,
                headers = lastHeaders,
                sourceName = sourceName,
                resolution = resolution,
                episodes = episodes,
                sources = sources,
                cachedAt = System.currentTimeMillis()
            )
        )
    }

    fun markIdle(reason: String = "") {
        cancelEpisodeRefresh()
        busy = false
        playing = false
        positionMs = 0L
        durationMs = 0L
        episodes = emptyList()
        currentEpisodeIndex = -1
        sources = emptyList()
        sourceName = ""
        resolution = ""
        forceSource = false
        failedSources.clear()
        seriesKey = ""
        seriesTitle = ""
        episodeLabel = ""
        relatedUrls = emptyList()
        customTitle = false
        setStatus(PlaybackStatus.IDLE, reason)
        postMain { notifyState() }
    }

    private fun setStatus(next: PlaybackStatus, msg: String) {
        status = next
        message = msg
    }

    private fun notifyState() {
        val snapshot = status()
        listeners.forEach { it.onStateChanged(snapshot) }
    }

    private fun postMain(action: () -> Unit) {
        val handler = main
        if (handler != null) {
            handler.post(action)
        } else {
            action()
        }
    }

    companion object {
        const val DEFAULT_UA =
            "Mozilla/5.0 (Linux; Android 9; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.6099.210 Mobile Safari/537.36"

        fun originOf(url: String): String? {
            return try {
                val uri = java.net.URI(url)
                val scheme = uri.scheme ?: return null
                val host = uri.host ?: return null
                val port = uri.port
                if (port > 0 && port != 80 && port != 443) "$scheme://$host:$port" else "$scheme://$host"
            } catch (_: Exception) {
                null
            }
        }

        private val defaultRefreshExecutor: Executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "balecast-episode-refresh").apply { isDaemon = true }
        }
    }
}
