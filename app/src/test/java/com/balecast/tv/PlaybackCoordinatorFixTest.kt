package com.balecast.tv

import com.balecast.tv.data.HistoryStore
import com.balecast.tv.data.HistoryWrite
import com.balecast.tv.data.MemoryHistoryPersistence
import com.balecast.tv.data.MemoryResumeStore
import com.balecast.tv.data.MemoryStreamCacheStore
import com.balecast.tv.data.StreamCacheRecord
import com.balecast.tv.server.EpisodeItem
import com.balecast.tv.server.PlaybackStatus
import com.balecast.tv.sniff.CapturedHeaders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackCoordinatorFixTest {
    @Test
    fun cachedPlaySyncsRestoredEpisodeLabelIntoHistory() {
        val history = HistoryStore(MemoryHistoryPersistence())
        val cache = MemoryStreamCacheStore()
        val pageUrl = "https://play.example.com/v/999999#balecast_ep=ep22"
        cache.save(
            StreamCacheRecord(
                pageUrl = pageUrl,
                streamUrl = "https://cdn.example.com/line2/index.m3u8",
                headers = CapturedHeaders(referer = "https://play.example.com/v/999999"),
                sourceName = "线路2",
                resolution = "1080p",
                episodes = listOf(
                    EpisodeItem("第01集", "https://play.example.com/v/999999#balecast_ep=ep1", false),
                    EpisodeItem("第22集", pageUrl, true)
                ),
                cachedAt = 10L
            )
        )
        history.upsert(
            HistoryWrite(
                title = "示例综艺",
                url = pageUrl,
                seriesTitle = "示例综艺",
                episodeLabel = "",
                playedAt = 1L
            )
        )
        val coordinator = PlaybackCoordinator(history, MemoryResumeStore(), cache)
        assertTrue(coordinator.play(pageUrl, "示例综艺"))
        assertEquals("第22集", coordinator.status().let { history.list().single().episodeLabel })
        assertEquals("第22集", history.list().single().episodeLabel)
        assertEquals(PlaybackStatus.PLAYING, coordinator.status().status)
    }

    @Test
    fun cancellingSniffMarksIdleAndIgnoresLateFailure() {
        val coordinator = PlaybackCoordinator(
            HistoryStore(MemoryHistoryPersistence()),
            MemoryResumeStore(),
            MemoryStreamCacheStore()
        )
        assertTrue(coordinator.play("https://play.example.com/v/999999", "示例综艺"))
        assertEquals(PlaybackStatus.SNIFFING, coordinator.status().status)
        coordinator.onSniffCancelled()
        assertEquals(PlaybackStatus.IDLE, coordinator.status().status)
        coordinator.onSniffFailed("解析超时：25 秒内未找到可播放的视频流")
        assertEquals(PlaybackStatus.IDLE, coordinator.status().status)
        assertTrue(coordinator.status().message != "解析超时：25 秒内未找到可播放的视频流")
    }
}
