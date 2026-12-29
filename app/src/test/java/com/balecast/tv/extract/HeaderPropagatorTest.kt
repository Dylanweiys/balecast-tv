package com.balecast.tv.extract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HeaderPropagatorTest {
    @Test
    fun mergesSetCookieIntoPlaybackCookieHeader() {
        val merged = HeaderPropagator.mergeCookies(
            "sid=abc",
            listOf("token=xyz; Path=/", "sid=def; HttpOnly")
        )
        assertTrue(merged.contains("sid=def"))
        assertTrue(merged.contains("token=xyz"))
        val headers = HeaderPropagator.playbackHeaders(
            pageUrl = "https://www.example.com/watch/1",
            referer = "https://player.example.com/embed.html",
            cookie = merged
        )
        assertEquals("https://player.example.com/embed.html", headers.referer)
        assertEquals("https://player.example.com", headers.origin)
        assertEquals(merged, headers.cookie)
        assertTrue(headers.userAgent.contains("Mozilla/5.0"))
    }

    @Test
    fun probeUsesFullHeaderSetWhenAvailable() {
        var seen: PlaybackHeaders? = null
        val prober = object : StreamProber, HeaderAwareStreamProber {
            override fun probe(streamUrl: String, referer: String): ProbeResult {
                return ProbeResult(true)
            }

            override fun probeHeaders(streamUrl: String, headers: PlaybackHeaders): ProbeResult {
                seen = headers
                return ProbeResult(true, QualityInfo.fromHints(720))
            }
        }
        val headers = PlaybackHeaders(
            referer = "https://www.example.com/",
            origin = "https://www.example.com",
            userAgent = "TestUA",
            cookie = "a=1"
        )
        SourceProber(prober).probe("https://cdn.example.com/a.m3u8", headers)
        assertEquals("a=1", seen?.cookie)
        assertEquals("TestUA", seen?.userAgent)
        assertEquals("https://www.example.com", seen?.origin)
    }
}
