package com.balecast.tv.sniff

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamUrlExtractorTest {
    @Test
    fun extractsEscapedRelativeAndDedupedJsonLines() {
        val payload = """
            {
              "lines": [
                {"url":"https:\/\/cdn.example.com\/line1\/index.m3u8"},
                {"url":"https:\/\/cdn.example.com\/line1\/index.m3u8"},
                {"url":"\/hls\/line2\/index.m3u8"},
                {"url":"https:\/\/cdn.example.com\/line3\/video.mp4"},
                {"url":"https:\/\/cdn.example.com\/dash\/manifest.mpd"},
                {"url":"https:\/\/cdn.example.com\/thumbs\/poster.jpg"},
                {"url":"https:\/\/googleads.g.doubleclick.net\/pagead\/x.m3u8"}
              ]
            }
        """.trimIndent()
        val urls = StreamUrlExtractor.extract(payload, "https://play.example.com/watch/1")
        assertEquals(
            listOf(
                "https://cdn.example.com/line1/index.m3u8",
                "https://play.example.com/hls/line2/index.m3u8",
                "https://cdn.example.com/line3/video.mp4",
                "https://cdn.example.com/dash/manifest.mpd"
            ),
            urls
        )
        assertFalse(urls.any { it.contains("poster.jpg") })
        assertFalse(urls.any { it.contains("doubleclick") })
        assertTrue(urls.distinct().size == urls.size)
    }

    @Test
    fun resolvesProtocolRelativeStreamsAgainstPage() {
        val urls = StreamUrlExtractor.extract(
            """{"src":"\/\/cdn.example.com\/live\/index.m3u8"}""",
            "https://play.example.com/embed"
        )
        assertEquals(listOf("https://cdn.example.com/live/index.m3u8"), urls)
    }

    @Test
    fun dropsDecoyPlaceholderMediaFromExtractedCandidates() {
        val urls = StreamUrlExtractor.extract(
            """
              {"a":"https://example.com/static/media/test.mp4",
               "b":"https://cdn.example.com/blank.mp4",
               "c":"https://cdn.example.com/video/movie-1080p.mp4"}
            """.trimIndent(),
            "https://play.example.com/watch/1"
        )
        assertEquals(listOf("https://cdn.example.com/video/movie-1080p.mp4"), urls)
        assertTrue(StreamUrlExtractor.isObviousNonStream("https://example.com/static/media/test.mp4"))
        assertFalse(StreamUrlExtractor.isObviousNonStream("https://cdn.example.com/video/movie-1080p.mp4"))
    }
}
