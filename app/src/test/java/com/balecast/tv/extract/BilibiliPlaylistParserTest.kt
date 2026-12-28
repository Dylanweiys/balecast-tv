package com.balecast.tv.extract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BilibiliPlaylistParserTest {
    @Test
    fun parsesMultiPartPages() {
        val json = """
            {
              "code": 0,
              "data": {
                "bvid": "BV1000000002",
                "pages": [
                  {"page": 1, "part": "片头"},
                  {"page": 2, "part": "正片"},
                  {"page": 3, "part": "采访"}
                ]
              }
            }
        """.trimIndent()
        val playlist = BilibiliPlaylistParser.fromViewJson(
            json,
            "https://www.bilibili.com/video/BV1000000002?p=2"
        )
        assertEquals(3, playlist.episodes.size)
        assertEquals(1, playlist.currentEpisodeIndex)
        assertEquals("P1 片头", playlist.episodes[0].title)
        assertEquals("P2 正片", playlist.episodes[1].title)
        assertEquals("https://www.bilibili.com/video/BV1000000002?p=2", playlist.episodes[1].url)
        assertTrue(playlist.episodes[1].current)
    }

    @Test
    fun parsesUgcSeasonCollection() {
        val json = """
            {
              "code": 0,
              "data": {
                "bvid": "BV1B22222222",
                "title": "合集标题",
                "pages": [{"page": 1, "part": "正片"}],
                "ugc_season": {
                  "id": 88,
                  "title": "完整合集",
                  "sections": [
                    {
                      "episodes": [
                        {"bvid": "BV1A11111111", "title": "第一集 出发"},
                        {"bvid": "BV1B22222222", "title": "第二集 到达"},
                        {"bvid": "BV1C33333333", "title": "第三集 归途"}
                      ]
                    }
                  ]
                }
              }
            }
        """.trimIndent()
        val playlist = BilibiliPlaylistParser.fromViewJson(
            json,
            "https://www.bilibili.com/video/BV1B22222222"
        )
        assertEquals(3, playlist.episodes.size)
        assertEquals(1, playlist.currentEpisodeIndex)
        assertEquals("第二集 到达", playlist.episodes[1].title)
        assertEquals("https://www.bilibili.com/video/BV1B22222222", playlist.episodes[1].url)
        assertTrue(playlist.episodes[1].current)
        val meta = BilibiliPlaylistParser.seriesMetaFromView(
            json,
            "https://www.bilibili.com/video/BV1B22222222"
        )
        assertEquals("bilibili:ugc_season:88", meta.seriesKey)
        assertEquals("完整合集", meta.seriesTitle)
        assertEquals("第二集 到达", meta.episodeLabel)
    }

    @Test
    fun parsesBangumiEpisodes() {
        val json = """
            {
              "code": 0,
              "result": {
                "episodes": [
                  {"id": 11, "title": "1", "long_title": "开始"},
                  {"id": 12, "title": "2", "long_title": "旅途"},
                  {"id": 13, "title": "3", "long_title": ""}
                ]
              }
            }
        """.trimIndent()
        val playlist = BilibiliPlaylistParser.fromSeasonJson(
            json,
            "https://www.bilibili.com/bangumi/play/ep12"
        )
        assertEquals(3, playlist.episodes.size)
        assertEquals(1, playlist.currentEpisodeIndex)
        assertEquals("1 开始", playlist.episodes[0].title)
        assertEquals("2 旅途", playlist.episodes[1].title)
        assertEquals("3", playlist.episodes[2].title)
        assertEquals("https://www.bilibili.com/bangumi/play/ep12", playlist.episodes[1].url)
        assertTrue(playlist.episodes[1].current)
        val seasonJson = """
            {
              "code": 0,
              "result": {
                "season_id": 33,
                "season_title": "番剧第一季",
                "episodes": [
                  {"id": 11, "title": "1", "long_title": "开始"},
                  {"id": 12, "title": "2", "long_title": "旅途"},
                  {"id": 13, "title": "3", "long_title": ""}
                ]
              }
            }
        """.trimIndent()
        val meta = BilibiliPlaylistParser.seriesMetaFromSeason(
            seasonJson,
            "https://www.bilibili.com/bangumi/play/ep12"
        )
        assertEquals("bilibili:bangumi:33", meta.seriesKey)
        assertEquals("番剧第一季", meta.seriesTitle)
        assertEquals("旅途", meta.episodeLabel)
    }

    @Test
    fun selectsCidForRequestedPageAndParsesPlayurl() {
        val pages = (1..16).joinToString(",") { index ->
            """{"page":$index,"part":"第${index}集","cid":${1000 + index}}"""
        }
        val viewJson = """
            {
              "code": 0,
              "data": {
                "bvid": "BV1000000001",
                "title": "十六集测试",
                "cid": 1001,
                "pages": [$pages]
              }
            }
        """.trimIndent()
        val playlist = BilibiliPlaylistParser.fromViewJson(
            viewJson,
            "https://m.bilibili.com/video/BV1000000001?p=2"
        )
        assertEquals(16, playlist.episodes.size)
        assertEquals(1, playlist.currentEpisodeIndex)
        assertEquals("第2集", playlist.episodes[1].title)
        assertEquals("https://www.bilibili.com/video/BV1000000001?p=2", playlist.episodes[1].url)
        assertEquals(1002L, BilibiliPlaylistParser.cidForPage(viewJson, 2))
        assertEquals("十六集测试", BilibiliPlaylistParser.titleOf(viewJson))
        val meta = BilibiliPlaylistParser.seriesMetaFromView(
            viewJson,
            "https://m.bilibili.com/video/BV1000000001?p=6"
        )
        assertEquals("bilibili:bv:bv1000000001", meta.seriesKey)
        assertEquals("十六集测试", meta.seriesTitle)
        assertEquals("第6集", meta.episodeLabel)

        val playJson = """
            {
              "code": 0,
              "data": {
                "durl": [
                  {
                    "url": "https://cdn-play.example.com/primary.mp4",
                    "backup_url": [
                      "https://cdn-play.example.com/backup1.mp4",
                      "https://cdn-play.example.com/backup2.mp4"
                    ]
                  }
                ]
              }
            }
        """.trimIndent()
        assertEquals(
            listOf(
                "https://cdn-play.example.com/primary.mp4",
                "https://cdn-play.example.com/backup1.mp4",
                "https://cdn-play.example.com/backup2.mp4"
            ),
            BilibiliPlaylistParser.playUrls(playJson)
        )
    }

    @Test
    fun parsesInitialStateFallback() {
        val html = """
            <html><script>window.__INITIAL_STATE__={"videoData":{"bvid":"BV1000000002","pages":[{"page":1,"part":"上"},{"page":2,"part":"下"}]}};</script></html>
        """.trimIndent()
        val playlist = BilibiliPlaylistParser.fromInitialState(
            html,
            "https://m.bilibili.com/video/BV1000000002?p=1"
        )
        assertEquals(2, playlist.episodes.size)
        assertEquals("P2 下", playlist.episodes[1].title)
        assertTrue(playlist.episodes[0].current)
    }
}
