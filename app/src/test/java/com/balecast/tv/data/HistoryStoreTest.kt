package com.balecast.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryStoreTest {
    @Test
    fun switchingBilibiliPagesKeepsSingleSeriesHistory() {
        val store = HistoryStore(MemoryHistoryPersistence())
        val seriesTitle = "示例剧集 第一季 Sample Series"
        store.upsert(
            HistoryWrite(
                title = seriesTitle,
                url = "https://www.bilibili.com/video/BV1000000001?p=1",
                seriesKey = "bilibili:bv:bv1000000001",
                seriesTitle = seriesTitle,
                episodeLabel = "第一季1",
                relatedUrls = (1..16).map { "https://www.bilibili.com/video/BV1000000001?p=$it" },
                playedAt = 1L
            )
        )
        store.upsert(
            HistoryWrite(
                title = seriesTitle,
                url = "https://www.bilibili.com/video/BV1000000001?p=6",
                seriesKey = "bilibili:bv:bv1000000001",
                seriesTitle = seriesTitle,
                episodeLabel = "第一季6",
                relatedUrls = (1..16).map { "https://www.bilibili.com/video/BV1000000001?p=$it" },
                positionMs = 330_000L,
                durationMs = 6_430_000L,
                playedAt = 2L
            )
        )
        val items = store.list()
        assertEquals(1, items.size)
        assertEquals(seriesTitle, items[0].title)
        assertEquals("第一季6", items[0].episodeLabel)
        assertEquals("https://www.bilibili.com/video/BV1000000001?p=6", items[0].url)
        assertEquals(330_000L, items[0].positionMs)
        assertEquals(6_430_000L, items[0].durationMs)
    }

    @Test
    fun switchingCmsEpisodesAndSourcesKeepsSingleHistory() {
        val store = HistoryStore(MemoryHistoryPersistence())
        store.upsert(
            HistoryWrite(
                title = "测试剧集",
                url = "https://stream.example.com/play/243/2-6.html",
                seriesTitle = "测试剧集",
                episodeLabel = "第06集",
                relatedUrls = listOf(
                    "https://stream.example.com/play/243/2-6.html",
                    "https://stream.example.com/play/243/2-7.html",
                    "https://stream.example.com/play/243/3-6.html"
                ),
                playedAt = 1L
            )
        )
        store.upsert(
            HistoryWrite(
                title = "测试剧集",
                url = "https://stream.example.com/play/243/2-7.html",
                seriesTitle = "测试剧集",
                episodeLabel = "第07集",
                playedAt = 2L
            )
        )
        store.upsert(
            HistoryWrite(
                title = "测试剧集",
                url = "https://stream.example.com/play/243/3-6.html",
                seriesTitle = "测试剧集",
                episodeLabel = "第06集",
                playedAt = 3L
            )
        )
        val items = store.list()
        assertEquals(1, items.size)
        assertEquals("https://stream.example.com/play/243/3-6.html", items[0].url)
        assertEquals("测试剧集", items[0].title)
        assertEquals("第06集", items[0].episodeLabel)
        assertTrue(store.delete(items[0].url))
        assertTrue(store.list().isEmpty())
    }

    @Test
    fun loadingLegacyDuplicateSeriesHistoryDeduplicatesNewestEpisode() {
        val legacy = """
            [
              {"title":"示例剧集 第一季","url":"https://www.bilibili.com/video/BV1000000001?p=6","playedAt":20,"episodeLabel":"第一季6"},
              {"title":"示例剧集 第一季","url":"https://m.bilibili.com/video/BV1000000001?p=1","playedAt":10}
            ]
        """.trimIndent()
        val store = HistoryStore(MemoryHistoryPersistence(legacy))
        val items = store.list()
        assertEquals(1, items.size)
        assertEquals("https://www.bilibili.com/video/BV1000000001?p=6", items[0].url)
        assertEquals("示例剧集 第一季", items[0].title)
        assertEquals("bilibili:bv:bv1000000001", items[0].seriesKey)
        assertEquals(20L, items[0].playedAt)
    }

    @Test
    fun episodeListOverlapMergesUnknownSiteHistory() {
        val store = HistoryStore(MemoryHistoryPersistence())
        store.upsert(
            HistoryWrite(
                title = "未知站点剧集",
                url = "https://video.example/show/aaa",
                seriesTitle = "未知站点剧集",
                episodeLabel = "第1集",
                relatedUrls = listOf(
                    "https://video.example/show/aaa",
                    "https://video.example/show/bbb"
                ),
                playedAt = 1L
            )
        )
        store.upsert(
            HistoryWrite(
                title = "第2集",
                url = "https://video.example/show/bbb",
                episodeLabel = "第2集",
                relatedUrls = listOf(
                    "https://video.example/show/aaa",
                    "https://video.example/show/bbb"
                ),
                positionMs = 90_000L,
                playedAt = 2L
            )
        )
        val items = store.list()
        assertEquals(1, items.size)
        assertEquals("未知站点剧集", items[0].title)
        assertEquals("https://video.example/show/bbb", items[0].url)
        assertEquals("第2集", items[0].episodeLabel)
        assertEquals(90_000L, items[0].positionMs)
    }

    @Test
    fun customTitleSurvivesExtractionEpisodeSwitchAndProgressSave() {
        val store = HistoryStore(MemoryHistoryPersistence())
        val urlP1 = "https://www.bilibili.com/video/BV1000000001?p=1"
        val urlP6 = "https://www.bilibili.com/video/BV1000000001?p=6"
        val customTitle = "我的示例剧集"
        val webpageTitle = "示例剧集 第一季 Sample Series"
        val related = (1..16).map { "https://www.bilibili.com/video/BV1000000001?p=$it" }

        val pushed = PlaybackTitle.decide(customTitle, false, "", "", false, null, urlP1)
        store.upsert(
            HistoryWrite(
                title = pushed.title,
                url = urlP1,
                seriesKey = "bilibili:bv:bv1000000001",
                seriesTitle = pushed.title,
                episodeLabel = "第一季1",
                relatedUrls = related,
                customTitle = pushed.customTitle,
                playedAt = 1L
            )
        )

        val afterExtract = PlaybackTitle.afterExtraction(
            pushed.customTitle,
            pushed.title,
            webpageTitle,
            webpageTitle,
            urlP1
        )
        store.upsert(
            HistoryWrite(
                title = afterExtract,
                url = urlP1,
                seriesKey = "bilibili:bv:bv1000000001",
                seriesTitle = webpageTitle,
                episodeLabel = "第一季1",
                relatedUrls = related,
                customTitle = pushed.customTitle,
                playedAt = 2L
            )
        )
        store.updateTitle(urlP1, webpageTitle, seriesTitle = webpageTitle, episodeLabel = "第一季1")

        val switched = PlaybackTitle.decide(
            incomingTitle = null,
            sessionCustomTitle = pushed.customTitle,
            sessionTitle = afterExtract,
            sessionSeriesTitle = webpageTitle,
            continuingSeries = true,
            history = store.findMatch(urlP6),
            url = urlP6
        )
        store.upsert(
            HistoryWrite(
                title = switched.title,
                url = urlP6,
                seriesKey = "bilibili:bv:bv1000000001",
                seriesTitle = webpageTitle,
                episodeLabel = "第一季6",
                relatedUrls = related,
                customTitle = switched.customTitle,
                playedAt = 3L
            )
        )
        store.updateProgress(urlP6, 330_000L, 6_430_000L)

        val items = store.list()
        assertEquals(1, items.size)
        assertEquals(customTitle, items[0].title)
        assertTrue(items[0].customTitle)
        assertEquals("第一季6", items[0].episodeLabel)
        assertEquals(urlP6, items[0].url)
        assertEquals(330_000L, items[0].positionMs)
        assertEquals(6_430_000L, items[0].durationMs)
    }

    @Test
    fun blankTitleUsesExtractedWebpageSeriesTitle() {
        val store = HistoryStore(MemoryHistoryPersistence())
        val url = "https://www.bilibili.com/video/BV1000000001?p=1"
        val webpageTitle = "示例剧集 第一季 Sample Series"
        val pushed = PlaybackTitle.decide("  ", false, "", "", false, null, url)
        store.upsert(
            HistoryWrite(
                title = pushed.title,
                url = url,
                seriesTitle = pushed.title,
                customTitle = pushed.customTitle,
                playedAt = 1L
            )
        )
        val extracted = PlaybackTitle.afterExtraction(false, pushed.title, webpageTitle, webpageTitle, url)
        store.upsert(
            HistoryWrite(
                title = extracted,
                url = url,
                seriesTitle = webpageTitle,
                customTitle = false,
                playedAt = 2L
            )
        )
        val items = store.list()
        assertEquals(1, items.size)
        assertEquals(webpageTitle, items[0].title)
        assertFalse(items[0].customTitle)
    }

    @Test
    fun blankTitleFallsBackToUrlWhenExtractionHasNoTitle() {
        val store = HistoryStore(MemoryHistoryPersistence())
        val url = "https://www.bilibili.com/video/BV1000000001?p=1"
        val pushed = PlaybackTitle.decide(null, false, "", "", false, null, url)
        store.upsert(
            HistoryWrite(
                title = pushed.title,
                url = url,
                seriesTitle = "",
                customTitle = pushed.customTitle,
                playedAt = 1L
            )
        )
        val extracted = PlaybackTitle.afterExtraction(false, pushed.title, "  ", null, url)
        store.upsert(
            HistoryWrite(
                title = extracted,
                url = url,
                seriesTitle = "",
                customTitle = false,
                playedAt = 2L
            )
        )
        val items = store.list()
        assertEquals(1, items.size)
        assertEquals("Bilibili BV1000000001", items[0].title)
        assertFalse(items[0].customTitle)
    }

    @Test
    fun progressSaveAndSecondShowKeepEarlierHistoryEntry() {
        val store = HistoryStore(MemoryHistoryPersistence())
        val firstUrl = "https://video.example.com/player/vod/3-1001-22.html"
        val secondUrl = "https://www.example.com/video/show-2"
        store.upsert(
            HistoryWrite(
                title = "示例剧集甲",
                url = firstUrl,
                seriesKey = "olevod:1001",
                seriesTitle = "示例剧集甲",
                episodeLabel = "第22集",
                relatedUrls = listOf(
                    firstUrl,
                    "https://video.example.com/player/vod/3-1001-23.html"
                ),
                playedAt = 1L
            )
        )
        store.upsert(
            HistoryWrite(
                title = "示例剧集乙",
                url = secondUrl,
                seriesKey = "url:https://www.example.com/video/show-2",
                seriesTitle = "示例剧集乙",
                episodeLabel = "第7集",
                relatedUrls = listOf(secondUrl),
                playedAt = 2L
            )
        )
        store.updateProgress(secondUrl, 2_758_191L, 5_787_298L)
        store.upsert(
            HistoryWrite(
                title = "示例剧集乙",
                url = secondUrl,
                seriesKey = "url:https://www.example.com/video/show-2",
                seriesTitle = "示例剧集乙",
                episodeLabel = "第7集",
                relatedUrls = listOf(secondUrl),
                positionMs = 2_758_191L,
                durationMs = 5_787_298L,
                playedAt = 3L
            )
        )
        val items = store.list()
        assertEquals(2, items.size)
        assertEquals(secondUrl, items[0].url)
        assertEquals(2_758_191L, items[0].positionMs)
        val first = items.first { it.seriesKey == "olevod:1001" }
        assertEquals(firstUrl, first.url)
        assertEquals("示例剧集甲", first.title)
        assertEquals("第22集", first.episodeLabel)
    }

    @Test
    fun laterCustomTitleUpdatesExistingSeriesHistory() {
        val store = HistoryStore(MemoryHistoryPersistence())
        val url = "https://www.bilibili.com/video/BV1000000001?p=1"
        store.upsert(
            HistoryWrite(
                title = "旧自定义标题",
                url = url,
                seriesTitle = "旧自定义标题",
                customTitle = true,
                playedAt = 1L
            )
        )
        store.upsert(
            HistoryWrite(
                title = "新自定义标题",
                url = url,
                seriesTitle = "示例剧集 第一季",
                customTitle = true,
                playedAt = 2L
            )
        )
        val items = store.list()
        assertEquals(1, items.size)
        assertEquals("新自定义标题", items[0].title)
        assertTrue(items[0].customTitle)
    }
}
