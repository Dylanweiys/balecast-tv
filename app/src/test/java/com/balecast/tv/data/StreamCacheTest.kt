package com.balecast.tv.data

import com.balecast.tv.server.EpisodeItem
import com.balecast.tv.server.SourceItem
import com.balecast.tv.sniff.CapturedHeaders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamCacheTest {
    @Test
    fun cacheHitReturnsInstantPlayPayload() {
        val store = MemoryStreamCacheStore()
        val pageUrl = "https://site.example/play/1.html"
        store.save(
            StreamCacheRecord(
                pageUrl = pageUrl,
                streamUrl = "https://cdn.example/a.m3u8",
                headers = CapturedHeaders(referer = pageUrl, userAgent = "ua"),
                sourceName = "线路1",
                resolution = "1080p",
                episodes = listOf(EpisodeItem("第 1 集", pageUrl, true)),
                sources = listOf(SourceItem("线路1", pageUrl, "1080p", true, true, "https://cdn.example/a.m3u8")),
                cachedAt = 10L
            )
        )
        val hit = CachedResume.lookup(store, "https://site.example/play/1.html/", allowCache = true)
        assertNotNull(hit)
        assertEquals("https://cdn.example/a.m3u8", hit!!.streamUrl)
        assertEquals("1080p", hit.resolution)
        assertEquals(1, hit.episodes.size)
        assertEquals(1, hit.sources.size)
        assertNull(CachedResume.lookup(store, pageUrl, allowCache = false))
    }

    @Test
    fun cacheFailureClearsStaleEntryAndFallsBack() {
        val store = MemoryStreamCacheStore()
        val pageUrl = "https://site.example/play/2.html"
        store.save(
            StreamCacheRecord(
                pageUrl = pageUrl,
                streamUrl = "https://cdn.example/expired.m3u8",
                headers = CapturedHeaders(),
                cachedAt = 11L
            )
        )
        assertNotNull(CachedResume.lookup(store, pageUrl, allowCache = true))
        store.clear(pageUrl)
        assertNull(CachedResume.lookup(store, pageUrl, allowCache = true))
        assertTrue(store.get(pageUrl) == null)
    }

    @Test
    fun sessionCacheHitIsSingleShotAndFailureFallsBack() {
        val store = MemoryStreamCacheStore()
        val pageUrl = "https://site.example/play/5.html"
        store.save(
            StreamCacheRecord(
                pageUrl = pageUrl,
                streamUrl = "https://cdn.example/c.m3u8",
                headers = CapturedHeaders(),
                cachedAt = 12L
            )
        )
        val session = CachedPlaybackSession(store)
        val hit = session.begin(pageUrl, allowCache = true)
        assertNotNull(hit)
        assertTrue(session.fromCache)
        assertTrue(session.consumeFailureFallback())
        assertNull(store.get(pageUrl))
        assertTrue(!session.fromCache)

        store.save(
            StreamCacheRecord(
                pageUrl = pageUrl,
                streamUrl = "https://cdn.example/c.m3u8",
                headers = CapturedHeaders(),
                cachedAt = 13L
            )
        )
        session.begin(pageUrl, allowCache = true)
        session.markStarted()
        assertTrue(!session.consumeFailureFallback())
        assertNotNull(store.get(pageUrl))
    }

    @Test
    fun codecRoundTripPreservesEpisodesAndSources() {
        val record = StreamCacheRecord(
            pageUrl = "https://site.example/play/3.html",
            streamUrl = "https://cdn.example/b.mp4",
            headers = CapturedHeaders(referer = "https://site.example/", cookie = "a=1"),
            sourceName = "线路2",
            resolution = "720p",
            episodes = listOf(
                EpisodeItem("第 1 集", "https://site.example/play/3.html", false),
                EpisodeItem("第 2 集", "https://site.example/play/4.html", true)
            ),
            sources = listOf(
                SourceItem("线路1", "https://site.example/play/3.html", "1080p", true, false),
                SourceItem("线路2", "https://site.example/play/3-2.html", "720p", true, true)
            ),
            cachedAt = 99L
        )
        val decoded = StreamCacheCodec.decode(StreamCacheCodec.encode(listOf(record))).single()
        assertEquals(record.streamUrl, decoded.streamUrl)
        assertEquals(record.headers.cookie, decoded.headers.cookie)
        assertEquals(2, decoded.episodes.size)
        assertEquals("第 2 集", decoded.episodes[1].title)
        assertEquals("线路2", decoded.sources[1].name)
        assertEquals(99L, decoded.cachedAt)
        assertEquals(CACHE_SCHEMA_VERSION, org.json.JSONObject(StreamCacheCodec.encode(listOf(record))).getInt("schemaVersion"))
    }

    @Test
    fun schemaLessLegacyCacheEntriesAreInvalidated() {
        val legacy = """
            {
              "https://site.example/play/legacy.html": {
                "pageUrl": "https://site.example/play/legacy.html",
                "streamUrl": "https://cdn.example/old.m3u8",
                "episodes": [],
                "sources": [],
                "cachedAt": 1
              }
            }
        """.trimIndent()
        assertTrue(StreamCacheCodec.decode(legacy).isEmpty())
        val schema2 = """
            {
              "schemaVersion": 2,
              "records": {
                "https://site.example/play/legacy.html": {
                  "pageUrl": "https://site.example/play/legacy.html",
                  "streamUrl": "https://cdn.example.com/spot/pre-roll-clip.mp4",
                  "episodes": [],
                  "sources": [],
                  "cachedAt": 1
                }
              }
            }
        """.trimIndent()
        assertTrue(StreamCacheCodec.decode(schema2).isEmpty())
        val schema3 = schema2.replace("\"schemaVersion\": 2", "\"schemaVersion\": 3")
        assertTrue(StreamCacheCodec.decode(schema3).isEmpty())
        val schema4 = schema2.replace("\"schemaVersion\": 2", "\"schemaVersion\": 4")
        assertTrue(StreamCacheCodec.decode(schema4).isEmpty())
        val schema5 = schema2.replace("\"schemaVersion\": 2", "\"schemaVersion\": 5")
        assertTrue(StreamCacheCodec.decode(schema5).isEmpty())
        val schema6 = schema2.replace("\"schemaVersion\": 2", "\"schemaVersion\": 6")
        assertTrue(StreamCacheCodec.decode(schema6).isEmpty())
        val current = StreamCacheCodec.encode(
            listOf(
                StreamCacheRecord(
                    pageUrl = "https://site.example/play/legacy.html",
                    streamUrl = "https://cdn.example/new.m3u8",
                    headers = CapturedHeaders(),
                    episodes = listOf(EpisodeItem("第22集", "https://site.example/play/legacy.html#balecast_ep=ep22", true)),
                    cachedAt = 2L
                )
            )
        )
        val decoded = StreamCacheCodec.decode(current)
        assertEquals(1, decoded.size)
        assertEquals("第22集", decoded.single().episodes.single().title)
    }

    @Test
    fun cachedDecoyTestMp4IsIgnoredAndCleared() {
        val store = MemoryStreamCacheStore()
        val pageUrl = "https://site.example/play/decoy.html"
        store.save(
            StreamCacheRecord(
                pageUrl = pageUrl,
                streamUrl = "https://example.com/static/media/test.mp4",
                headers = CapturedHeaders(),
                cachedAt = 21L
            )
        )
        assertNull(CachedResume.lookup(store, pageUrl, allowCache = true))
        assertNull(store.get(pageUrl))
        val encoded = StreamCacheCodec.encode(
            listOf(
                StreamCacheRecord(
                    pageUrl = pageUrl,
                    streamUrl = "https://example.com/static/media/test.mp4",
                    headers = CapturedHeaders(),
                    cachedAt = 22L
                )
            )
        )
        assertTrue(StreamCacheCodec.decode(encoded).isEmpty())
    }
}
