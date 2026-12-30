package com.balecast.tv.data

import com.balecast.tv.server.HistoryItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryIndexFixTest {
    @Test
    fun updateTitleOnlyTouchesMatchingHistoryEntry() {
        val first = HistoryItem(
            title = "示例剧集甲",
            url = "https://play.example.com/show/aaa",
            playedAt = 1L,
            seriesKey = "url:https://play.example.com/show/aaa",
            episodeLabel = "第2集"
        )
        val second = HistoryItem(
            title = "示例剧集乙",
            url = "https://play.example.com/show/bbb",
            playedAt = 2L,
            seriesKey = "url:https://play.example.com/show/bbb",
            episodeLabel = "第7集"
        )
        val updated = HistoryIndex.updateTitle(
            listOf(second, first),
            url = first.url,
            title = "示例剧集甲 更新",
            seriesTitle = "示例剧集甲 更新",
            episodeLabel = "第3集"
        )
        val matched = updated.first { it.url == first.url }
        val untouched = updated.first { it.url == second.url }
        assertEquals("示例剧集甲 更新", matched.title)
        assertEquals("第3集", matched.episodeLabel)
        assertEquals("示例剧集乙", untouched.title)
        assertEquals("第7集", untouched.episodeLabel)
        assertEquals(2, updated.size)
    }

    @Test
    fun vodNumericIdIsNotUsedAsEpisodeLabel() {
        val url = "https://example.com/vod/2026929129"
        assertEquals("", EpisodeLabel.inferFromUrl(url))
        assertEquals("", EpisodeLabel.sanitize("2026929129", url))
        val store = HistoryStore(MemoryHistoryPersistence())
        store.upsert(
            HistoryWrite(
                title = "示例影片",
                url = url,
                seriesTitle = "示例影片",
                episodeLabel = "2026929129",
                playedAt = 1L
            )
        )
        val items = store.list()
        assertEquals(1, items.size)
        assertEquals("示例影片", items[0].title)
        assertEquals("", items[0].episodeLabel)
        assertTrue(items[0].episodeLabel != "2026929129")
    }

    @Test
    fun migrateClearsCorruptFivePlusDigitEpisodeLabels() {
        val corrupted = listOf(
            HistoryItem(
                title = "示例影片",
                url = "https://example.com/vod/2026929129",
                playedAt = 2L,
                seriesKey = "url:https://example.com/vod/2026929129",
                episodeLabel = "2026929129"
            ),
            HistoryItem(
                title = "另一部影片",
                url = "https://example.com/watch/88",
                playedAt = 1L,
                seriesKey = "url:https://example.com/watch/88",
                episodeLabel = "第8集"
            )
        )
        val migrated = HistoryIndex.migrate(corrupted)
        assertEquals("", migrated.first { it.url.contains("/vod/") }.episodeLabel)
        assertEquals("第8集", migrated.first { it.url.contains("/watch/") }.episodeLabel)
    }
}
