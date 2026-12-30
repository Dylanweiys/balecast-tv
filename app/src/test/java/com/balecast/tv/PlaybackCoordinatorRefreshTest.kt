package com.balecast.tv

import com.balecast.tv.data.HistoryStore
import com.balecast.tv.data.MemoryHistoryPersistence
import com.balecast.tv.data.MemoryResumeStore
import com.balecast.tv.data.MemoryStreamCacheStore
import com.balecast.tv.data.StreamCacheRecord
import com.balecast.tv.extract.EpisodeListRefresher
import com.balecast.tv.extract.EpisodePlaylist
import com.balecast.tv.server.EpisodeItem
import com.balecast.tv.server.PlaybackStatus
import com.balecast.tv.sniff.CapturedHeaders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class PlaybackCoordinatorRefreshTest {
    private val syncExecutor = Executor { command -> command.run() }

    @Test
    fun cachedPlayStartsImmediatelyThenMergesNewEpisodes() {
        val cache = MemoryStreamCacheStore()
        val pageUrl = "https://play.example.com/show/1.html"
        val cachedEpisodes = episodeRange(pageUrl, 1, 10, current = 3)
        cache.save(
            StreamCacheRecord(
                pageUrl = pageUrl,
                streamUrl = "https://cdn.example.com/show/ep3.m3u8",
                headers = CapturedHeaders(referer = pageUrl),
                episodes = cachedEpisodes,
                cachedAt = 10L
            )
        )
        val resolved = AtomicBoolean(false)
        val refreshStarted = CountDownLatch(1)
        val releaseRefresh = CountDownLatch(1)
        val executor = Executors.newSingleThreadExecutor()
        val refresher = EpisodeListRefresher { url ->
            refreshStarted.countDown()
            releaseRefresh.await(3, TimeUnit.SECONDS)
            EpisodePlaylist(episodeRange(url, 1, 11, current = 3), 2)
        }
        val coordinator = PlaybackCoordinator(
            HistoryStore(MemoryHistoryPersistence()),
            MemoryResumeStore(),
            cache,
            refresher,
            executor
        )
        coordinator.addListener(object : CoordinatorListener {
            override fun onPlayResolved(stream: ResolvedStream) {
                resolved.set(true)
                assertEquals(PlaybackStatus.PLAYING, coordinator.status().status)
                assertEquals("https://cdn.example.com/show/ep3.m3u8", stream.streamUrl)
            }
        })

        try {
            assertTrue(coordinator.play(pageUrl, "示例剧"))
            assertEquals(PlaybackStatus.PLAYING, coordinator.status().status)
            assertEquals(10, coordinator.status().episodes.size)
            assertTrue(refreshStarted.await(3, TimeUnit.SECONDS))
            assertEquals(PlaybackStatus.PLAYING, coordinator.status().status)
            releaseRefresh.countDown()
            val deadline = System.currentTimeMillis() + 3_000L
            while (coordinator.status().episodes.size < 11 && System.currentTimeMillis() < deadline) {
                Thread.sleep(20L)
            }
            assertEquals(11, coordinator.status().episodes.size)
            assertEquals("第11集", coordinator.status().episodes.last().title)
            assertEquals(2, coordinator.status().currentEpisodeIndex)
            assertTrue(coordinator.status().episodes[2].current)
            assertEquals("第03集", coordinator.status().episodes[2].title)
            val stored = cache.get(pageUrl)
            assertEquals(11, stored!!.episodes.size)
            assertEquals("https://cdn.example.com/show/ep3.m3u8", stored.streamUrl)
        } finally {
            releaseRefresh.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun backgroundRefreshFailureLeavesPlaybackUntouched() {
        val cache = MemoryStreamCacheStore()
        val pageUrl = "https://play.example.com/show/2.html"
        cache.save(
            StreamCacheRecord(
                pageUrl = pageUrl,
                streamUrl = "https://cdn.example.com/show/ep1.m3u8",
                headers = CapturedHeaders(),
                episodes = episodeRange(pageUrl, 1, 4, current = 1),
                cachedAt = 11L
            )
        )
        val coordinator = PlaybackCoordinator(
            HistoryStore(MemoryHistoryPersistence()),
            MemoryResumeStore(),
            cache,
            EpisodeListRefresher { throw IllegalStateException("network down") },
            syncExecutor
        )
        assertTrue(coordinator.play(pageUrl, "示例剧"))
        assertEquals(PlaybackStatus.PLAYING, coordinator.status().status)
        assertEquals(4, coordinator.status().episodes.size)
        assertEquals("缓存续播", coordinator.status().message)
        assertEquals(4, cache.get(pageUrl)!!.episodes.size)
    }

    @Test
    fun staleRefreshIsIgnoredAfterSwitchingShows() {
        val cache = MemoryStreamCacheStore()
        val first = "https://play.example.com/show/a.html"
        val second = "https://play.example.com/other/b.html"
        cache.save(
            StreamCacheRecord(
                pageUrl = first,
                streamUrl = "https://cdn.example.com/a.m3u8",
                headers = CapturedHeaders(),
                episodes = episodeRange(first, 1, 3, current = 1),
                cachedAt = 12L
            )
        )
        cache.save(
            StreamCacheRecord(
                pageUrl = second,
                streamUrl = "https://cdn.example.com/b.m3u8",
                headers = CapturedHeaders(),
                episodes = episodeRange(second, 1, 2, current = 1),
                cachedAt = 13L
            )
        )
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val refreshes = AtomicInteger(0)
        val executor = Executors.newSingleThreadExecutor()
        val coordinator = PlaybackCoordinator(
            HistoryStore(MemoryHistoryPersistence()),
            MemoryResumeStore(),
            cache,
            EpisodeListRefresher { url ->
                refreshes.incrementAndGet()
                if (url == first) {
                    started.countDown()
                    release.await(3, TimeUnit.SECONDS)
                    EpisodePlaylist(episodeRange(first, 1, 8, current = 1), 0)
                } else {
                    EpisodePlaylist(episodeRange(second, 1, 2, current = 1), 0)
                }
            },
            executor
        )
        try {
            assertTrue(coordinator.play(first, "剧A"))
            assertTrue(started.await(3, TimeUnit.SECONDS))
            assertEquals(PlaybackStatus.PLAYING, coordinator.status().status)
            assertTrue(coordinator.play(second, "剧B"))
            release.countDown()
            executor.shutdown()
            assertTrue(executor.awaitTermination(3, TimeUnit.SECONDS))
            assertEquals(PlaybackStatus.PLAYING, coordinator.status().status)
            assertEquals(second, coordinator.status().url)
            assertEquals(2, coordinator.status().episodes.size)
            assertEquals("https://cdn.example.com/b.m3u8", cache.get(second)!!.streamUrl)
            assertEquals(3, cache.get(first)!!.episodes.size)
            assertTrue(refreshes.get() >= 1)
        } finally {
            release.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun idleCoordinatorDoesNotRefreshUntilCachedPlay() {
        val calls = AtomicInteger(0)
        val coordinator = PlaybackCoordinator(
            HistoryStore(MemoryHistoryPersistence()),
            MemoryResumeStore(),
            MemoryStreamCacheStore(),
            EpisodeListRefresher {
                calls.incrementAndGet()
                null
            },
            syncExecutor
        )
        assertEquals(PlaybackStatus.IDLE, coordinator.status().status)
        assertEquals(0, calls.get())
        assertTrue(coordinator.play("https://play.example.com/show/fresh.html", "新剧"))
        assertEquals(PlaybackStatus.SNIFFING, coordinator.status().status)
        assertEquals(0, calls.get())
    }

    private fun episodeRange(base: String, from: Int, to: Int, current: Int): List<EpisodeItem> {
        return (from..to).map { index ->
            EpisodeItem(
                title = "第${index.toString().padStart(2, '0')}集",
                url = if (index == current) base else "$base?ep=$index",
                current = index == current
            )
        }
    }
}
