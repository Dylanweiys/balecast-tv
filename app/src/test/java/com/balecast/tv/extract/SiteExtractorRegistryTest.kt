package com.balecast.tv.extract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteExtractorRegistryTest {
    @Test
    fun registersDirectBilibiliThenGenericCms() {
        val registry = SiteExtractorRegistry.default()
        assertEquals(listOf("direct", "bilibili", "olevod", "generic-cms"), registry.ids())
        assertEquals("direct", registry.extractorFor("https://cdn.example.com/a.mp4")?.id)
        assertEquals("bilibili", registry.extractorFor("https://m.bilibili.com/video/BV1000000001")?.id)
        assertEquals("bilibili", registry.extractorFor("https://b23.tv/abcdef")?.id)
        assertEquals("generic-cms", registry.extractorFor("https://stream.example.com/play/243/2-6.html")?.id)
    }

    @Test
    fun bilibiliExtractorSelectsPageTwoCidAndSixteenEpisodes() {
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
        val playJson = """
            {
              "code": 0,
              "data": {
                "durl": [
                  {
                    "url": "https://cdn-play.example.com/primary.mp4",
                    "backup_url": ["https://cdn-play.example.com/backup1.mp4"]
                  }
                ]
              }
            }
        """.trimIndent()
        val pagesMap = mapOf(
            "https://api.bilibili.com/x/web-interface/view?bvid=BV1000000001" to viewJson,
            "https://api.bilibili.com/x/player/playurl?bvid=BV1000000001&cid=1002&qn=80&fnval=1&platform=html5&high_quality=1" to playJson
        )
        val resolver = PageResolver(
            fetcher = RegistryPageLoader(pagesMap),
            prober = StreamProber { url, referer ->
                assertTrue(referer.contains("bilibili.com"))
                ProbeResult(true, QualityInfo.fromHints(1080, 2_000_000), body = url)
            }
        )
        val result = resolver.resolve("https://m.bilibili.com/video/BV1000000001?p=2")
        assertTrue(result is ResolveResult.Found)
        val found = result as ResolveResult.Found
        assertEquals("https://cdn-play.example.com/primary.mp4", found.streamUrl)
        assertEquals("十六集测试", found.title)
        assertEquals("https://www.bilibili.com/video/BV1000000001?p=2", found.pageUrl)
        assertEquals(16, found.playlist.episodes.size)
        assertEquals(1, found.playlist.currentEpisodeIndex)
        assertEquals("https://www.bilibili.com/", found.referer)
        assertTrue(found.userAgent.contains("Windows NT"))
        assertFalse(found.streamUrl.contains("m.bilibili.com"))
        assertEquals("bilibili:bv:bv1000000001", found.seriesKey)
        assertEquals("十六集测试", found.seriesTitle)
        assertEquals("第2集", found.episodeLabel)
    }

    @Test
    fun fallsBackToBackupWhenPrimaryProbeFails() {
        val viewJson = """
            {
              "code": 0,
              "data": {
                "bvid": "BV1000000001",
                "title": "备用线路",
                "cid": 42,
                "pages": [{"page":1,"part":"正片","cid":42}]
              }
            }
        """.trimIndent()
        val playJson = """
            {
              "code": 0,
              "data": {
                "durl": [
                  {
                    "url": "https://cdn-play.example.com/primary.mp4",
                    "backup_url": ["https://cdn-play.example.com/backup1.mp4"]
                  }
                ]
              }
            }
        """.trimIndent()
        val resolver = PageResolver(
            fetcher = RegistryPageLoader(
                mapOf(
                    "https://api.bilibili.com/x/web-interface/view?bvid=BV1000000001" to viewJson,
                    "https://api.bilibili.com/x/player/playurl?bvid=BV1000000001&cid=42&qn=80&fnval=1&platform=html5&high_quality=1" to playJson
                )
            ),
            prober = StreamProber { url, _ ->
                if (url.contains("primary")) ProbeResult(false, detail = "HTTP 403")
                else ProbeResult(true, QualityInfo.fromHints(720, 1_000_000))
            }
        )
        val found = resolver.resolve("https://www.bilibili.com/video/BV1000000001") as ResolveResult.Found
        assertEquals("https://cdn-play.example.com/backup1.mp4", found.streamUrl)
    }
}

private class RegistryPageLoader(
    private val pages: Map<String, String>
) : PageLoader {
    override fun fetch(url: String): FetchResult {
        val body = pages[url] ?: return FetchResult.HttpError(404, "HTTP 404")
        return FetchResult.Ok(url, body, 200)
    }
}
