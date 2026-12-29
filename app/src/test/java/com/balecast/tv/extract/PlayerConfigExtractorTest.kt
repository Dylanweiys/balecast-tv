package com.balecast.tv.extract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64

class PlayerConfigExtractorTest {
    @Test
    fun extractsMacCmsEncrypt1UnicodeEscape() {
        val plain = "https://cdn.example.com/unicode/index.m3u8"
        val encoded = "%u0068%u0074%u0074%u0070%u0073%u003A%u002F%u002Fcdn.example.com%u002Funicode%u002Findex.m3u8"
        val html = """<script>var player_aaaa={"encrypt":1,"url":"$encoded"};</script>"""
        val hit = PlayerConfigExtractor.extract(html, "https://www.example.com/play/1.html")
        assertEquals(plain, hit?.streamUrl)
        assertEquals(plain, PlayerUrlDecoder.decodePlayerUrl(encoded, 1))
    }

    @Test
    fun extractsMacCmsEncrypt2Base64Unicode() {
        val plain = "https://cdn.example.com/b64u/index.m3u8"
        val unicode = "%u0068%u0074%u0074%u0070%u0073%u003A%u002F%u002Fcdn.example.com%u002Fb64u%u002Findex.m3u8"
        val encoded = Base64.getEncoder().encodeToString(unicode.toByteArray(StandardCharsets.UTF_8))
        val html = """<script>var player_data={"encrypt":2,"url":"$encoded"};</script>"""
        val hit = PlayerConfigExtractor.macCms(html, "https://www.example.com/")
        assertEquals(plain, hit?.streamUrl)
    }

    @Test
    fun extractsDPlayerArtPlayerJwAndDash() {
        val dplayer = """
            <script>
            new DPlayer({ video: { url: "https://cdn.example.com/dplayer/index.m3u8" } });
            </script>
        """.trimIndent()
        assertEquals(
            "https://cdn.example.com/dplayer/index.m3u8",
            PlayerConfigExtractor.extract(dplayer)?.streamUrl
        )

        val art = """<script>new Artplayer({ url: "https://cdn.example.com/art/index.mpd" });</script>"""
        assertEquals("https://cdn.example.com/art/index.mpd", PlayerConfigExtractor.extract(art)?.streamUrl)

        val jw = """
            <script>
            jwplayer("player").setup({ file: "https://cdn.example.com/jw/video.mp4" });
            </script>
        """.trimIndent()
        assertEquals("https://cdn.example.com/jw/video.mp4", PlayerConfigExtractor.extract(jw)?.streamUrl)
    }

    @Test
    fun extractsVideoJsCkPlayerAndSourceTags() {
        val videoJs = """
            <video id="vid"><source src="https://cdn.example.com/vjs/index.m3u8" type="application/x-mpegURL"></video>
            <script>player.src({ src: "https://cdn.example.com/vjs/index.m3u8" });</script>
        """.trimIndent()
        assertEquals("https://cdn.example.com/vjs/index.m3u8", PlayerConfigExtractor.extract(videoJs)?.streamUrl)

        val ck = """
            <script>
            var videoObject = { container: "#video", variable: "player", ckplayer: true, video: "https://cdn.example.com/ck/index.m3u8" };
            </script>
        """.trimIndent()
        assertEquals("https://cdn.example.com/ck/index.m3u8", PlayerConfigExtractor.extract(ck)?.streamUrl)
    }

    @Test
    fun extractsMacCmsEncrypt0And1UrlEncoded() {
        val plain = "https://cdn.example.com/enc/index.m3u8"
        val encoded = URLEncoder.encode(plain, StandardCharsets.UTF_8.name())
        val html = """<script>var player_aaaa={"encrypt":1,"url":"$encoded"};</script>"""
        assertEquals(plain, HtmlStreamExtractor.extract(html).streamUrl)
        assertNotNull(PlayerConfigExtractor.extract("""{"url":"https://cdn.example.com/json/index.mpd"}"""))
        assertNull(PlayerConfigExtractor.extract("<html><title>none</title></html>"))
    }
}
