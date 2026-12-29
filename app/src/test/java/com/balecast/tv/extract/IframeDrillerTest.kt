package com.balecast.tv.extract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IframeDrillerTest {
    @Test
    fun skipsAdAndSocialIframesAndResolvesRelativeSrc() {
        val html = """
            <iframe src="https://ads.example.net/googleads/pagead"></iframe>
            <iframe src="https://comments.example.com/disqus/embed"></iframe>
            <iframe src="/player/embed.html"></iframe>
        """.trimIndent()
        val candidates = IframeDriller.candidateIframes(html, "https://www.example.com/watch/1")
        assertEquals(listOf("https://www.example.com/player/embed.html"), candidates)
        assertTrue(IframeDriller.shouldSkip("https://static.example.net/doubleclick/instream"))
        assertFalse(IframeDriller.shouldSkip("https://player.example.com/embed.html"))
    }

    @Test
    fun drillsTwoLevelsAndPreservesRefererCookie() {
        val pages = mapOf(
            "https://player.example.com/embed.html" to """
                <html><body>
                <iframe src="https://cdn-player.example.com/inner.html"></iframe>
                </body></html>
            """.trimIndent(),
            "https://cdn-player.example.com/inner.html" to """
                <script>var player_aaaa={"encrypt":0,"url":"https://cdn.example.com/deep/index.m3u8"};</script>
            """.trimIndent()
        )
        val loader = RecordingLoader(pages)
        val hit = IframeDriller.drill(
            html = """<iframe src="https://player.example.com/embed.html"></iframe>""",
            pageUrl = "https://www.example.com/watch/9",
            fetcher = loader,
            cookie = "sid=abc"
        )
        assertEquals("https://cdn.example.com/deep/index.m3u8", hit?.streamUrl)
        assertEquals("https://cdn-player.example.com/inner.html", hit?.referer)
        assertEquals("https://www.example.com/watch/9", loader.referers["https://player.example.com/embed.html"])
        assertEquals("https://player.example.com/embed.html", loader.referers["https://cdn-player.example.com/inner.html"])
        assertEquals("sid=abc", loader.cookies["https://player.example.com/embed.html"])
        assertTrue(hit?.cookie.orEmpty().contains("sid=abc"))
        assertTrue(hit?.cookie.orEmpty().contains("player=1"))
    }

    @Test
    fun returnsNullWhenNoPlayableIframe() {
        val hit = IframeDriller.drill(
            html = """<iframe src="https://social.example.com/facebook.com/plugins/like.php"></iframe>""",
            pageUrl = "https://www.example.com/",
            fetcher = RecordingLoader(emptyMap())
        )
        assertNull(hit)
    }

    private class RecordingLoader(
        private val pages: Map<String, String>
    ) : PageLoader {
        val referers = LinkedHashMap<String, String>()
        val cookies = LinkedHashMap<String, String>()

        override fun fetch(url: String): FetchResult = fetch(url, FetchContext())

        override fun fetch(url: String, context: FetchContext): FetchResult {
            referers[url] = context.referer
            cookies[url] = context.cookie
            val body = pages[url] ?: return FetchResult.HttpError(404, "HTTP 404")
            val setCookies = if (url.contains("player.example.com")) listOf("player=1; Path=/") else emptyList()
            return FetchResult.Ok(
                finalUrl = url,
                body = body,
                code = 200,
                setCookies = setCookies,
                cookie = HeaderPropagator.mergeCookies(context.cookie, setCookies)
            )
        }
    }
}
