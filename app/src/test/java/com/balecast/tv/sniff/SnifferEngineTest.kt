package com.balecast.tv.sniff

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SnifferEngineTest {
    @Test
    fun playsHlsImmediatelyAndIgnoresAds() {
        val engine = SnifferEngine()
        engine.start(0)
        val ad = engine.onResource("https://googleads.g.doubleclick.net/pagead/x", null, 10)
        assertTrue(ad is SnifferDecision.Continue)
        val play = engine.onResource(
            "https://cdn.example.com/index.m3u8?auth=1",
            "application/vnd.apple.mpegurl",
            20
        )
        assertTrue(play is SnifferDecision.Play)
        assertEquals(StreamKind.HLS, (play as SnifferDecision.Play).candidate.kind)
    }

    @Test
    fun waitsForHlsBeforeAcceptingMp4() {
        val engine = SnifferEngine(mp4GraceMs = 1500, timeoutMs = 25_000)
        engine.start(0)
        val first = engine.onResource("https://cdn.example.com/preview.mp4", "video/mp4", 100)
        assertTrue(first is SnifferDecision.Continue)
        val stillWaiting = engine.onTick(1000)
        assertTrue(stillWaiting is SnifferDecision.Continue)
        val hls = engine.onResource("https://cdn.example.com/master.m3u8", null, 1200)
        assertTrue(hls is SnifferDecision.Play)
        assertEquals("https://cdn.example.com/master.m3u8", (hls as SnifferDecision.Play).candidate.url)
    }

    @Test
    fun playsMp4AfterGraceIfNoHlsArrives() {
        val engine = SnifferEngine(mp4GraceMs = 1500, timeoutMs = 25_000)
        engine.start(0)
        engine.onResource("https://cdn.example.com/movie.mp4", "video/mp4", 50)
        val play = engine.onTick(1600)
        assertTrue(play is SnifferDecision.Play)
        assertEquals(StreamKind.PROGRESSIVE, (play as SnifferDecision.Play).candidate.kind)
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
    fun timeoutStillPlaysPendingMp4() {
        val engine = SnifferEngine(mp4GraceMs = 1500, timeoutMs = 25_000)
        engine.start(0)
        engine.onResource("https://cdn.example.com/movie.mp4", null, 24_800)
        val play = engine.onTick(25_000)
        assertTrue(play is SnifferDecision.Play)
    }
}
