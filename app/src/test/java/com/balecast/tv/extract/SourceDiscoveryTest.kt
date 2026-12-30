package com.balecast.tv.extract

import com.balecast.tv.server.SourceItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceRankerTest {
    @Test
    fun ranksPlayable1080Above4k720480AndUnplayable1080() {
        val playable1080 = source("闪云", 1080, 2_000_000, true)
        val playable4k = source("4K线", 2160, 8_000_000, true)
        val playable720 = source("无尽", 720, 1_000_000, true)
        val playable480 = source("低清", 480, 600_000, true)
        val unplayable1080 = source("看云", 1080, 2_000_000, false)
        val ranked = SourceRanker.ranked(
            listOf(unplayable1080, playable480, playable720, playable4k, playable1080)
        )
        assertEquals(
            listOf("闪云", "4K线", "无尽", "低清", "看云"),
            ranked.map { it.name }
        )
        assertEquals("闪云", SourceRanker.selectBest(ranked)?.name)
        assertTrue(SourceRanker.compare(playable1080, playable4k) > 0)
        assertTrue(SourceRanker.compare(playable4k, playable720) > 0)
        assertTrue(SourceRanker.compare(playable720, playable480) > 0)
        assertTrue(SourceRanker.compare(playable480, unplayable1080) > 0)
    }

    @Test
    fun prefersOriginalSourceWhen1080AndBandwidthTie() {
        val original = source("无尽", 1080, 2_000_000, true, original = true)
        val other = source("闪云", 1080, 2_000_000, true, original = false)
        assertEquals("无尽", SourceRanker.selectBest(listOf(other, original))?.name)
    }

    private fun source(
        name: String,
        height: Int,
        bandwidth: Int,
        playable: Boolean,
        original: Boolean = false
    ): SourceItem {
        return SourceItem(
            name = name,
            url = "https://example.com/$name",
            quality = if (playable) QualityInfo.labelOf(height) else "不可用",
            playable = playable,
            height = height,
            bandwidth = bandwidth,
            original = original
        )
    }
}

class QualityParserTest {
    @Test
    fun upgradesLazy720ManifestWhenPathReveals1080() {
        val playlist = """
            #EXTM3U
            #EXT-X-STREAM-INF:PROGRAM-ID=1,BANDWIDTH=2000000,RESOLUTION=1280x720
            2000k_1080/hls/index.m3u8
        """.trimIndent()
        val quality = QualityParser.parse(playlist, "https://cdn-b.example.com/index.m3u8")
        assertEquals(1080, quality.height)
        assertEquals("1080p", quality.label)
        assertEquals(2_000_000, quality.bandwidth)
    }

    @Test
    fun reads720FromManifestAndPath() {
        val playlist = """
            #EXTM3U
            #EXT-X-STREAM-INF:PROGRAM-ID=1,BANDWIDTH=1000000,RESOLUTION=1280x720
            1000k_720/hls/index.m3u8
        """.trimIndent()
        val quality = QualityParser.parse(playlist, "https://cdn-a.example.com/index.m3u8")
        assertEquals(720, quality.height)
        assertEquals("720p", quality.label)
    }
}

class QualityTierTest {
    @Test
    fun classifiesRealPixelDimensionsIncludingWidescreen() {
        assertEquals(QualityTier.P1080, QualityTier.of(1920, 816))
        assertEquals("1080p", QualityInfo.labelOf(1920, 816))
        assertEquals(QualityTier.BELOW_720, QualityTier.of(1080, 606))
        assertEquals("606p", QualityInfo.labelOf(1080, 606))
        assertEquals(QualityTier.P720, QualityTier.of(1280, 720))
        assertEquals("720p", QualityInfo.labelOf(1280, 720))
        assertEquals(QualityTier.ABOVE_1080, QualityTier.of(3840, 2160))
        assertEquals("4K", QualityInfo.labelOf(3840, 2160))
    }
}

class PlayableSourceFilterTest {
    @Test
    fun keepsAllPlayableSourcesAndLabelsRealResolution() {
        val sources = listOf(
            source("闪云", 1920, 1080, true),
            source("极速", 1920, 816, true),
            source("无尽", 1280, 720, true),
            source("看云", 1080, 606, true),
            source("失效", 1920, 1080, false)
        )
        val visible = SourceRanker.playableVisible(sources)
        assertEquals(listOf("闪云", "极速", "无尽", "看云"), visible.map { it.name })
        assertTrue(visible.all { it.playable })
        assertEquals(listOf("1080p", "1080p", "720p", "606p"), visible.map { it.quality })
        assertEquals("闪云", SourceRanker.selectBest(sources)?.name)
    }

    @Test
    fun hidesSwitcherWhenOnlyOnePlayableSource() {
        val sources = listOf(
            source("闪云", 1920, 1080, true),
            source("看云", 1920, 1080, false),
            source("备用", 1280, 720, false)
        )
        val visible = SourceRanker.playableVisible(sources)
        assertEquals(1, visible.size)
        assertEquals("闪云", visible.single().name)
        assertEquals("1080p", visible.single().quality)
    }

    private fun source(name: String, width: Int, height: Int, playable: Boolean): SourceItem {
        return SourceItem(
            name = name,
            url = "https://example.com/$name",
            quality = if (playable) "claimed" else "不可用",
            playable = playable,
            width = width,
            height = height,
            measured = playable
        )
    }
}

class StreamProbeEvalTest {
    @Test
    fun rejectsHttp403AndHtmlErrorPages() {
        assertFalse(StreamProbe.evaluate(403, "text/plain", "Forbidden", "https://cdn.example/a.m3u8").playable)
        assertFalse(
            StreamProbe.evaluate(
                200,
                "text/html",
                "<html><body>error</body></html>",
                "https://cdn.example/a.m3u8"
            ).playable
        )
    }

    @Test
    fun acceptsValidHlsPlaylist() {
        val body = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=1000000,RESOLUTION=1280x720
            1000k_720/hls/index.m3u8
        """.trimIndent()
        val result = StreamProbe.evaluate(200, "application/vnd.apple.mpegurl", body, "https://cdn.example/index.m3u8")
        assertTrue(result.playable)
        assertEquals(720, result.quality.height)
    }

    @Test
    fun rejectsTinyProgressiveMp4ButKeepsPlaylistsAndLargeFiles() {
        val tinyRange = StreamProbe.totalBytesOf(
            contentRange = "bytes 0-2047/4096",
            contentLength = 2048L,
            code = 206
        )
        assertEquals(4096L, tinyRange)
        assertFalse(
            StreamProbe.evaluate(
                206,
                "video/mp4",
                "ftypisom",
                "https://cdn.example.com/video/discovered.mp4",
                totalBytes = tinyRange
            ).playable
        )
        val tinyLength = StreamProbe.totalBytesOf(
            contentRange = null,
            contentLength = 512_000L,
            code = 200
        )
        assertEquals(512_000L, tinyLength)
        assertFalse(
            StreamProbe.evaluate(
                200,
                "video/mp4",
                "ftypisom",
                "https://cdn.example.com/video/discovered.mp4",
                totalBytes = tinyLength
            ).playable
        )
        assertTrue(
            StreamProbe.evaluate(
                206,
                "video/mp4",
                "ftypisom",
                "https://cdn.example.com/video/movie-1080p.mp4",
                totalBytes = StreamProbe.MIN_FEATURE_BYTES
            ).playable
        )
        val smallPlaylist = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=1280x720
            index.m3u8
        """.trimIndent()
        assertTrue(
            StreamProbe.evaluate(
                200,
                "application/vnd.apple.mpegurl",
                smallPlaylist,
                "https://cdn.example.com/hls/index.m3u8",
                totalBytes = 1200L
            ).playable
        )
        assertTrue(
            StreamProbe.evaluate(
                200,
                "application/dash+xml",
                "<MPD></MPD>",
                "https://cdn.example.com/dash/manifest.mpd",
                totalBytes = 800L
            ).playable
        )
        assertTrue(
            StreamProbe.evaluate(
                200,
                "video/mp4",
                "ftypisom",
                "https://cdn.example.com/video/user-pasted.mp4",
                totalBytes = 4096L,
                rejectTinyProgressive = false
            ).playable
        )
    }
}

class SourceExtractorTest {
    @Test
    fun discoversSiblingSourcesAndTabLabels() {
        val html = cmsPlayerHtml()
        val sources = SourceExtractor.discover(html, "https://stream.example.com/play/243/2-6.html")
        assertEquals(3, sources.size)
        assertEquals(listOf("看云", "无尽", "闪云"), sources.map { it.name })
        assertEquals("https://stream.example.com/play/243/1-6.html", sources[0].url)
        assertEquals("https://stream.example.com/play/243/2-6.html", sources[1].url)
        assertEquals("https://stream.example.com/play/243/3-6.html", sources[2].url)
        assertTrue(sources[1].original)
        assertFalse(sources[0].original)
    }

    @Test
    fun discoversMacCmsSiblingSourcesForSameEpisode() {
        val html = buildString {
            append("<html><body>")
            append("<a href=\"#playlist1\">线路一</a><a href=\"#playlist2\">线路二</a>")
            for (sid in 1..2) {
                for (nid in 1..8) {
                    append("<a href=\"/vodplay/12345-$sid-$nid.html\">第${nid}集</a>")
                }
            }
            append("</body></html>")
        }
        val sources = SourceExtractor.discover(html, "https://cms.example.com/vodplay/12345-2-3.html")
        assertEquals(2, sources.size)
        assertEquals("https://cms.example.com/vodplay/12345-1-3.html", sources[0].url)
        assertEquals("https://cms.example.com/vodplay/12345-2-3.html", sources[1].url)
        assertTrue(sources[1].original)
    }
}

class CmsMultiSourceResolveTest {
    @Test
    fun selectsPlayable1080ShanyunAndSwitchesPlaylist() {
        val pages = mapOf(
            "https://stream.example.com/play/243/1-6.html" to sourcePage(
                source = 1,
                stream = "https://cdn-c.example.com/share/abc/index.m3u8"
            ),
            "https://stream.example.com/play/243/2-6.html" to sourcePage(
                source = 2,
                stream = "https://cdn-a.example.com/wjv3/index.m3u8"
            ),
            "https://stream.example.com/play/243/3-6.html" to sourcePage(
                source = 3,
                stream = "https://cdn-b.example.com/sYv3/index.m3u8"
            )
        )
        val probes = mapOf(
            "https://cdn-c.example.com/share/abc/index.m3u8" to ProbeResult(false, detail = "HTTP 403"),
            "https://cdn-a.example.com/wjv3/index.m3u8" to StreamProbe.evaluate(
                200,
                "application/vnd.apple.mpegurl",
                """
                    #EXTM3U
                    #EXT-X-STREAM-INF:PROGRAM-ID=1,BANDWIDTH=1000000,RESOLUTION=1280x720
                    1000k_720/hls/index.m3u8
                """.trimIndent(),
                "https://cdn-a.example.com/wjv3/index.m3u8"
            ),
            "https://cdn-b.example.com/sYv3/index.m3u8" to StreamProbe.evaluate(
                200,
                "application/vnd.apple.mpegurl",
                """
                    #EXTM3U
                    #EXT-X-STREAM-INF:PROGRAM-ID=1,BANDWIDTH=2000000,RESOLUTION=1280x720
                    2000k_1080/hls/index.m3u8
                """.trimIndent(),
                "https://cdn-b.example.com/sYv3/index.m3u8"
            )
        )
        val resolver = PageResolver(
            fetcher = MapPageLoader(pages),
            prober = StreamProber { url, _ -> probes[url] ?: ProbeResult(false, detail = "missing") }
        )
        val result = resolver.resolve("https://stream.example.com/play/243/2-6.html")
        assertTrue(result is ResolveResult.Found)
        val found = result as ResolveResult.Found
        assertEquals("https://cdn-b.example.com/sYv3/index.m3u8", found.streamUrl)
        assertEquals("https://stream.example.com/play/243/3-6.html", found.pageUrl)
        assertEquals("闪云", found.sourceName)
        assertEquals("1080p", found.quality)
        assertEquals(16, found.playlist.episodes.size)
        assertTrue(found.playlist.episodes.all { it.url.contains("/play/243/3-") })
        assertEquals(3, found.sources.size)
        assertEquals("不可用", found.sources.first { it.name == "看云" }.quality)
        assertFalse(found.sources.first { it.name == "看云" }.playable)
        assertEquals("720p", found.sources.first { it.name == "无尽" }.quality)
        assertEquals("1080p", found.sources.first { it.name == "闪云" }.quality)
        assertTrue(found.sources.first { it.name == "闪云" }.current)
    }

    @Test
    fun honorsForcedSourceWithoutAutoSwitching() {
        val pages = mapOf(
            "https://stream.example.com/play/243/1-6.html" to sourcePage(1, "https://cdn-c.example.com/share/abc/index.m3u8"),
            "https://stream.example.com/play/243/2-6.html" to sourcePage(2, "https://cdn-a.example.com/wjv3/index.m3u8"),
            "https://stream.example.com/play/243/3-6.html" to sourcePage(3, "https://cdn-b.example.com/sYv3/index.m3u8")
        )
        val probes = mapOf(
            "https://cdn-c.example.com/share/abc/index.m3u8" to ProbeResult(false, detail = "HTTP 403"),
            "https://cdn-a.example.com/wjv3/index.m3u8" to ProbeResult(true, QualityInfo.fromHints(720, 1_000_000)),
            "https://cdn-b.example.com/sYv3/index.m3u8" to ProbeResult(true, QualityInfo.fromHints(1080, 2_000_000))
        )
        val resolver = PageResolver(
            fetcher = MapPageLoader(pages),
            prober = StreamProber { url, _ -> probes.getValue(url) }
        )
        val result = resolver.resolve("https://stream.example.com/play/243/2-6.html", forceSource = true)
        val found = result as ResolveResult.Found
        assertEquals("https://stream.example.com/play/243/2-6.html", found.pageUrl)
        assertEquals("无尽", found.sourceName)
        assertEquals("https://cdn-a.example.com/wjv3/index.m3u8", found.streamUrl)
    }
}

private class MapPageLoader(
    private val pages: Map<String, String>
) : PageLoader {
    override fun fetch(url: String): FetchResult {
        val body = pages[url] ?: return FetchResult.HttpError(404, "HTTP 404")
        return FetchResult.Ok(url, body, 200)
    }
}

private fun cmsPlayerHtml(): String = sourcePage(2, "https://cdn-a.example.com/wjv3/index.m3u8")

private fun sourcePage(source: Int, stream: String): String {
    return buildString {
        append("<html><head><title>示例剧集-第06集</title></head><body>")
        append("<a href=\"#player1\">看云</a>")
        append("<a href=\"#player2\">无尽</a>")
        append("<a href=\"#player3\">闪云</a>")
        for (sid in 1..3) {
            append("<div>")
            for (episode in 1..16) {
                val label = episode.toString().padStart(2, '0')
                append("<a href='/play/243/$sid-$episode.html'>$label</a>")
            }
            append("</div>")
        }
        append("<script>var cms_player = {\"url\":\"$stream\",\"next_path\":\"/play/243/$source-7.html\"};</script>")
        append("</body></html>")
    }
}
