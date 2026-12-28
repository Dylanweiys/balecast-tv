package com.balecast.tv.extract

import com.balecast.tv.server.EpisodeItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class GenericCmsSiteExtractorTest {
    @Test
    fun cmsEpisodeAndSourceUrlsShareSeriesKey() {
        val episode6 = "https://stream.example.com/play/243/2-6.html"
        val episode7 = "https://stream.example.com/play/243/2-7.html"
        val source3 = "https://stream.example.com/play/243/3-6.html"
        val key = SeriesKeys.cmsKey(episode6)
        assertEquals("cms:stream.example.com:/play/243", key)
        assertEquals(key, SeriesKeys.cmsKey(episode7))
        assertEquals(key, SeriesKeys.cmsKey(source3))
        assertEquals(key, SeriesKeys.infer(episode6))
        assertNotEquals(SeriesKeys.infer("https://stream.example.com/play/999/1-1.html"), key)
    }

    @Test
    fun seriesMetaUsesPlaylistEpisodeLabel() {
        val playlist = EpisodePlaylist(
            episodes = listOf(
                EpisodeItem("第06集", "https://stream.example.com/play/243/2-6.html", true),
                EpisodeItem("第07集", "https://stream.example.com/play/243/2-7.html", false)
            ),
            currentEpisodeIndex = 0
        )
        val meta = GenericCmsSiteExtractor.seriesMeta(
            "https://stream.example.com/play/243/2-6.html",
            "测试剧集",
            playlist
        )
        assertEquals("cms:stream.example.com:/play/243", meta.seriesKey)
        assertEquals("测试剧集", meta.seriesTitle)
        assertEquals("第06集", meta.episodeLabel)
    }
}
