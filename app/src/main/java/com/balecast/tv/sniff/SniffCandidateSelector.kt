package com.balecast.tv.sniff

import com.balecast.tv.extract.PlaybackHeaders
import com.balecast.tv.extract.ProbeResult
import com.balecast.tv.extract.QualityInfo
import com.balecast.tv.extract.QualityParser
import com.balecast.tv.extract.SourceRanker
import com.balecast.tv.extract.StreamProber
import com.balecast.tv.extract.probeWithHeaders
import com.balecast.tv.server.SourceItem
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

data class SniffSelection(
    val selected: StreamCandidate?,
    val sources: List<SourceItem>,
    val quality: String = "",
    val sourceName: String = ""
) {
    val playable: Boolean get() = selected != null
}

object SniffCandidateSelector {
    const val MAX_CONCURRENT_PROBES = 4
    const val PROBE_WAIT_MS = 8_000L

    fun headersOf(candidate: StreamCandidate): PlaybackHeaders {
        return PlaybackHeaders(
            referer = candidate.headers.referer.orEmpty(),
            origin = candidate.headers.origin.orEmpty(),
            userAgent = candidate.headers.userAgent.orEmpty(),
            cookie = candidate.headers.cookie.orEmpty()
        )
    }

    fun probeAll(
        candidates: List<StreamCandidate>,
        prober: StreamProber,
        waitMs: Long = PROBE_WAIT_MS
    ): Map<String, ProbeResult> {
        if (candidates.isEmpty()) return emptyMap()
        val pool = Executors.newFixedThreadPool(MAX_CONCURRENT_PROBES.coerceAtMost(candidates.size))
        return try {
            val futures = candidates.map { candidate ->
                candidate.url to pool.submit<ProbeResult> {
                    try {
                        prober.probeWithHeaders(candidate.url, headersOf(candidate))
                    } catch (_: Exception) {
                        ProbeResult(false, detail = "探测失败")
                    }
                }
            }
            val results = LinkedHashMap<String, ProbeResult>()
            val deadline = System.currentTimeMillis() + waitMs
            futures.forEach { (url, future) ->
                val remaining = (deadline - System.currentTimeMillis()).coerceAtLeast(1L)
                results[url] = try {
                    future.get(remaining, TimeUnit.MILLISECONDS)
                } catch (_: Exception) {
                    future.cancel(true)
                    ProbeResult(false, detail = "探测超时")
                }
            }
            results
        } finally {
            pool.shutdownNow()
        }
    }

    fun fromResults(
        candidates: List<StreamCandidate>,
        results: Map<String, ProbeResult>
    ): SniffSelection {
        val sources = candidates.mapIndexed { index, candidate ->
            val probe = results[candidate.url] ?: ProbeResult(false, detail = "未探测")
            toSource(index, candidate, probe)
        }
        val playable = sources.filter { it.playable && it.streamUrl.isNotBlank() }
        val best = SourceRanker.selectBest(playable)
        val selected = best?.let { item ->
            candidates.firstOrNull { it.url == item.streamUrl || it.url == item.url }
        }
        val marked = SourceRanker.playableVisible(playable).map { item ->
            item.copy(current = selected != null && (item.streamUrl == selected.url || item.url == selected.url))
        }
        return SniffSelection(
            selected = selected,
            sources = marked,
            quality = best?.quality.orEmpty(),
            sourceName = best?.name.orEmpty()
        )
    }

    fun select(
        candidates: List<StreamCandidate>,
        prober: StreamProber
    ): SniffSelection {
        return fromResults(candidates, probeAll(candidates, prober))
    }

    private fun toSource(index: Int, candidate: StreamCandidate, probe: ProbeResult): SourceItem {
        val name = "线路${index + 1}"
        if (!probe.playable) {
            return SourceItem(
                name = name,
                url = candidate.url,
                quality = "不可用",
                playable = false,
                streamUrl = candidate.url
            )
        }
        val quality = measuredQuality(probe.quality, candidate.url)
        val label = SourceRanker.displayQuality(
            SourceItem(
                name = name,
                url = candidate.url,
                quality = quality.label.ifBlank { "可播放" },
                playable = true,
                width = quality.width,
                height = quality.height
            )
        ).ifBlank { quality.label.ifBlank { "可播放" } }
        return SourceItem(
            name = name,
            url = candidate.url,
            quality = label,
            playable = true,
            streamUrl = candidate.url,
            width = quality.width,
            height = quality.height,
            bandwidth = quality.bandwidth,
            measured = quality.measured || quality.height > 0 || quality.width > 0
        )
    }

    private fun measuredQuality(quality: QualityInfo, stream: String): QualityInfo {
        return if (quality.height > 0 || quality.width > 0) quality else QualityParser.parse(stream, stream)
    }
}
