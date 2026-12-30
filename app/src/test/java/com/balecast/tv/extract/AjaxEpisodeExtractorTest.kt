package com.balecast.tv.extract

import com.balecast.tv.data.EpisodeLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AjaxEpisodeExtractorTest {
    private val pageUrl = "https://spa.example.com/play/show123"

    @Test
    fun extractsDataListEpisodeKeysAndSynthesizesIdQueryUrls() {
        val payload = """
            {
              "data": {
                "list": [
                  {"episodeKey":"ep1","episodeTitle":"第01集"},
                  {"episodeKey":"ep2","episodeTitle":"第02集"},
                  {"episodeKey":"ep3","episodeTitle":"第03集"}
                ]
              }
            }
        """.trimIndent()
        val detail = """{"detailInfo":{"episodeKey":"ep2"}}"""
        val active = AjaxEpisodeExtractor.activeKeyFromDetail(detail)
        assertEquals("ep2", active)
        val playlist = AjaxEpisodeExtractor.extract(payload, pageUrl, "https://spa.example.com/api/episode/list", active)
        assertEquals(3, playlist.episodes.size)
        assertEquals(listOf("第01集", "第02集", "第03集"), playlist.episodes.map { it.title })
        assertEquals("https://spa.example.com/play/show123?id=ep1", playlist.episodes[0].url)
        assertEquals("https://spa.example.com/play/show123?id=ep2", playlist.episodes[1].url)
        assertEquals(1, playlist.currentEpisodeIndex)
        assertTrue(playlist.episodes[1].current)
        assertEquals("第02集", EpisodeLabel.fromPlaylist(playlist))
    }

    @Test
    fun extractsDirectUrlEpisodeListAndReplacesExistingIdParam() {
        val payload = """
            {
              "episodes": [
                {"title":"第01集","url":"/play/show123?id=ep1"},
                {"title":"第02集","playUrl":"https://spa.example.com/play/show123?id=ep2"}
              ]
            }
        """.trimIndent()
        val playlist = AjaxEpisodeExtractor.extract(
            payload,
            "$pageUrl?id=ep2",
            "https://spa.example.com/api/playlist"
        )
        assertEquals(2, playlist.episodes.size)
        assertEquals("https://spa.example.com/play/show123?id=ep1", playlist.episodes[0].url)
        assertEquals("https://spa.example.com/play/show123?id=ep2", playlist.episodes[1].url)
        assertEquals(1, playlist.currentEpisodeIndex)
        assertEquals(
            "https://spa.example.com/play/show123?foo=1&id=ep9",
            AjaxEpisodeExtractor.synthesizeEpisodeUrl("$pageUrl?foo=1&id=ep2", "ep9")
        )
    }

    @Test
    fun rejectsRelatedVideosCommentsAndAdPayloads() {
        val related = """
            {
              "data": {
                "list": [
                  {"id":"a1","title":"相关推荐一","mediaKey":"showA","poster":"https://cdn.example.com/a.jpg","score":8.1},
                  {"id":"b2","title":"相关推荐二","mediaKey":"showB","poster":"https://cdn.example.com/b.jpg","score":7.4}
                ]
              }
            }
        """.trimIndent()
        assertTrue(AjaxEpisodeExtractor.extract(related, pageUrl, "https://spa.example.com/api/related").episodes.isEmpty())

        val comments = """
            {
              "list": [
                {"id":"c1","name":"观众甲","content":"好看","avatar":"https://cdn.example.com/u1.png"},
                {"id":"c2","name":"观众乙","content":"更新了","avatar":"https://cdn.example.com/u2.png"}
              ]
            }
        """.trimIndent()
        assertTrue(AjaxEpisodeExtractor.extract(comments, pageUrl, "https://spa.example.com/api/comment/list").episodes.isEmpty())

        val ads = """
            {"data":{"list":[{"episodeKey":"ad1","episodeTitle":"贴片","url":"https://cdn.example.com/spot.mp4"},{"episodeKey":"ad2","episodeTitle":"贴片2","url":"https://cdn.example.com/spot2.mp4"}]}}
        """.trimIndent()
        assertTrue(
            AjaxEpisodeExtractor.extract(ads, pageUrl, "https://spa.example.com/api/video/getadsdatalist").episodes.isEmpty()
        )
    }

    @Test
    fun rejectsDuplicateIdenticalEpisodeLabels() {
        val payload = """
            {
              "list": [
                {"id":"lang-a","episodeTitle":"01","episodeKey":"ep1-a"},
                {"id":"lang-b","episodeTitle":"01","episodeKey":"ep1-b"}
              ]
            }
        """.trimIndent()
        assertTrue(
            AjaxEpisodeExtractor.extract(payload, pageUrl, "https://spa.example.com/api/episode/list").episodes.isEmpty()
        )
    }

    @Test
    fun keepsLargerEpisodeListWhenLaterAjaxPayloadIsSmaller() {
        val full = buildString {
            append("""{"data":{"list":[""")
            for (i in 1..46) {
                if (i > 1) append(',')
                append("""{"episodeKey":"ep$i","episodeTitle":"${i.toString().padStart(2, '0')}"}""")
            }
            append("]}}")
        }
        val smaller = """
            {"list":[
              {"episodeKey":"ep1-a","episodeTitle":"01"},
              {"episodeKey":"ep1-b","episodeTitle":"01"}
            ]}
        """.trimIndent()
        val first = AjaxEpisodeExtractor.extract(full, pageUrl, "https://spa.example.com/api/episode/list", "ep2")
        assertEquals(46, first.episodes.size)
        val later = AjaxEpisodeExtractor.extract(smaller, pageUrl, "https://spa.example.com/api/episode/current", "ep2")
        val kept = AjaxEpisodeExtractor.preferLarger(first, later)
        assertEquals(46, kept.episodes.size)
        assertEquals("01", kept.episodes.first().title)
        assertEquals("46", kept.episodes.last().title)
    }

    @Test
    fun mergesGroupedSiblingEpisodeArrays() {
        fun group(from: Int, to: Int, title: String): String {
            val items = (from..to).joinToString(",") { index ->
                """{"episodeKey":"ep$index","episodeTitle":"${index.toString().padStart(2, '0')}"}"""
            }
            return """{"title":"$title","list":[$items]}"""
        }
        val payload = """[${group(1, 30, "1-30")},${group(31, 46, "31-46")}]"""
        val playlist = AjaxEpisodeExtractor.extract(payload, pageUrl, "https://spa.example.com/api/episode/groups")
        assertEquals(46, playlist.episodes.size)
        assertEquals("01", playlist.episodes.first().title)
        assertEquals("46", playlist.episodes.last().title)
        assertEquals("https://spa.example.com/play/show123?id=ep31", playlist.episodes[30].url)
    }

    @Test
    fun queryParamEpisodesShareOneSeriesKey() {
        val first = SeriesKeys.infer("$pageUrl?id=ep1")
        val second = SeriesKeys.infer("$pageUrl?id=ep2")
        assertEquals(first, second)
        assertEquals(SeriesKeys.infer(pageUrl), first)
        assertEquals(
            SeriesKeys.infer("https://play.example.com/v/999999#balecast_ep=ep1"),
            SeriesKeys.infer("https://play.example.com/v/999999#balecast_ep=ep2")
        )
    }
}
