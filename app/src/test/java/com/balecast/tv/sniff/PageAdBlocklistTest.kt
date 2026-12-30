package com.balecast.tv.sniff

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageAdBlocklistTest {
    @Test
    fun adApiMediaUrlsAreBlockedAndFeatureM3u8StillEntersPool() {
        val blocklist = PageAdBlocklist()
        val engine = SnifferEngine(settleMs = 700, timeoutMs = 25_000)
        engine.start(0)

        val adApi = "https://play.example.com/api/video/getadsdatalist?vid=9"
        val adPayload = """
            {"code":0,"data":[{"url":"https://cdn.example.com/spot/pre-roll-clip.mp4"}]}
        """.trimIndent()
        val fromAdApi = blocklist.ingestAjax(adPayload, adApi)
        assertTrue(fromAdApi.isEmpty())
        assertTrue(blocklist.isBlocked("https://cdn.example.com/spot/pre-roll-clip.mp4"))
        assertTrue(blocklist.shouldIgnoreMedia("https://cdn.example.com/spot/pre-roll-clip.mp4?token=1"))

        if (!blocklist.shouldIgnoreMedia("https://cdn.example.com/spot/pre-roll-clip.mp4")) {
            engine.onResource("https://cdn.example.com/spot/pre-roll-clip.mp4", "video/mp4", 40)
        }
        assertTrue(engine.pendingCandidates().isEmpty())

        val featureApi = "https://play.example.com/api/video/detail?vid=9"
        val featurePayload = """
            {"code":0,"data":{"url":"https://cdn.example.com/feature/index.m3u8"}}
        """.trimIndent()
        val featureUrls = blocklist.ingestAjax(featurePayload, featureApi)
        assertEquals(listOf("https://cdn.example.com/feature/index.m3u8"), featureUrls)
        featureUrls.forEach { url ->
            if (!blocklist.shouldIgnoreMedia(url)) {
                engine.onResource(url, "application/vnd.apple.mpegurl", 80)
            }
        }
        val probe = engine.onTick(800)
        assertTrue(probe is SnifferDecision.Probe)
        assertEquals(
            listOf("https://cdn.example.com/feature/index.m3u8"),
            (probe as SnifferDecision.Probe).candidates.map { it.url }
        )
        assertFalse(blocklist.isBlocked("https://cdn.example.com/feature/index.m3u8"))
    }

    @Test
    fun laterInterceptOfBlockedAdClipIsIgnored() {
        val blocklist = PageAdBlocklist()
        blocklist.ingestAjax(
            """{"ad":"https://cdn.example.com/media/opening-spot.mp4"}""",
            "https://play.example.com/ads/preroll.json"
        )
        assertTrue(blocklist.shouldIgnoreMedia("https://cdn.example.com/media/opening-spot.mp4"))
        assertFalse(blocklist.shouldIgnoreMedia("https://cdn.example.com/feature/index.m3u8"))
    }
}
