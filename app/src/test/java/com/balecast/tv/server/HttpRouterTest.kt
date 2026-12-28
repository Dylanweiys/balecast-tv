package com.balecast.tv.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HttpRouterTest {
    private class FakeGateway : PlaybackGateway {
        var lastUrl: String? = null
        var lastTitle: String? = null
        var lastForceSource: Boolean = false
        var lastAction: String? = null
        var cleared = false
        var playOk = true
        var controlOk = true
        var snapshot = StatusSnapshot(PlaybackStatus.IDLE)
        var items = listOf(
            HistoryItem("影片", "https://example.com/vod/1", 1L, positionMs = 754_000L, durationMs = 4_199_000L),
            HistoryItem("第二集", "https://example.com/vod/2", 2L)
        )

        override fun status(): StatusSnapshot = snapshot
        override fun play(url: String, title: String?): Boolean = play(url, title, false)

        override fun play(url: String, title: String?, forceSource: Boolean): Boolean {
            lastUrl = url
            lastTitle = title
            lastForceSource = forceSource
            snapshot = StatusSnapshot(PlaybackStatus.SNIFFING, title.orEmpty(), url)
            return playOk
        }
        override fun control(action: String): Boolean {
            lastAction = action
            return controlOk
        }
        override fun history(): List<HistoryItem> = items
        override fun clearHistory() {
            cleared = true
            items = emptyList()
        }
        override fun deleteHistory(url: String): Boolean {
            val next = items.filter { it.url != url }
            val changed = next.size != items.size
            items = next
            return changed
        }
    }

    private fun req(
        method: String,
        path: String,
        query: Map<String, String> = emptyMap(),
        body: String = "",
        contentType: String? = null
    ): HttpRequest {
        val headers = mutableMapOf<String, String>()
        if (contentType != null) headers["content-type"] = contentType
        return HttpRequest(method, path, query, headers, body)
    }

    private fun reqLang(
        method: String,
        path: String,
        lang: String,
        query: Map<String, String> = emptyMap(),
        body: String = "",
        contentType: String? = null
    ): HttpRequest {
        val headers = mutableMapOf("accept-language" to lang)
        if (contentType != null) headers["content-type"] = contentType
        return HttpRequest(method, path, query, headers, body)
    }

    @Test
    fun servesHomePage() {
        val router = HttpRouter(FakeGateway())
        val res = router.route(req("GET", "/"))
        assertEquals(200, res.status)
        assertTrue(res.body.contains("Push to TV"))
        assertTrue(res.contentType.contains("text/html"))
        val zh = router.route(reqLang("GET", "/", "zh-CN"))
        assertTrue(zh.body.contains("推送播放"))
        assertTrue(zh.body.contains("粘贴视频链接"))
        assertTrue(!zh.body.contains("小宝影院"))
    }

    @Test
    fun statusAndHistoryEndpoints() {
        val gateway = FakeGateway()
        gateway.snapshot = StatusSnapshot(
            PlaybackStatus.PLAYING,
            "片名",
            "https://a",
            playing = true,
            sources = listOf(
                com.balecast.tv.server.SourceItem("闪云", "https://example.com/3-6", "1080p", true, true)
            ),
            sourceName = "闪云",
            resolution = "1080p"
        )
        val router = HttpRouter(gateway)
        val status = router.route(req("GET", "/api/status"))
        assertEquals(200, status.status)
        assertTrue(status.body.contains("\"status\":\"playing\""))
        assertTrue(status.body.contains("\"episodes\":[]"))
        assertTrue(status.body.contains("\"currentEpisodeIndex\":-1"))
        assertTrue(status.body.contains("\"sourceName\":\"闪云\""))
        assertTrue(status.body.contains("\"resolution\":\"1080p\""))
        assertTrue(status.body.contains("\"sources\":["))
        assertTrue(status.body.contains("\"quality\":\"1080p\""))
        val home = router.route(reqLang("GET", "/", "zh-CN")).body
        assertTrue(home.contains("选集"))
        assertTrue(home.contains("线路"))
        val history = router.route(req("GET", "/api/history"))
        assertTrue(history.body.contains("https://example.com/vod/1"))
        assertTrue(history.body.contains("\"positionMs\":754000"))
        assertTrue(history.body.contains("\"durationMs\":4199000"))
        assertTrue(home.contains("histDel"))
        assertTrue(home.contains("已看完"))
        assertTrue(!home.contains("清空记录"))
        assertTrue(!home.contains("再次播放"))
    }

    @Test
    fun deleteSingleHistoryItem() {
        val gateway = FakeGateway()
        val router = HttpRouter(gateway)
        val missing = router.route(
            req("POST", "/api/history/delete", body = "{}", contentType = "application/json")
        )
        assertEquals(400, missing.status)

        val deleted = router.route(
            req(
                "POST",
                "/api/history/delete",
                body = """{"url":"https://example.com/vod/1"}""",
                contentType = "application/json"
            )
        )
        assertEquals(200, deleted.status)
        assertTrue(deleted.body.contains("\"ok\":true"))
        assertTrue(deleted.body.contains("https://example.com/vod/2"))
        assertTrue(!deleted.body.contains("https://example.com/vod/1"))
        assertEquals(1, gateway.items.size)
        assertEquals("https://example.com/vod/2", gateway.items[0].url)

        val viaDelete = router.route(
            req("DELETE", "/api/history", query = mapOf("url" to "https://example.com/vod/2"))
        )
        assertEquals(200, viaDelete.status)
        assertTrue(viaDelete.body.contains("\"ok\":true"))
        assertTrue(gateway.items.isEmpty())
    }

    @Test
    fun playPostJsonAndGetShortcut() {
        val gateway = FakeGateway()
        val router = HttpRouter(gateway)
        val post = router.route(
            req(
                "POST",
                "/api/play",
                body = """{"url":"https://site.example/vod/8.html","title":"测试片"}""",
                contentType = "application/json"
            )
        )
        assertEquals(200, post.status)
        assertEquals("https://site.example/vod/8.html", gateway.lastUrl)
        assertEquals("测试片", gateway.lastTitle)
        assertEquals(false, gateway.lastForceSource)

        val forced = router.route(
            req(
                "POST",
                "/api/play",
                body = """{"url":"https://stream.example.com/play/243/3-6.html","forceSource":true}""",
                contentType = "application/json"
            )
        )
        assertEquals(200, forced.status)
        assertEquals("https://stream.example.com/play/243/3-6.html", gateway.lastUrl)
        assertEquals(true, gateway.lastForceSource)

        val get = router.route(
            req("GET", "/play", query = mapOf("url" to "https://cdn.example/a.m3u8", "title" to "直链"))
        )
        assertEquals(200, get.status)
        assertTrue(get.body.contains("Sent to TV"))
        assertEquals("https://cdn.example/a.m3u8", gateway.lastUrl)

        val zhGet = router.route(
            reqLang("GET", "/play", "zh-CN", query = mapOf("url" to "https://cdn.example/a.m3u8", "title" to "直链"))
        )
        assertEquals(200, zhGet.status)
        assertTrue(zhGet.body.contains("已推送到电视"))
    }

    @Test
    fun rejectsInvalidPlayAndUnknownControl() {
        val router = HttpRouter(FakeGateway())
        val missing = router.route(req("POST", "/api/play", body = "{}", contentType = "application/json"))
        assertEquals(400, missing.status)
        assertTrue(missing.body.contains("Missing url"))
        val bad = router.route(
            req("POST", "/api/play", body = """{"url":"javascript:alert(1)"}""", contentType = "application/json")
        )
        assertEquals(400, bad.status)
        assertTrue(bad.body.contains("Only http/https links are supported"))
        val zhBad = router.route(
            reqLang(
                "POST",
                "/api/play",
                "zh-CN",
                body = """{"url":"javascript:alert(1)"}""",
                contentType = "application/json"
            )
        )
        assertTrue(zhBad.body.contains("仅支持 http/https 链接"))
        val control = router.route(
            req("POST", "/api/control", body = """{"action":"explode"}""", contentType = "application/json")
        )
        assertEquals(400, control.status)
    }

    @Test
    fun controlActionsAreNormalized() {
        val gateway = FakeGateway()
        val router = HttpRouter(gateway)
        val res = router.route(
            req("POST", "/api/control", body = """{"action":"seek-15"}""", contentType = "application/json")
        )
        assertEquals(200, res.status)
        assertEquals("seek_back", gateway.lastAction)
        assertEquals("playpause", HttpRouter.normalizeAction("toggle"))
        assertEquals("seek_forward", HttpRouter.normalizeAction("seek+15"))
    }

    @Test
    fun queryParserDecodesUrls() {
        val parsed = HttpParser.splitPathAndQuery("/play?url=https%3A%2F%2Fcdn.example%2Fa.m3u8&title=%E7%94%B5%E5%BD%B1")
        assertEquals("/play", parsed.first)
        assertEquals("https://cdn.example/a.m3u8", parsed.second["url"])
        assertEquals("电影", parsed.second["title"])
    }
}
