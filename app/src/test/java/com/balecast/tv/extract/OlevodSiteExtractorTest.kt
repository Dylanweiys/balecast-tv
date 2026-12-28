package com.balecast.tv.extract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OlevodSiteExtractorTest {
    @Test
    fun parsesPlayerAndDetailUrls() {
        val player = OlevodUrls.parsePath("www.example.com", "/player/vod/3-1001-22.html")
        assertNotNull(player)
        assertEquals("3", player!!.typeId)
        assertEquals("1001", player.vodId)
        assertEquals(22, player.episodeIndex)

        val detail = OlevodUrls.parsePath("m.example.com", "/detail/3-1001.html")
        assertEquals("1001", detail!!.vodId)
        assertEquals(null, detail.episodeIndex)

        val dashed = OlevodUrls.parsePath("www.example.com", "/details-3-1001.html")
        assertEquals("3", dashed!!.typeId)
        assertFalse(OlevodUrls.isOlevod("https://video.example.com/player/vod/3-1001-22.html"))
        assertEquals("https://www.example.com/player/vod/3-1001-22.html", OlevodUrls.episodeUrl("www.example.com", "3", "1001", 22))
        assertEquals("olevod:1001", OlevodUrls.seriesKey("1001"))
    }

    @Test
    fun vvSignatureIsDeterministicAndThirtyTwoHexChars() {
        val first = OlevodSigner.vv(1_700_000_000L)
        val second = OlevodSigner.vv(1_700_000_000L)
        assertEquals(first, second)
        assertEquals(32, first.length)
        assertTrue(first.matches(Regex("^[0-9a-f]{32}$")))
        assertTrue(OlevodSigner.vv(1_700_000_001L) != first)
    }

    @Test
    fun parsesDetailJsonAndSelectsRequestedEpisode() {
        val json = """
            {
              "code": 0,
              "data": {
                "id": 1001,
                "name": "示例剧集",
                "urls": [
                  {
                    "index": 1,
                    "title": "第 1 集",
                    "url": "https://cdn.example.com/ep1/master.m3u8",
                    "vip_urls": [
                      {"title": "第 1 集", "url": "https://cdn.example.com/ep1-1080/master.m3u8", "vip": true}
                    ]
                  },
                  {
                    "index": 22,
                    "title": "第 22 集",
                    "url": "https://cdn.example.com/ep22/master.m3u8",
                    "vip_urls": [
                      {"title": "第 22 集", "url": "https://cdn.example.com/ep22-1080/master.m3u8", "vip": true}
                    ]
                  }
                ]
              }
            }
        """.trimIndent()
        val detail = OlevodDetailParser.parse(json)
        assertNotNull(detail)
        assertEquals("示例剧集", detail!!.title)
        assertEquals(2, detail.episodes.size)
        val target = OlevodUrls.parsePath("www.example.com", "/player/vod/3-1001-22.html")!!
        val playlist = OlevodDetailParser.playlist(detail, target)
        assertEquals(1, playlist.currentEpisodeIndex)
        assertEquals("第 22 集", playlist.episodes[1].title)
        assertTrue(playlist.episodes[1].url.contains("/player/vod/3-1001-22.html"))
        assertEquals(2, detail.episodes[1].streams.size)
    }

    @Test
    fun extractorReturnsBestProbedStreamFromFixture() {
        val json = """
            {
              "code": 0,
              "data": {
                "id": 1001,
                "name": "示例剧集",
                "urls": [
                  {
                    "index": 22,
                    "title": "第 22 集",
                    "url": "https://cdn.example.com/ep22-720/master.m3u8",
                    "vip_urls": [
                      {"title": "第 22 集", "url": "https://cdn.example.com/ep22-1080/master.m3u8", "vip": true}
                    ]
                  }
                ]
              }
            }
        """.trimIndent()
        val extractor = OlevodSiteExtractor(clockSeconds = { 1_700_000_000L }, apiBase = "https://api.example.com")
        val result = extractor.extract(
            ExtractionRequest(
                url = "https://www.example.com/player/vod/3-1001-22.html",
                fetcher = object : PageLoader {
                    override fun fetch(url: String): FetchResult {
                        assertTrue(url.startsWith("https://api.example.com/v1/pub/vod/detail/1001/true?_vv="))
                        return FetchResult.Ok(url, json, 200)
                    }
                },
                prober = StreamProber { streamUrl, _ ->
                    if (streamUrl.contains("1080")) {
                        ProbeResult(true, QualityInfo(1920, 1080, 4_000_000, "1080p", true))
                    } else {
                        ProbeResult(true, QualityInfo(1280, 720, 2_000_000, "720p", true))
                    }
                }
            )
        )
        assertTrue(result is ExtractionResult.Playable)
        val playable = result as ExtractionResult.Playable
        assertEquals("https://cdn.example.com/ep22-1080/master.m3u8", playable.streamUrl)
        assertEquals("示例剧集", playable.seriesTitle)
        assertEquals("olevod:1001", playable.seriesKey)
        assertEquals("第 22 集", playable.episodeLabel)
        assertEquals(1, playable.playlist.episodes.size)
        assertEquals(0, playable.playlist.currentEpisodeIndex)
        assertEquals(2, playable.sources.size)
        assertTrue(playable.sources.any { it.current && it.quality == "1080p" })
    }
}
