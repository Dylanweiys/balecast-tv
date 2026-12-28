package com.balecast.tv.server

import com.balecast.tv.sniff.StreamClassifier

class HttpRouter(
    private val gateway: PlaybackGateway
) {
    fun route(request: HttpRequest): HttpResponse {
        val method = request.method.uppercase()
        val path = request.path
        return when {
            method == "GET" && (path == "/" || path == "/index.html") ->
                HttpResponse.html(200, PhonePage.HTML)

            method == "GET" && path == "/api/status" ->
                HttpResponse.json(200, statusJson(gateway.status()))

            method == "GET" && path == "/api/history" ->
                HttpResponse.json(200, historyJson(gateway.history()))

            method == "POST" && path == "/api/history/clear" -> {
                gateway.clearHistory()
                HttpResponse.json(200, """{"ok":true}""")
            }

            (method == "POST" && path == "/api/history/delete") ||
                (method == "DELETE" && path == "/api/history") ->
                handleHistoryDelete(request)

            method == "POST" && path == "/api/play" ->
                handlePlay(request, htmlResponse = false)

            method == "GET" && path == "/play" ->
                handlePlay(request, htmlResponse = true)

            method == "POST" && path == "/api/control" ->
                handleControl(request)

            method == "GET" && path == "/api/health" ->
                HttpResponse.json(200, """{"ok":true,"app":"BaleCast TV"}""")

            method == "OPTIONS" ->
                HttpResponse(204, "text/plain; charset=utf-8", "", corsHeaders())

            else ->
                HttpResponse.json(404, """{"ok":false,"error":"not found"}""")
        }
    }

    private fun handlePlay(request: HttpRequest, htmlResponse: Boolean): HttpResponse {
        val fields = if (request.method.equals("GET", ignoreCase = true)) {
            request.query
        } else {
            val parsed = HttpParser.parseFormOrJson(request.body, request.headers["content-type"])
            if (parsed.isEmpty()) request.query else parsed
        }
        val url = fields["url"]?.trim().orEmpty()
        val title = fields["title"]?.trim()?.ifBlank { null }
        val forceSource = fields["forceSource"].equals("true", true) || fields["forceSource"] == "1"
        if (url.isEmpty()) {
            return if (htmlResponse) {
                HttpResponse.html(400, PhonePage.playAcceptedPage("缺少链接", "请提供 url 参数"))
            } else {
                HttpResponse.json(400, """{"ok":false,"error":"缺少 url"}""")
            }
        }
        if (!StreamClassifier.isHttpUrl(url)) {
            return if (htmlResponse) {
                HttpResponse.html(400, PhonePage.playAcceptedPage("链接无效", url))
            } else {
                HttpResponse.json(400, """{"ok":false,"error":"仅支持 http/https 链接"}""")
            }
        }
        val accepted = gateway.play(url, title, forceSource)
        return if (!accepted) {
            HttpResponse.json(409, """{"ok":false,"error":"电视正忙，请稍后重试"}""")
        } else if (htmlResponse) {
            HttpResponse.html(200, PhonePage.playAcceptedPage(title ?: "正在解析并播放", url))
        } else {
            HttpResponse.json(200, """{"ok":true,"status":"accepted"}""")
        }
    }

    private fun handleHistoryDelete(request: HttpRequest): HttpResponse {
        val fields = if (request.method.equals("DELETE", ignoreCase = true)) {
            request.query
        } else {
            val parsed = HttpParser.parseFormOrJson(request.body, request.headers["content-type"])
            if (parsed.isEmpty()) request.query else parsed
        }
        val url = fields["url"]?.trim().orEmpty()
        if (url.isEmpty()) {
            return HttpResponse.json(400, """{"ok":false,"error":"缺少 url"}""")
        }
        gateway.deleteHistory(url)
        val history = historyJson(gateway.history())
        return HttpResponse.json(200, """{"ok":true,${history.removePrefix("{")}""")
    }

    private fun handleControl(request: HttpRequest): HttpResponse {
        val fields = HttpParser.parseFormOrJson(request.body, request.headers["content-type"])
        val action = (fields["action"] ?: request.query["action"]).orEmpty().trim().lowercase()
        val normalized = normalizeAction(action)
        if (normalized == null) {
            return HttpResponse.json(400, """{"ok":false,"error":"未知控制指令"}""")
        }
        val ok = gateway.control(normalized)
        return if (ok) {
            HttpResponse.json(200, """{"ok":true,"action":"$normalized"}""")
        } else {
            HttpResponse.json(409, """{"ok":false,"error":"当前没有可控制的播放"}""")
        }
    }

    companion object {
        fun normalizeAction(action: String): String? {
            return when (action) {
                "play" -> "play"
                "pause" -> "pause"
                "playpause", "toggle", "play_pause" -> "playpause"
                "seek_back", "seek-15", "rewind", "back15" -> "seek_back"
                "seek_forward", "seek+15", "forward", "forward15" -> "seek_forward"
                "stop" -> "stop"
                else -> null
            }
        }

        fun corsHeaders(): Map<String, String> = mapOf(
            "Access-Control-Allow-Origin" to "*",
            "Access-Control-Allow-Methods" to "GET,POST,DELETE,OPTIONS",
            "Access-Control-Allow-Headers" to "Content-Type"
        )
    }
}

internal fun statusJson(snapshot: StatusSnapshot): String {
    val status = snapshot.status.name.lowercase()
    return buildString {
        append("{")
        append("\"status\":\"").append(status).append("\",")
        append("\"title\":\"").append(HttpParser.jsonEscape(snapshot.title)).append("\",")
        append("\"url\":\"").append(HttpParser.jsonEscape(snapshot.url)).append("\",")
        append("\"message\":\"").append(HttpParser.jsonEscape(snapshot.message)).append("\",")
        append("\"positionMs\":").append(snapshot.positionMs).append(",")
        append("\"durationMs\":").append(snapshot.durationMs).append(",")
        append("\"playing\":").append(snapshot.playing).append(",")
        append("\"currentEpisodeIndex\":").append(snapshot.currentEpisodeIndex).append(",")
        append("\"sourceName\":\"").append(HttpParser.jsonEscape(snapshot.sourceName)).append("\",")
        append("\"resolution\":\"").append(HttpParser.jsonEscape(snapshot.resolution)).append("\",")
        append("\"episodes\":[")
        snapshot.episodes.forEachIndexed { index, episode ->
            if (index > 0) append(',')
            append("{")
            append("\"title\":\"").append(HttpParser.jsonEscape(episode.title)).append("\",")
            append("\"url\":\"").append(HttpParser.jsonEscape(episode.url)).append("\",")
            append("\"current\":").append(episode.current)
            append("}")
        }
        append("],")
        append("\"sources\":[")
        snapshot.sources.forEachIndexed { index, source ->
            if (index > 0) append(',')
            append("{")
            append("\"name\":\"").append(HttpParser.jsonEscape(source.name)).append("\",")
            append("\"url\":\"").append(HttpParser.jsonEscape(source.url)).append("\",")
            append("\"quality\":\"").append(HttpParser.jsonEscape(source.quality)).append("\",")
            append("\"playable\":").append(source.playable).append(",")
            append("\"current\":").append(source.current)
            append("}")
        }
        append("]")
        append("}")
    }
}

internal fun historyJson(items: List<HistoryItem>): String {
    return buildString {
        append("{\"items\":[")
        items.forEachIndexed { index, item ->
            if (index > 0) append(',')
            append("{")
            append("\"title\":\"").append(HttpParser.jsonEscape(item.title)).append("\",")
            append("\"url\":\"").append(HttpParser.jsonEscape(item.url)).append("\",")
            append("\"playedAt\":").append(item.playedAt).append(",")
            append("\"positionMs\":").append(item.positionMs).append(",")
            append("\"durationMs\":").append(item.durationMs).append(",")
            append("\"episodeLabel\":\"").append(HttpParser.jsonEscape(item.episodeLabel)).append("\",")
            append("\"seriesKey\":\"").append(HttpParser.jsonEscape(item.seriesKey)).append("\",")
            append("\"customTitle\":").append(item.customTitle)
            append("}")
        }
        append("]}")
    }
}
