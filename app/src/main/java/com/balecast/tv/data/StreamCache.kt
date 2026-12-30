package com.balecast.tv.data

import com.balecast.tv.server.EpisodeItem
import com.balecast.tv.server.SourceItem
import com.balecast.tv.sniff.CapturedHeaders
import com.balecast.tv.sniff.StreamClassifier
import org.json.JSONArray
import org.json.JSONObject

const val CACHE_SCHEMA_VERSION = 2

data class StreamCacheRecord(
    val pageUrl: String,
    val streamUrl: String,
    val headers: CapturedHeaders,
    val sourceName: String = "",
    val resolution: String = "",
    val episodes: List<EpisodeItem> = emptyList(),
    val sources: List<SourceItem> = emptyList(),
    val cachedAt: Long = System.currentTimeMillis()
)

interface StreamCacheStore {
    fun get(pageUrl: String): StreamCacheRecord?
    fun save(record: StreamCacheRecord)
    fun clear(pageUrl: String)
    fun clearAll()
}

class MemoryStreamCacheStore : StreamCacheStore {
    private val records = LinkedHashMap<String, StreamCacheRecord>()

    @Synchronized
    override fun get(pageUrl: String): StreamCacheRecord? = records[cacheKey(pageUrl)]

    @Synchronized
    override fun save(record: StreamCacheRecord) {
        val key = cacheKey(record.pageUrl)
        if (key.isBlank() || record.streamUrl.isBlank()) return
        records[key] = record
    }

    @Synchronized
    override fun clear(pageUrl: String) {
        records.remove(cacheKey(pageUrl))
    }

    @Synchronized
    override fun clearAll() {
        records.clear()
    }

    @Synchronized
    fun all(): List<StreamCacheRecord> = records.values.toList()

    @Synchronized
    fun replaceAll(items: List<StreamCacheRecord>) {
        records.clear()
        items.forEach { save(it) }
    }
}

internal fun cacheKey(pageUrl: String): String {
    return com.balecast.tv.extract.EpisodePlaylist.normalize(pageUrl)
}

object StreamCacheCodec {
    fun encode(records: List<StreamCacheRecord>): String {
        val items = JSONObject()
        records.forEach { record ->
            items.put(cacheKey(record.pageUrl), toJson(record))
        }
        return JSONObject()
            .put("schemaVersion", CACHE_SCHEMA_VERSION)
            .put("records", items)
            .toString()
    }

    fun decode(raw: String): List<StreamCacheRecord> {
        return try {
            val root = JSONObject(raw.ifBlank { "{}" })
            if (root.optInt("schemaVersion", 0) < CACHE_SCHEMA_VERSION) return emptyList()
            val items = root.optJSONObject("records") ?: return emptyList()
            buildList {
                val keys = items.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    fromJson(items.getJSONObject(key), key)?.let { add(it) }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun toJson(record: StreamCacheRecord): JSONObject {
        val episodes = JSONArray()
        record.episodes.forEach { episode ->
            episodes.put(
                JSONObject()
                    .put("title", episode.title)
                    .put("url", episode.url)
                    .put("current", episode.current)
            )
        }
        val sources = JSONArray()
        record.sources.forEach { source ->
            sources.put(
                JSONObject()
                    .put("name", source.name)
                    .put("url", source.url)
                    .put("quality", source.quality)
                    .put("playable", source.playable)
                    .put("current", source.current)
                    .put("streamUrl", source.streamUrl)
                    .put("width", source.width)
                    .put("height", source.height)
            )
        }
        return JSONObject()
            .put("pageUrl", record.pageUrl)
            .put("streamUrl", record.streamUrl)
            .put("referer", record.headers.referer.orEmpty())
            .put("origin", record.headers.origin.orEmpty())
            .put("userAgent", record.headers.userAgent.orEmpty())
            .put("cookie", record.headers.cookie.orEmpty())
            .put("sourceName", record.sourceName)
            .put("resolution", record.resolution)
            .put("episodes", episodes)
            .put("sources", sources)
            .put("cachedAt", record.cachedAt)
    }

    fun fromJson(obj: JSONObject, fallbackUrl: String = ""): StreamCacheRecord? {
        val pageUrl = obj.optString("pageUrl").ifBlank { fallbackUrl }
        val streamUrl = obj.optString("streamUrl")
        if (pageUrl.isBlank() || streamUrl.isBlank()) return null
        if (StreamClassifier.isDecoyMedia(streamUrl)) return null
        val episodes = ArrayList<EpisodeItem>()
        val episodeArray = obj.optJSONArray("episodes")
        if (episodeArray != null) {
            for (i in 0 until episodeArray.length()) {
                val item = episodeArray.optJSONObject(i) ?: continue
                episodes.add(
                    EpisodeItem(
                        title = item.optString("title"),
                        url = item.optString("url"),
                        current = item.optBoolean("current")
                    )
                )
            }
        }
        val sources = ArrayList<SourceItem>()
        val sourceArray = obj.optJSONArray("sources")
        if (sourceArray != null) {
            for (i in 0 until sourceArray.length()) {
                val item = sourceArray.optJSONObject(i) ?: continue
                sources.add(
                    SourceItem(
                        name = item.optString("name"),
                        url = item.optString("url"),
                        quality = item.optString("quality"),
                        playable = item.optBoolean("playable"),
                        current = item.optBoolean("current"),
                        streamUrl = item.optString("streamUrl"),
                        width = item.optInt("width"),
                        height = item.optInt("height")
                    )
                )
            }
        }
        return StreamCacheRecord(
            pageUrl = pageUrl,
            streamUrl = streamUrl,
            headers = CapturedHeaders(
                referer = obj.optString("referer").ifBlank { null },
                origin = obj.optString("origin").ifBlank { null },
                userAgent = obj.optString("userAgent").ifBlank { null },
                cookie = obj.optString("cookie").ifBlank { null }
            ),
            sourceName = obj.optString("sourceName"),
            resolution = obj.optString("resolution"),
            episodes = episodes,
            sources = sources,
            cachedAt = obj.optLong("cachedAt")
        )
    }
}

object CachedResume {
    fun lookup(store: StreamCacheStore, pageUrl: String, allowCache: Boolean): StreamCacheRecord? {
        if (!allowCache) return null
        val record = store.get(pageUrl) ?: return null
        if (record.streamUrl.isBlank()) return null
        if (StreamClassifier.isDecoyMedia(record.streamUrl)) {
            store.clear(pageUrl)
            return null
        }
        return record
    }
}

class CachedPlaybackSession(
    private val store: StreamCacheStore
) {
    var fromCache: Boolean = false
        private set
    var playbackStarted: Boolean = false
        private set
    var pageUrl: String = ""
        private set

    fun begin(pageUrl: String, allowCache: Boolean): StreamCacheRecord? {
        this.pageUrl = pageUrl
        playbackStarted = false
        val cached = CachedResume.lookup(store, pageUrl, allowCache)
        fromCache = cached != null
        return cached
    }

    fun markStarted() {
        playbackStarted = true
        fromCache = false
    }

    fun consumeFailureFallback(): Boolean {
        if (!fromCache || playbackStarted) return false
        fromCache = false
        if (pageUrl.isNotBlank()) store.clear(pageUrl)
        return true
    }
}
