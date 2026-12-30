package com.balecast.tv.sniff

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SnifferEngineTest {
    @Test
    fun collectsHlsAndIgnoresAdsUntilSettleWindow() {
        val engine = SnifferEngine(settleMs = 700, batchSettleMs = 280, maxCollectMs = 1_200)
        engine.start(0)
        val ad = engine.onResource("https://googleads.g.doubleclick.net/pagead/x", null, 10)
        assertTrue(ad is SnifferDecision.Continue)
        val collected = engine.onResource(
            "https://cdn.example.com/index.m3u8?auth=1",
            "application/vnd.apple.mpegurl",
            20
        )
        assertTrue(collected is SnifferDecision.Continue)
        val stillWaiting = engine.onTick(400)
        assertTrue(stillWaiting is SnifferDecision.Continue)
        val probe = engine.onTick(720)
        assertTrue(probe is SnifferDecision.Probe)
        val candidates = (probe as SnifferDecision.Probe).candidates
        assertEquals(1, candidates.size)
        assertEquals(StreamKind.HLS, candidates.single().kind)
    }

    @Test
    fun waitsForHlsBeforeProbingMp4OnlyPool() {
        val engine = SnifferEngine(settleMs = 700, timeoutMs = 25_000)
        engine.start(0)
        val first = engine.onResource("https://cdn.example.com/preview.mp4", "video/mp4", 100)
        assertTrue(first is SnifferDecision.Continue)
        val stillWaiting = engine.onTick(400)
        assertTrue(stillWaiting is SnifferDecision.Continue)
        engine.onResource("https://cdn.example.com/master.m3u8", null, 500)
        val probe = engine.onTick(800)
        assertTrue(probe is SnifferDecision.Probe)
        val urls = (probe as SnifferDecision.Probe).candidates.map { it.url }
        assertTrue(urls.contains("https://cdn.example.com/master.m3u8"))
        assertTrue(urls.contains("https://cdn.example.com/preview.mp4"))
    }

    @Test
    fun probesMp4AfterSettleIfNoHlsArrives() {
        val engine = SnifferEngine(settleMs = 700, timeoutMs = 25_000)
        engine.start(0)
        engine.onResource("https://cdn.example.com/movie.mp4", "video/mp4", 50)
        val probe = engine.onTick(760)
        assertTrue(probe is SnifferDecision.Probe)
        assertEquals(StreamKind.PROGRESSIVE, (probe as SnifferDecision.Probe).candidates.single().kind)
    }

    @Test
    fun timesOutWhenNothingFound() {
        val engine = SnifferEngine(timeoutMs = 25_000)
        engine.start(0)
        engine.onResource("https://site.example/app.js", "application/javascript", 100)
        val timeout = engine.onTick(25_000)
        assertTrue(timeout is SnifferDecision.Timeout)
    }

    @Test
    fun timeoutStillProbesPendingCandidates() {
        val engine = SnifferEngine(settleMs = 700, timeoutMs = 25_000)
        engine.start(0)
        engine.onResource("https://cdn.example.com/movie.mp4", null, 24_800)
        val probe = engine.onTick(25_000)
        assertTrue(probe is SnifferDecision.Probe)
    }

    @Test
    fun keepsCollectingAfterFailedProbeBatch() {
        val engine = SnifferEngine(settleMs = 700, batchSettleMs = 200, timeoutMs = 25_000)
        engine.start(0)
        engine.onBatch(
            listOf(
                "https://cdn.example.com/line1.m3u8",
                "https://cdn.example.com/line2.m3u8"
            ),
            10
        )
        val first = engine.onTick(300)
        assertTrue(first is SnifferDecision.Probe)
        val failed = engine.onProbeFailed(
            listOf("https://cdn.example.com/line1.m3u8", "https://cdn.example.com/line2.m3u8"),
            400
        )
        assertTrue(failed is SnifferDecision.Continue)
        engine.onResource("https://cdn.example.com/line3.m3u8", null, 500)
        val second = engine.onTick(1_250)
        assertTrue(second is SnifferDecision.Probe)
        assertEquals(
            listOf("https://cdn.example.com/line3.m3u8"),
            (second as SnifferDecision.Probe).candidates.map { it.url }
        )
    }

    @Test
    fun ignoresDecoyMp4AndKeepsWaitingForRealStream() {
        val engine = SnifferEngine(settleMs = 700, timeoutMs = 25_000)
        engine.start(0)
        val decoy = engine.onResource("https://example.com/static/media/test.mp4", "video/mp4", 40)
        assertTrue(decoy is SnifferDecision.Continue)
        assertTrue(engine.pendingCandidates().isEmpty())
        engine.onResource("https://cdn.example.com/video/movie-1080p.mp4", "video/mp4", 80)
        val probe = engine.onTick(800)
        assertTrue(probe is SnifferDecision.Probe)
        assertEquals(
            listOf("https://cdn.example.com/video/movie-1080p.mp4"),
            (probe as SnifferDecision.Probe).candidates.map { it.url }
        )
    }
}
