package com.balecast.tv.server

data class HttpRequest(
    val method: String,
    val path: String,
    val query: Map<String, String>,
    val headers: Map<String, String>,
    val body: String
)

data class HttpResponse(
    val status: Int,
    val contentType: String,
    val body: String,
    val headers: Map<String, String> = emptyMap()
) {
    companion object {
        fun json(status: Int, body: String): HttpResponse =
            HttpResponse(status, "application/json; charset=utf-8", body)

        fun html(status: Int, body: String): HttpResponse =
            HttpResponse(status, "text/html; charset=utf-8", body)

        fun text(status: Int, body: String): HttpResponse =
            HttpResponse(status, "text/plain; charset=utf-8", body)
    }
}

enum class PlaybackStatus {
    IDLE,
    SNIFFING,
    PLAYING,
    ERROR
}

data class EpisodeItem(
    val title: String,
    val url: String,
    val current: Boolean = false
)

data class SourceItem(
    val name: String,
    val url: String,
    val quality: String = "",
    val playable: Boolean = false,
    val current: Boolean = false,
    val streamUrl: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val bandwidth: Int = 0,
    val original: Boolean = false,
    val measured: Boolean = false
)

data class StatusSnapshot(
    val status: PlaybackStatus,
    val title: String = "",
    val url: String = "",
    val message: String = "",
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playing: Boolean = false,
    val episodes: List<EpisodeItem> = emptyList(),
    val currentEpisodeIndex: Int = -1,
    val sources: List<SourceItem> = emptyList(),
    val sourceName: String = "",
    val resolution: String = ""
)

data class HistoryItem(
    val title: String,
    val url: String,
    val playedAt: Long,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val seriesKey: String = "",
    val episodeLabel: String = "",
    val relatedUrls: List<String> = emptyList(),
    val customTitle: Boolean = false
)

interface PlaybackGateway {
    fun status(): StatusSnapshot
    fun play(url: String, title: String?): Boolean
    fun play(url: String, title: String?, forceSource: Boolean): Boolean = play(url, title)
    fun control(action: String): Boolean
    fun history(): List<HistoryItem>
    fun clearHistory()
    fun deleteHistory(url: String): Boolean
}
