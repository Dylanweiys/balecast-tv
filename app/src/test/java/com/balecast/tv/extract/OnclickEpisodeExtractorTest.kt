package com.balecast.tv.extract

import com.balecast.tv.data.EpisodeLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnclickEpisodeExtractorTest {
    private val pageUrl = "https://play.example.com/v/999999"
    private val html = """
        <html><head><title>示例综艺</title></head><body>
        <ul class="episode-list" id="myeps">
          <li onclick="gotof('ep1', '第01集');sss_ui(this)"><p> 第01集 </p></li>
          <li onclick="gotof('ep2', '第02集');sss_ui(this)"><p> 第02集 </p></li>
          <li onclick="gotof('ep22', '第22集');sss_ui(this)"><p> 第22集 </p></li>
        </ul>
        <script>
          function gotof(slug, show_name) {
            var xhr = new XMLHttpRequest();
            xhr.open('GET', '/dplay/999999/' + slug);
          }
          function sss_ui(el) {}
          gotof('ep22', '第22集');
        </script>
        </body></html>
    """.trimIndent()

    @Test
    fun extractsOnclickEpisodesWithRealLabelsAndDefaultCall() {
        val plan = OnclickEpisodeExtractor.resolve(html, pageUrl, pageUrl)
        assertNotNull(plan)
        assertEquals(3, plan!!.playlist.episodes.size)
        assertEquals(listOf("第01集", "第02集", "第22集"), plan.playlist.episodes.map { it.title })
        assertEquals("ep22", plan.slug)
        assertEquals("第22集", plan.playlist.episodes.first { it.current }.title)
        assertEquals("https://play.example.com/dplay/999999/ep22", plan.apiUrl)
        assertEquals("https://play.example.com/v/999999#balecast_ep=ep22", plan.pageUrl)
        assertEquals("第22集", EpisodeLabel.fromPlaylist(plan.playlist))
        assertEquals(
            SeriesKeys.infer(pageUrl),
            SeriesKeys.infer("https://play.example.com/v/999999#balecast_ep=ep2")
        )
    }

    @Test
    fun hashSwitchResolvesSelectedEpisodeApiUrl() {
        val switched = "$pageUrl#balecast_ep=ep2"
        val plan = OnclickEpisodeExtractor.resolve(html, pageUrl, switched)
        assertNotNull(plan)
        assertEquals("ep2", plan!!.slug)
        assertEquals("第02集", plan.playlist.episodes.first { it.current }.title)
        assertEquals("https://play.example.com/dplay/999999/ep2", plan.apiUrl)
        assertEquals("$pageUrl#balecast_ep=ep2", plan.pageUrl)
        assertTrue(EpisodePlaylist.sameUrl(plan.playlist.episodes[1].url, switched))
        assertFalse(EpisodePlaylist.sameUrl(plan.playlist.episodes[0].url, switched))
    }

    @Test
    fun jsonMultiLineProbeSkipsDeadFirstLineAndSelects1080p() {
        val pages = mapOf(
            pageUrl to html,
            "https://play.example.com/dplay/999999/ep22" to """
                {"playcfgs":[
                  {"url":"https://cdn.example.com/line1/index.m3u8"},
                  {"url":"https://cdn.example.com/line2/index.m3u8"},
                  {"url":"https://cdn.example.com/line3/index.m3u8"}
                ]}
            """.trimIndent()
        )
        val probes = mapOf(
            "https://cdn.example.com/line1/index.m3u8" to ProbeResult(false, detail = "HTTP 404"),
            "https://cdn.example.com/line2/index.m3u8" to StreamProbe.evaluate(
                200,
                "application/vnd.apple.mpegurl",
                """
                    #EXTM3U
                    #EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1920x1080
                    1080/index.m3u8
                """.trimIndent(),
                "https://cdn.example.com/line2/index.m3u8"
            ),
            "https://cdn.example.com/line3/index.m3u8" to StreamProbe.evaluate(
                200,
                "application/vnd.apple.mpegurl",
                """
                    #EXTM3U
                    #EXT-X-STREAM-INF:BANDWIDTH=1000000,RESOLUTION=1280x720
                    720/index.m3u8
                """.trimIndent(),
                "https://cdn.example.com/line3/index.m3u8"
            )
        )
        val resolver = PageResolver(
            fetcher = MapPageLoader(pages),
            prober = StreamProber { url, _ -> probes[url] ?: ProbeResult(false, detail = "missing") }
        )
        val result = resolver.resolve(pageUrl)
        assertTrue(result is ResolveResult.Found)
        val found = result as ResolveResult.Found
        assertEquals("https://cdn.example.com/line2/index.m3u8", found.streamUrl)
        assertEquals("1080p", found.quality)
        assertEquals("第22集", found.episodeLabel)
        assertEquals(3, found.playlist.episodes.size)
        assertEquals("https://play.example.com/v/999999#balecast_ep=ep22", found.pageUrl)
        assertEquals(2, found.sources.count { it.playable })
        assertFalse(found.sources.any { it.streamUrl.contains("/line1/") && it.playable })
        assertTrue(found.sources.any { it.current && it.streamUrl.contains("/line2/") })
    }

    @Test
    fun exactGotofPatternExtractsTwentyTwoEpisodesAndDefaultEp22() {
        val page = "https://play.example.com/v/2026929129"
        val html = buildString {
            append("<html><head><title>示例综艺</title></head><body>")
            append("""<ul class="episode-list" id="myeps">""")
            for (i in 1..22) {
                val slug = "ep$i"
                val label = "第${i.toString().padStart(2, '0')}集"
                append("""<li onclick="gotof('$slug', '$label');sss_ui(this)"><p> $label </p></li>""")
            }
            append("</ul>")
            append(
                """
                <script>
                  function gotof(slug, show_name) {
                    var xhr = new XMLHttpRequest();
                    xhr.open('GET', '/dplay/2026929129/'+slug);
                    xhr.send();
                  }
                  gotof('ep22','第22集');
                </script>
                """.trimIndent()
            )
            append("</body></html>")
        }
        val plan = OnclickEpisodeExtractor.resolve(html, page, page)
        assertNotNull(plan)
        assertEquals(22, plan!!.playlist.episodes.size)
        assertEquals(21, plan.playlist.currentEpisodeIndex)
        assertEquals("第22集", plan.playlist.episodes[21].title)
        assertEquals("https://play.example.com/dplay/2026929129/ep22", plan.apiUrl)
        assertEquals("第22集", EpisodeLabel.fromPlaylist(plan.playlist))

        val pages = mutableMapOf(page to html)
        pages["https://play.example.com/dplay/2026929129/ep22"] = """
            {"playcfgs":[
              {"url":"https://cdn.example.com/line1/index.m3u8"},
              {"url":"https://cdn.example.com/line2/index.m3u8"}
            ]}
        """.trimIndent()
        val probes = mapOf(
            "https://cdn.example.com/line1/index.m3u8" to ProbeResult(false, detail = "HTTP 404"),
            "https://cdn.example.com/line2/index.m3u8" to StreamProbe.evaluate(
                200,
                "application/vnd.apple.mpegurl",
                """
                    #EXTM3U
                    #EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1920x1080
                    1080/index.m3u8
                """.trimIndent(),
                "https://cdn.example.com/line2/index.m3u8"
            )
        )
        val found = PageResolver(
            fetcher = MapPageLoader(pages),
            prober = StreamProber { url, _ -> probes[url] ?: ProbeResult(false, detail = "missing") }
        ).resolve(page) as ResolveResult.Found
        assertEquals(22, found.playlist.episodes.size)
        assertEquals(21, found.playlist.currentEpisodeIndex)
        assertEquals("第22集", found.episodeLabel)
        assertEquals("https://cdn.example.com/line2/index.m3u8", found.streamUrl)

        val history = com.balecast.tv.data.HistoryStore(com.balecast.tv.data.MemoryHistoryPersistence())
        history.upsert(
            com.balecast.tv.data.HistoryWrite(
                title = found.seriesTitle.ifBlank { found.title.orEmpty() },
                url = found.pageUrl,
                seriesKey = found.seriesKey,
                seriesTitle = found.seriesTitle,
                episodeLabel = found.episodeLabel,
                relatedUrls = found.playlist.episodes.map { it.url }
            )
        )
        assertEquals("第22集", history.list().single().episodeLabel)
    }

    private class MapPageLoader(
        private val pages: Map<String, String>
    ) : PageLoader {
        override fun fetch(url: String): FetchResult {
            val key = OnclickEpisodeExtractor.fetchUrl(url)
            val body = pages[key] ?: pages[url] ?: return FetchResult.HttpError(404, "HTTP 404")
            return FetchResult.Ok(key, body, 200)
        }
    }
}
