package com.balecast.tv.extract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class M3u8AdFilterTest {
    @Test
    fun stripsMinorityHostPrerollDiscontinuityBlock() {
        val playlist = """
            #EXTM3U
            #EXT-X-TARGETDURATION:10
            #EXTINF:6.0,
            https://ads.example.com/preroll/seg0.ts
            #EXTINF:6.0,
            https://ads.example.com/preroll/seg1.ts
            #EXT-X-DISCONTINUITY
            #EXTINF:10.0,
            https://cdn.example.com/video/seg0.ts
            #EXTINF:10.0,
            https://cdn.example.com/video/seg1.ts
            #EXTINF:10.0,
            https://cdn.example.com/video/seg2.ts
            #EXTINF:10.0,
            https://cdn.example.com/video/seg3.ts
            #EXT-X-ENDLIST
        """.trimIndent()
        val result = M3u8AdFilter.filter(playlist, "https://cdn.example.com/video/index.m3u8")
        assertTrue(result.adsRemoved)
        assertFalse(result.playlist.contains("ads.example.com"))
        assertTrue(result.playlist.contains("https://cdn.example.com/video/seg0.ts"))
        assertTrue(result.playlist.contains("#EXT-X-ENDLIST"))
    }

    @Test
    fun stripsShortMidrollSurroundedByContent() {
        val playlist = """
            #EXTM3U
            #EXTINF:10.0,
            https://cdn.example.com/show/a0.ts
            #EXTINF:10.0,
            https://cdn.example.com/show/a1.ts
            #EXT-X-DISCONTINUITY
            #EXTINF:5.0,
            https://ads.example.net/mid/ad0.ts
            #EXTINF:5.0,
            https://ads.example.net/mid/ad1.ts
            #EXT-X-DISCONTINUITY
            #EXTINF:10.0,
            https://cdn.example.com/show/b0.ts
            #EXTINF:10.0,
            https://cdn.example.com/show/b1.ts
        """.trimIndent()
        val result = M3u8AdFilter.filter(playlist, "https://cdn.example.com/show/index.m3u8")
        assertTrue(result.adsRemoved)
        assertFalse(result.playlist.contains("ads.example.net"))
        assertTrue(result.playlist.contains("/show/a0.ts"))
        assertTrue(result.playlist.contains("/show/b1.ts"))
    }

    @Test
    fun neverStripsSingleHostFullLengthOrMasterPlaylist() {
        val single = """
            #EXTM3U
            #EXTINF:10.0,
            seg0.ts
            #EXT-X-DISCONTINUITY
            #EXTINF:10.0,
            seg1.ts
            #EXTINF:10.0,
            seg2.ts
            #EXT-X-KEY:METHOD=AES-128,URI="key.bin"
            #EXTINF:10.0,
            seg3.ts
        """.trimIndent()
        val safe = M3u8AdFilter.filter(single, "https://cdn.example.com/hls/index.m3u8")
        assertFalse(safe.adsRemoved)
        assertTrue(safe.playlist.contains("https://cdn.example.com/hls/seg0.ts"))
        assertTrue(safe.playlist.contains("""URI="https://cdn.example.com/hls/key.bin""""))

        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=1280x720
            https://cdn.example.com/hls/720.m3u8
            #EXT-X-DISCONTINUITY
        """.trimIndent()
        val masterResult = M3u8AdFilter.filter(master, "https://cdn.example.com/hls/master.m3u8")
        assertFalse(masterResult.adsRemoved)
        assertTrue(masterResult.playlist.contains("720.m3u8"))
    }

    @Test
    fun proxyRenderFallsBackWhenFetchFails() {
        M3u8Proxy.clearCache()
        val session = M3u8ProxySession(
            "https://cdn.example.com/hls/index.m3u8",
            PlaybackHeaders(referer = "https://www.example.com/")
        )
        assertEquals(null, M3u8Proxy.render(session) { _, _ -> null })
        val cleaned = M3u8Proxy.render(session) { _, headers ->
            assertEquals("https://www.example.com/", headers.referer)
            """
                #EXTM3U
                #EXTINF:4.0,
                https://ads.example.com/a.ts
                #EXT-X-DISCONTINUITY
                #EXTINF:10.0,
                https://cdn.example.com/hls/main0.ts
                #EXTINF:10.0,
                https://cdn.example.com/hls/main1.ts
                #EXTINF:10.0,
                https://cdn.example.com/hls/main2.ts
            """.trimIndent()
        }
        assertTrue(cleaned!!.contains("main0.ts"))
        assertFalse(cleaned.contains("ads.example.com"))
    }
}
