package com.balecast.tv.sniff

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamClassifierTest {
    @Test
    fun detectsDirectHlsWithQuery() {
        val url = "https://cdn.example.com/hls/index.m3u8?token=abc&expires=1"
        assertTrue(StreamClassifier.isDirectStream(url))
        assertEquals(StreamKind.HLS, StreamClassifier.classify(url, null))
    }

    @Test
    fun detectsMp4AndDashAndOtherContainers() {
        assertEquals(StreamKind.PROGRESSIVE, StreamClassifier.classify("https://v.example.com/a.mp4", null))
        assertEquals(StreamKind.DASH, StreamClassifier.classify("https://v.example.com/manifest.mpd", null))
        assertTrue(StreamClassifier.isDirectStream("https://v.example.com/movie.mkv"))
        assertTrue(StreamClassifier.isDirectStream("https://v.example.com/clip.webm"))
        assertTrue(StreamClassifier.isDirectStream("https://v.example.com/old.flv"))
    }

    @Test
    fun webpageIsNotDirectStream() {
        val page = "https://www.cms.example.com/vod/123.html"
        assertFalse(StreamClassifier.isDirectStream(page))
        assertEquals(StreamKind.UNKNOWN, StreamClassifier.classify(page, null))
    }

    @Test
    fun detectsHlsFromMimeAndEmbeddedQuery() {
        assertEquals(
            StreamKind.HLS,
            StreamClassifier.classify("https://cdn.example.com/play?id=9", "application/vnd.apple.mpegurl")
        )
        assertFalse(StreamClassifier.looksLikeHls("https://player.example/api?url=https://cdn.example/a.m3u8"))
        assertFalse(StreamClassifier.isDirectStream("https://player.example.com/m3u8dp.php?url=https://cdn-a.example.com/video/index.m3u8"))
    }

    @Test
    fun httpUrlCheck() {
        assertTrue(StreamClassifier.isHttpUrl("https://example.com"))
        assertTrue(StreamClassifier.isHttpUrl("http://192.168.1.8/a.m3u8"))
        assertFalse(StreamClassifier.isHttpUrl("javascript:alert(1)"))
        assertFalse(StreamClassifier.isHttpUrl("intent://scan"))
    }
}
