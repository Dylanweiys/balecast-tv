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

    @Test
    fun extractsThisHandlerEpisodesFromAttributesAndDelegatedAjax() {
        val page = "https://drama.example.com/show/20093523.html"
        val html = thisPatternHtml()
        val plan = OnclickEpisodeExtractor.resolve(html, page, page)
        assertNotNull(plan)
        assertEquals(46, plan!!.playlist.episodes.size)
        assertEquals("第01集", plan.playlist.episodes.first().title)
        assertEquals("第46集", plan.playlist.episodes.last().title)
        assertEquals(0, plan.playlist.currentEpisodeIndex)
        assertEquals("ep1", plan.slug)
        assertEquals("https://drama.example.com/_gp/20093523/ep1", plan.apiUrl)
        assertEquals("https://drama.example.com/show/20093523.html#balecast_ep=ep1", plan.pageUrl)
        assertFalse(plan.playlist.episodes.any { it.title == it.url.substringAfterLast('=') })
    }

    @Test
    fun readsEpisodeAttributeWhenItAppearsBeforeOnclick() {
        val page = "https://drama.example.com/show/20093523.html"
        val html = """
            <html><body>
            <ul>
              <li data-ep="ep1" onclick="selectEp(this)">第01集</li>
              <li data-ep="ep2" onclick="selectEp(this)">第02集</li>
              <li data-ep="ep3" onclick="selectEp(this)">第03集</li>
            </ul>
            <script>
              function loadEpisode(slug) {
                axios.get('/_gp/20093523/' + slug);
              }
              function selectEp(node) {
                var slug = node.getAttribute('data-ep');
                loadEpisode(slug);
              }
            </script>
            </body></html>
        """.trimIndent()
        val plan = OnclickEpisodeExtractor.resolve(html, page, page)
        assertNotNull(plan)
        assertEquals(listOf("第01集", "第02集", "第03集"), plan!!.playlist.episodes.map { it.title })
        assertEquals("ep1", plan.slug)
        assertEquals("https://drama.example.com/_gp/20093523/ep1", plan.apiUrl)

        val switched = OnclickEpisodeExtractor.resolve(html, page, "$page#balecast_ep=ep2")
        assertNotNull(switched)
        assertEquals("ep2", switched!!.slug)
        assertEquals(1, switched.playlist.currentEpisodeIndex)
        assertEquals("https://drama.example.com/_gp/20093523/ep2", switched.apiUrl)
    }

    @Test
    fun descendingThisHandlerListNormalizesToAscendingAndHonorsHashSwitch() {
        val page = "https://drama.example.com/show/20093523.html"
        val html = thisPatternHtml()
        val plan = OnclickEpisodeExtractor.resolve(html, page, page)
        assertNotNull(plan)
        assertEquals((1..46).map { "第${it.toString().padStart(2, '0')}集" }, plan!!.playlist.episodes.map { it.title })
        assertEquals(0, plan.playlist.currentEpisodeIndex)
        assertEquals("ep1", plan.slug)

        val switched = "$page#balecast_ep=ep2"
        val selected = OnclickEpisodeExtractor.resolve(html, page, switched)
        assertNotNull(selected)
        assertEquals("ep2", selected!!.slug)
        assertEquals(1, selected.playlist.currentEpisodeIndex)
        assertEquals("第02集", selected.playlist.episodes[1].title)
        assertEquals("https://drama.example.com/_gp/20093523/ep2", selected.apiUrl)
        assertEquals(switched, selected.pageUrl)
    }

    @Test
    fun extractsPlaylistWhenDelegatedApiPrefixLivesInExternalScript() {
        val page = "https://drama.example.com/show/20093523.html"
        val html = thisPatternHtml(includeScript = false)
        val playlist = OnclickEpisodeExtractor.extract(html, page, page)
        assertEquals(46, playlist.episodes.size)
        assertEquals(0, playlist.currentEpisodeIndex)
        assertEquals("第01集", playlist.episodes.first().title)
        assertEquals("https://drama.example.com/show/20093523.html#balecast_ep=ep1", playlist.episodes.first().url)
        assertEquals(null, OnclickEpisodeExtractor.resolve(html, page, page))

        val switched = OnclickEpisodeExtractor.extract(html, page, "$page#balecast_ep=ep2")
        assertEquals(1, switched.currentEpisodeIndex)
        assertEquals("第02集", switched.episodes.first { it.current }.title)
    }

    @Test
    fun chainedReplaceTemplateResolvesExactEpisodeApiUrls() {
        val page = "https://drama.example.com/show/20093523.html"
        val html = thisPatternHtml(replaceTemplate = true)
        val ep1 = OnclickEpisodeExtractor.resolve(html, page, "$page#balecast_ep=ep1")
        assertNotNull(ep1)
        assertEquals("ep1", ep1!!.slug)
        assertEquals("https://drama.example.com/_gp/20093523/ep1", ep1.apiUrl)

        val ep2 = OnclickEpisodeExtractor.resolve(html, page, "$page#balecast_ep=ep2")
        assertNotNull(ep2)
        assertEquals("ep2", ep2!!.slug)
        assertEquals("https://drama.example.com/_gp/20093523/ep2", ep2.apiUrl)

        val ep46 = OnclickEpisodeExtractor.resolve(html, page, "$page#balecast_ep=ep46")
        assertNotNull(ep46)
        assertEquals("ep46", ep46!!.slug)
        assertEquals("https://drama.example.com/_gp/20093523/ep46", ep46.apiUrl)
        assertEquals(45, ep46.playlist.currentEpisodeIndex)
    }

    @Test
    fun literalOnclickSlugPatternStillExtractsLoadEpisodes() {
        val page = "https://drama.example.com/show/20093523.html"
        val html = """
            <html><body>
            <ul>
              <li onclick="loadEp('ep1')">第01集</li>
              <li onclick="loadEp('ep2')">第02集</li>
              <li onclick="loadEp('ep3')">第03集</li>
            </ul>
            <script>
              function loadEp(slug) {
                fetch('/_gp/20093523/' + slug);
              }
              loadEp('ep3');
            </script>
            </body></html>
        """.trimIndent()
        val plan = OnclickEpisodeExtractor.resolve(html, page, page)
        assertNotNull(plan)
        assertEquals(listOf("第01集", "第02集", "第03集"), plan!!.playlist.episodes.map { it.title })
        assertEquals("ep3", plan.slug)
        assertEquals(2, plan.playlist.currentEpisodeIndex)
        assertEquals("https://drama.example.com/_gp/20093523/ep3", plan.apiUrl)

        val switched = OnclickEpisodeExtractor.resolve(html, page, "$page#balecast_ep=ep1")
        assertEquals("ep1", switched!!.slug)
        assertEquals("https://drama.example.com/_gp/20093523/ep1", switched.apiUrl)
    }

    private fun thisPatternHtml(
        count: Int = 46,
        includeScript: Boolean = true,
        replaceTemplate: Boolean = false
    ): String {
        return buildString {
            append("<html><head><title>示例剧集</title></head><body><ul class=\"episode-list\">")
            for (i in count downTo 1) {
                val slug = "ep$i"
                val label = "第${i.toString().padStart(2, '0')}集"
                append("""<li class="play-btn" onclick="on_play_btn(this)" ep_slug="$slug"><a href="javascript:;">$label</a></li>""")
            }
            append("</ul>")
            if (includeScript) {
                val helperBody = if (replaceTemplate) {
                    """
                      function on_ep(ep_slug) {
                        var url = '/_gp/{0}/{1}'.replace('{0}', '20093523').replace('{1}', ep_slug);
                        $.get(url, function(data) {});
                      }
                    """.trimIndent()
                } else {
                    """
                      function on_ep(slug) {
                        $.get('/_gp/20093523/' + slug, function(res) {});
                      }
                    """.trimIndent()
                }
                append(
                    """
                    <script>
                      $helperBody
                      function on_play_btn(node) {
                        on_ep(node.getAttribute('ep_slug'));
                      }
                    </script>
                    """.trimIndent()
                )
            } else {
                append("""<script src="/static/player.js"></script>""")
            }
            append("</body></html>")
        }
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
