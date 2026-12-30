package com.balecast.tv.extract

import com.balecast.tv.data.EpisodeLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeExtractorTest {
    @Test
    fun extractsOnlyCurrentSourceEpisodes() {
        val html = buildString {
            append("<html><body>")
            for (source in 1..3) {
                append("<div class=\"tab$source\">")
                for (episode in 1..16) {
                    val label = episode.toString().padStart(2, '0')
                    append("<a href='/play/243/$source-$episode.html'>$label</a>")
                }
                append("</div>")
            }
            append("<script>var cms_player = {\"url\":\"https://cdn.example/index.m3u8\",\"next_path\":\"/play/243/2-7.html\"};</script>")
            append("</body></html>")
        }
        val playlist = EpisodeExtractor.extract(html, "https://stream.example.com/play/243/2-6.html")
        assertEquals(16, playlist.episodes.size)
        assertEquals(5, playlist.currentEpisodeIndex)
        assertTrue(playlist.episodes.all { it.url.contains("/play/243/2-") })
        assertFalse(playlist.episodes.any { it.url.contains("/play/243/1-") || it.url.contains("/play/243/3-") })
        assertEquals("https://stream.example.com/play/243/2-1.html", playlist.episodes.first().url)
        assertEquals("https://stream.example.com/play/243/2-16.html", playlist.episodes.last().url)
        assertEquals("06", playlist.episodes[5].title)
        assertTrue(playlist.episodes[5].current)
        assertEquals(1, playlist.episodes.count { it.current })
    }

    @Test
    fun extractsMacCmsSiblingEpisodesForSameSource() {
        val html = buildString {
            append("<html><body>")
            for (sid in 1..2) {
                for (nid in 1..8) {
                    append("<a href=\"/vodplay/12345-$sid-$nid.html\">第${nid}集</a>")
                }
            }
            append("</body></html>")
        }
        val playlist = EpisodeExtractor.extract(html, "https://cms.example.com/vodplay/12345-2-3.html")
        assertEquals(8, playlist.episodes.size)
        assertEquals(2, playlist.currentEpisodeIndex)
        assertTrue(playlist.episodes.all { it.url.contains("/vodplay/12345-2-") })
        assertFalse(playlist.episodes.any { it.url.contains("/vodplay/12345-1-") })
        assertEquals("https://cms.example.com/vodplay/12345-2-3.html", playlist.episodes[2].url)
        assertTrue(playlist.episodes[2].current)
    }

    @Test
    fun fallsBackToNextPathWhenNoEpisodeList() {
        val html = """
            <html><body>
            <a href="/detail/243.html">详情</a>
            <script>var cms_player = {"url":"https://cdn.example/a.m3u8","next_path":"\/play\/243\/2-7.html"};</script>
            </body></html>
        """.trimIndent()
        val playlist = EpisodeExtractor.extract(html, "https://stream.example.com/play/243/2-6.html")
        assertEquals(2, playlist.episodes.size)
        assertEquals(0, playlist.currentEpisodeIndex)
        assertEquals("https://stream.example.com/play/243/2-7.html", playlist.episodes[1].url)
    }

    @Test
    fun doesNotTreatLongVodIdsAsEpisodePlaylistOrLabel() {
        val html = """
            <html><body>
            <a href="/vod/2026929129">2026929129</a>
            <a href="/vod/2026929130">2026929130</a>
            </body></html>
        """.trimIndent()
        val playlist = EpisodeExtractor.extract(html, "https://example.com/vod/2026929129")
        assertEquals(0, playlist.episodes.size)
        val meta = GenericCmsSiteExtractor.seriesMeta(
            "https://example.com/vod/2026929129",
            "示例影片",
            playlist
        )
        assertEquals("", meta.episodeLabel)
        assertEquals("", EpisodeLabel.fromPlaylist(playlist))
    }
}
