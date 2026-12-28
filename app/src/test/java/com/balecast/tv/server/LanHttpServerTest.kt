package com.balecast.tv.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

class LanHttpServerTest {
    private class FakeGateway : PlaybackGateway {
        override fun status() = StatusSnapshot(PlaybackStatus.IDLE)
        override fun play(url: String, title: String?) = true
        override fun control(action: String) = true
        var items = mutableListOf(
            HistoryItem("影片", "https://example.com/vod/1", 1L, 120_000L, 600_000L),
            HistoryItem("第二集", "https://example.com/vod/2", 2L)
        )
        override fun history() = items.toList()
        override fun clearHistory() {
            items.clear()
        }
        override fun deleteHistory(url: String): Boolean {
            return items.removeAll { it.url == url }
        }
    }

    @Test
    fun servesHomeAndStatusOverHttp() {
        val server = LanHttpServer(HttpRouter(FakeGateway()), portRange = 18080..18090)
        val port = server.start()
        try {
            val home = get("http://127.0.0.1:$port/")
            assertEquals(200, home.first)
            assertTrue(home.second.contains("BaleCast TV"))

            val status = get("http://127.0.0.1:$port/api/status")
            assertEquals(200, status.first)
            assertTrue(status.second.contains("\"status\":\"idle\""))

            val play = post(
                "http://127.0.0.1:$port/api/play",
                """{"url":"https://example.com/v.m3u8"}"""
            )
            assertEquals(200, play.first)
            assertTrue(play.second.contains("\"ok\":true"))

            val history = get("http://127.0.0.1:$port/api/history")
            assertEquals(200, history.first)
            assertTrue(history.second.contains("\"positionMs\":120000"))
            assertTrue(history.second.contains("\"durationMs\":600000"))

            val deleted = post(
                "http://127.0.0.1:$port/api/history/delete",
                """{"url":"https://example.com/vod/1"}"""
            )
            assertEquals(200, deleted.first)
            assertTrue(deleted.second.contains("\"ok\":true"))
            assertTrue(deleted.second.contains("https://example.com/vod/2"))
            assertTrue(!deleted.second.contains("https://example.com/vod/1"))
        } finally {
            server.stop()
        }
    }

    private fun get(url: String): Pair<Int, String> {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 3000
        conn.readTimeout = 3000
        val code = conn.responseCode
        val stream = if (code >= 400) conn.errorStream else conn.inputStream
        val body = stream.bufferedReader(StandardCharsets.UTF_8).use(BufferedReader::readText)
        conn.disconnect()
        return code to body
    }

    private fun post(url: String, json: String): Pair<Int, String> {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        conn.connectTimeout = 3000
        conn.readTimeout = 3000
        conn.outputStream.use { it.write(json.toByteArray(StandardCharsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code >= 400) conn.errorStream else conn.inputStream
        val body = stream.bufferedReader(StandardCharsets.UTF_8).use(BufferedReader::readText)
        conn.disconnect()
        return code to body
    }
}
