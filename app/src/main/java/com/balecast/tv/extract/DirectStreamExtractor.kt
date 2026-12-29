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
        val measured = SourceProber(request.prober).measure(request.url, headers)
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
}
