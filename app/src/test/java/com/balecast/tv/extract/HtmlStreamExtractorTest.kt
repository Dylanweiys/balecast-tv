package com.balecast.tv.extract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64

class HtmlStreamExtractorTest {
    private val cmsPlayerHtml = """
        <html><head><title>示例剧集-第06集在线观看</title></head>
        <body>
        <script>var cms_player = {"yun":true,"url":"https:\/\/cdn-a.example.com\/wjv3\/202308\/22\/sampleClipA\/video\/index.m3u8","copyright":0,"name":"wjm3u8","jiexi":"","time":10,"buffer":"","pause":"","next_path":"\/play\/243\/2-7.html","next_url":"https:\/\/cdn-a.example.com\/wjv3\/202308\/22\/sampleClipB\/video\/index.m3u8"};</script>
        <script type="text/javascript" src="/Public/player/wjm3u8.js"></script>
        </body></html>
    """.trimIndent()

    @Test
    fun extractsCmsPlayerUrlNotNextUrl() {
        val extracted = HtmlStreamExtractor.extract(cmsPlayerHtml, "https://stream.example.com/play/243/2-6.html")
        assertEquals("示例剧集-第06集在线观看", extracted.title)
        assertEquals(
            "https://cdn-a.example.com/wjv3/202308/22/sampleClipA/video/index.m3u8",
            extracted.streamUrl
        )
        assertEquals("cms_player", extracted.source)
        assertFalse(extracted.streamUrl!!.contains("sampleClipB"))
    }

    @Test
    fun extractsPlayerAaaaEncrypt0() {
        val html = """
            <title>苹果CMS 明文</title>
            <script>
            var player_aaaa={"flag":"play","encrypt":0,"url":"https:\/\/cdn.example.com\/a\/index.m3u8","url_next":"https:\/\/cdn.example.com\/b\/index.m3u8"};
            </script>
        """.trimIndent()
        val extracted = HtmlStreamExtractor.extract(html)
        assertEquals("https://cdn.example.com/a/index.m3u8", extracted.streamUrl)
        assertEquals("player_aaaa", extracted.source)
        assertEquals("苹果CMS 明文", extracted.title)
    }

    @Test
    fun extractsPlayerAaaaEncrypt1UrlEncoded() {
        val plain = "https://cdn.example.com/enc/index.m3u8"
        val encoded = URLEncoder.encode(plain, StandardCharsets.UTF_8.name())
        val html = """
            <script>var player_aaaa={"encrypt":1,"url":"$encoded","url_next":""};</script>
        """.trimIndent()
        val extracted = HtmlStreamExtractor.extract(html)
        assertEquals(plain, extracted.streamUrl)
    }

    @Test
    fun extractsPlayerAaaaEncrypt2Base64ThenUrlDecode() {
        val plain = "https://cdn.example.com/b64/index.m3u8"
        val encoded = Base64.getEncoder().encodeToString(
            URLEncoder.encode(plain, StandardCharsets.UTF_8.name()).toByteArray(StandardCharsets.UTF_8)
        )
        val html = """
            <script>var player_aaaa={"encrypt":"2","url":"$encoded"};</script>
        """.trimIndent()
        val extracted = HtmlStreamExtractor.extract(html)
        assertEquals(plain, extracted.streamUrl)
        assertEquals(plain, HtmlStreamExtractor.decodePlayerUrl(encoded, 2))
    }

    @Test
    fun extractsIframeQueryUrl() {
        val html = """
            <title>iframe page</title>
            <iframe src="https://player.example.com/m3u8dp.php?url=https://cdn-a.example.com/wjv3/202308/22/sampleClipA/video/index.m3u8"></iframe>
        """.trimIndent()
        val extracted = HtmlStreamExtractor.extract(html)
        assertEquals(
            "https://cdn-a.example.com/wjv3/202308/22/sampleClipA/video/index.m3u8",
            extracted.streamUrl
        )
        assertEquals("iframe", extracted.source)
        assertEquals(
            "https://cdn-a.example.com/wjv3/202308/22/sampleClipA/video/index.m3u8",
            HtmlStreamExtractor.nestedStreamFromUrl(
                "https://player.example.com/m3u8dp.php?url=https://cdn-a.example.com/wjv3/202308/22/sampleClipA/video/index.m3u8"
            )
        )
    }

    @Test
    fun extractsTitleAndIgnoresNextUrlWhenScanningHtml() {
        val html = """
            <html><head><title>  示例影片 &amp; 第2集  </title></head>
            <body>
            <script>
              var next_url = "https://cdn.example.com/next/index.m3u8";
              var play = "https://cdn.example.com/now/index.m3u8";
            </script>
            </body></html>
        """.trimIndent()
        assertEquals("示例影片 & 第2集", HtmlStreamExtractor.extractTitle(html))
        val extracted = HtmlStreamExtractor.extract(html)
        assertEquals("https://cdn.example.com/now/index.m3u8", extracted.streamUrl)
        assertNotNull(extracted.title)
    }

    @Test
    fun returnsNoStreamWhenPageHasOnlyNextUrl() {
        val html = """
            <title>empty</title>
            <script>var cms_player = {"url":"","next_url":"https:\/\/cdn.example.com\/next\/index.m3u8"};</script>
        """.trimIndent()
        val extracted = HtmlStreamExtractor.extract(html)
        assertNull(extracted.streamUrl)
        assertEquals("empty", extracted.title)
        assertTrue(extracted.source == "none")
    }
}
