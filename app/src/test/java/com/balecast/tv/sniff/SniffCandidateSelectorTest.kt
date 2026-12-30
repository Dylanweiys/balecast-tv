package com.balecast.tv.sniff

import com.balecast.tv.extract.ProbeResult
import com.balecast.tv.extract.QualityInfo
import com.balecast.tv.extract.StreamProbe
import com.balecast.tv.extract.StreamProber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SniffCandidateSelectorTest {
    @Test
    fun skipsDeadFirstLineAndExposesAllVerified1080Sources() {
        val candidates = (1..7).map { index ->
            StreamCandidate(
                url = "https://cdn.example.com/line$index/index.m3u8",
                kind = StreamKind.HLS,
                headers = CapturedHeaders(referer = "https://play.example.com/")
            )
        }
        val probes = candidates.associate { candidate ->
            val playable = !candidate.url.contains("/line1/")
            candidate.url to if (playable) {
                StreamProbe.evaluate(
                    200,
                    "application/vnd.apple.mpegurl",
                    """
                        #EXTM3U
                        #EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1920x1080
                        1080/index.m3u8
                    """.trimIndent(),
                    candidate.url
                )
            } else {
                ProbeResult(false, detail = "HTTP 404")
            }
        }
        val selection = SniffCandidateSelector.fromResults(candidates, probes)
        assertTrue(selection.playable)
        assertEquals("https://cdn.example.com/line2/index.m3u8", selection.selected?.url)
        assertEquals("1080p", selection.quality)
        assertEquals(6, selection.sources.size)
        assertTrue(selection.sources.all { it.playable })
        assertTrue(selection.sources.all { it.quality == "1080p" })
        assertFalse(selection.sources.any { it.url.contains("/line1/") })
        assertEquals(1, selection.sources.count { it.current })
        assertEquals("https://cdn.example.com/line2/index.m3u8", selection.sources.first { it.current }.url)
    }

    @Test
    fun prefersVerified1080OverHigherAndLowerResolutions() {
        val candidates = listOf(
            StreamCandidate("https://cdn.example.com/4k/index.m3u8", StreamKind.HLS),
            StreamCandidate("https://cdn.example.com/1080/index.m3u8", StreamKind.HLS),
            StreamCandidate("https://cdn.example.com/720/index.m3u8", StreamKind.HLS)
        )
        val probes = mapOf(
            candidates[0].url to ProbeResult(true, QualityInfo.fromHints(2160, 8_000_000)),
            candidates[1].url to ProbeResult(true, QualityInfo.fromHints(1080, 2_000_000)),
            candidates[2].url to ProbeResult(true, QualityInfo.fromHints(720, 1_000_000))
        )
        val selection = SniffCandidateSelector.fromResults(candidates, probes)
        assertEquals("https://cdn.example.com/1080/index.m3u8", selection.selected?.url)
        assertEquals(3, selection.sources.size)
        assertEquals(listOf("1080p", "4K", "720p"), selection.sources.map { it.quality })
    }

    @Test
    fun probeAllUsesCapturedHeaders() {
        val candidate = StreamCandidate(
            url = "https://cdn.example.com/secure/index.m3u8",
            kind = StreamKind.HLS,
            headers = CapturedHeaders(
                referer = "https://play.example.com/watch",
                origin = "https://play.example.com",
                userAgent = "BaleCastTest",
                cookie = "sid=1"
            )
        )
        var seenReferer = ""
        val prober = object : StreamProber, com.balecast.tv.extract.HeaderAwareStreamProber {
            override fun probe(streamUrl: String, referer: String): ProbeResult {
                seenReferer = referer
                return ProbeResult(true, QualityInfo.fromHints(1080))
            }

            override fun probeHeaders(streamUrl: String, headers: com.balecast.tv.extract.PlaybackHeaders): ProbeResult {
                seenReferer = headers.referer
                assertEquals("https://play.example.com", headers.origin)
                assertEquals("BaleCastTest", headers.userAgent)
                assertEquals("sid=1", headers.cookie)
                return ProbeResult(true, QualityInfo.fromHints(1080))
            }
        }
        val selection = SniffCandidateSelector.select(listOf(candidate), prober)
        assertEquals("https://play.example.com/watch", seenReferer)
        assertTrue(selection.playable)
    }
}
