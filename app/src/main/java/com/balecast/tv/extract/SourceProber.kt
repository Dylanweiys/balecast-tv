package com.balecast.tv.extract

class SourceProber(
    private val prober: StreamProber
) {
    fun probe(streamUrl: String, headers: PlaybackHeaders = PlaybackHeaders()): ProbeResult {
        val referer = headers.referer.ifBlank { streamUrl }
        return prober.probeWithHeaders(streamUrl, headers.copy(referer = referer))
    }

    fun firstPlayable(urls: List<String>, headers: PlaybackHeaders): Pair<String, ProbeResult>? {
        urls.forEach { url ->
            if (url.isBlank()) return@forEach
            val result = try {
                probe(url, headers)
            } catch (_: Exception) {
                ProbeResult(false, detail = "探测失败")
            }
            if (result.playable) return url to result
        }
        return null
    }

    fun measure(streamUrl: String, headers: PlaybackHeaders): QualityInfo {
        return try {
            val probe = probe(streamUrl, headers)
            if (probe.playable) {
                val quality = probe.quality
                if (quality.height > 0 || quality.width > 0) quality else QualityParser.parse(streamUrl, streamUrl)
            } else {
                QualityParser.parse(streamUrl, streamUrl)
            }
        } catch (_: Exception) {
            QualityParser.parse(streamUrl, streamUrl)
        }
    }
}
