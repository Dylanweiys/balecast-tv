package com.balecast.tv.data

import com.balecast.tv.extract.EpisodePlaylist
import com.balecast.tv.server.EpisodeItem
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
    fun episodeLabelComesFromCurrentEpisodeTitleAndStaysBlankWithoutPlaylist() {
        val playlist = EpisodePlaylist(
            episodes = listOf(
                EpisodeItem("第01集", "https://play.example.com/v/999999#balecast_ep=ep1", false),
                EpisodeItem("第22集", "https://play.example.com/v/999999#balecast_ep=ep22", true)
            ),
            currentEpisodeIndex = 1
        )
        assertEquals("第22集", EpisodeLabel.fromPlaylist(playlist))
        assertEquals("", EpisodeLabel.fromPlaylist(EpisodePlaylist()))
        assertEquals(
            "",
            EpisodeLabel.fromPlaylist(
                EpisodePlaylist(
                    episodes = listOf(EpisodeItem("1", "https://example.com/movie-1.html", true)),
                    currentEpisodeIndex = 0
                )
            )
        )
        val store = HistoryStore(MemoryHistoryPersistence())
        store.upsert(
            HistoryWrite(
                title = "示例影片",
                url = "https://example.com/vod/2026929129",
                seriesTitle = "示例影片",
                episodeLabel = "",
                playedAt = 1L
            )
        )
        store.upsert(
            HistoryWrite(
                title = "示例电影",
                url = "https://example.com/movie-1.html",
                seriesTitle = "示例电影",
                episodeLabel = "",
                playedAt = 2L
            )
        )
        val items = store.list()
        assertEquals("", items.first { it.url.contains("/vod/") }.episodeLabel)
        assertEquals("", items.first { it.url.contains("movie-1") }.episodeLabel)
        assertTrue(items.none { it.episodeLabel == "2026929129" || it.episodeLabel == "1" })
    }

    @Test
    fun migrateClearsCorruptFivePlusDigitEpisodeLabelsWithoutGuessingUrlDigits() {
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
