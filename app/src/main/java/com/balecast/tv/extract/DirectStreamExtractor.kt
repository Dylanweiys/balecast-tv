package com.balecast.tv.extract

import com.balecast.tv.net.SiteHttpPolicies
import com.balecast.tv.sniff.StreamClassifier

class DirectStreamExtractor : SiteExtractor {
    override val id: String = "direct"
    override val claimsExclusively: Boolean = true

    override fun canHandle(url: String): Boolean = StreamClassifier.isDirectStream(url)

    override fun extract(request: ExtractionRequest): ExtractionResult {
        val headers = SiteHttpPolicies.playbackHeaders(request.url).let { policy ->
            if (policy.referer.isNotBlank() || policy.userAgent.isNotBlank()) policy
            else HeaderPropagator.playbackHeaders(request.url)
        }
        val measured = SourceProber(userDirectProber(request.prober)).measure(request.url, headers)
        return ExtractionResult.Playable(
            streamUrl = request.url,
            title = null,
            source = "direct",
            pageUrl = request.url,
            sourceName = "直链",
            quality = measured.label,
            headers = headers,
            seriesKey = SeriesKeys.infer(request.url)
        )
    }

    private fun userDirectProber(prober: StreamProber): StreamProber {
        if (prober !is StreamProbe) return prober
        return object : StreamProber, HeaderAwareStreamProber {
            override fun probe(streamUrl: String, referer: String): ProbeResult {
                return prober.probeHeaders(
                    streamUrl,
                    PlaybackHeaders(referer = referer),
                    rejectTinyProgressive = false
                )
            }

            override fun probeHeaders(streamUrl: String, headers: PlaybackHeaders): ProbeResult {
                return prober.probeHeaders(streamUrl, headers, rejectTinyProgressive = false)
            }
        }
    }
}
