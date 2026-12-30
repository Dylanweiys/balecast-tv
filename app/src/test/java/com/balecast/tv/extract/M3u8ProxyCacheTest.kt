package com.balecast.tv.extract

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class M3u8ProxyCacheTest {
    private var now = 1_000L

    @Before
    fun setUp() {
        M3u8Proxy.clearCache()
        now = 1_000L
        M3u8Proxy.clock = { now }
    }

    @After
    fun tearDown() {
        M3u8Proxy.clearCache()
        M3u8Proxy.clock = { System.currentTimeMillis() }
    }

    @Test
    fun returnsCachedPlaylistWithinTtlWithoutRefetch() {
        val session = session("https://cdn.example.com/hls/index.m3u8")
        var fetches = 0
        val first = M3u8Proxy.render(session) { _, _ ->
            fetches++
            playlist("seg0.ts")
        }
        now += 10_000L
        val second = M3u8Proxy.render(session) { _, _ ->
            fetches++
            playlist("other.ts")
        }
        assertEquals(1, fetches)
        assertEquals(first, second)
        assertTrue(second!!.contains("seg0.ts"))
    }

    @Test
    fun refetchesAfterTtlExpiry() {
        val session = session("https://cdn.example.com/hls/expire.m3u8")
        var fetches = 0
        M3u8Proxy.render(session) { _, _ ->
            fetches++
            playlist("old.ts")
        }
        now += M3u8Proxy.CACHE_TTL_MS
        val refreshed = M3u8Proxy.render(session) { _, _ ->
            fetches++
            playlist("new.ts")
        }
        assertEquals(2, fetches)
        assertTrue(refreshed!!.contains("new.ts"))
    }

    @Test
    fun evictsOldestEntryWhenCacheExceedsMaxSize() {
        repeat(M3u8Proxy.CACHE_MAX_ENTRIES) { index ->
            M3u8Proxy.render(session("https://cdn.example.com/hls/$index.m3u8")) { _, _ ->
                playlist("seg$index.ts")
            }
        }
        assertEquals(M3u8Proxy.CACHE_MAX_ENTRIES, M3u8Proxy.cacheSize())
        M3u8Proxy.render(session("https://cdn.example.com/hls/overflow.m3u8")) { _, _ ->
            playlist("overflow.ts")
        }
        assertEquals(M3u8Proxy.CACHE_MAX_ENTRIES, M3u8Proxy.cacheSize())
        var refetchOldest = 0
        M3u8Proxy.render(session("https://cdn.example.com/hls/0.m3u8")) { _, _ ->
            refetchOldest++
            playlist("reloaded.ts")
        }
        assertEquals(1, refetchOldest)
    }

    private fun session(url: String): M3u8ProxySession {
        return M3u8ProxySession(
            url,
            PlaybackHeaders(referer = "https://www.example.com/", userAgent = "BaleCastTest")
        )
    }

    private fun playlist(segment: String): String {
        return """
            #EXTM3U
            #EXTINF:10.0,
            https://cdn.example.com/hls/$segment
            #EXT-X-ENDLIST
        """.trimIndent()
    }
}
