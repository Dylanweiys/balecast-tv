package com.balecast.tv.data

import android.content.Context
import com.balecast.tv.extract.SeriesKeys
import com.balecast.tv.server.HistoryItem
import org.json.JSONArray
import org.json.JSONObject

interface HistoryPersistence {
    fun load(): String
    fun save(raw: String)
}

class PrefsHistoryPersistence(context: Context) : HistoryPersistence {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun load(): String = prefs.getString(KEY, "[]") ?: "[]"

    override fun save(raw: String) {
        prefs.edit().putString(KEY, raw).apply()
    }

    companion object {
        private const val PREFS = "balecast_history"
        private const val KEY = "items"
    }
}

class MemoryHistoryPersistence(
    initial: String = "[]"
) : HistoryPersistence {
    private var raw: String = initial

    override fun load(): String = raw

    override fun save(raw: String) {
        this.raw = raw
    }
}

class HistoryStore(
    private val persistence: HistoryPersistence
) {
    constructor(context: Context) : this(PrefsHistoryPersistence(context))

    private var cachedItems: List<HistoryItem>? = null

    init {
        persist(HistoryIndex.migrate(readRaw()))
    }

    @Synchronized
    fun list(): List<HistoryItem> {
        cachedItems?.let { return it }
        val migrated = HistoryIndex.migrate(readRaw())
        cachedItems = migrated
        return migrated
    }

    @Synchronized
    fun add(title: String, url: String) {
        upsert(HistoryWrite(title = title, url = url))
    }

    @Synchronized
    fun upsert(write: HistoryWrite) {
        persist(HistoryIndex.upsert(readRaw(), write))
    }

    @Synchronized
    fun updateTitle(
        url: String,
        title: String,
        seriesTitle: String = "",
        episodeLabel: String = "",
        customTitle: Boolean = false
    ) {
        persist(HistoryIndex.updateTitle(readRaw(), url, title, seriesTitle, episodeLabel, customTitle))
    }

    @Synchronized
    fun findMatch(url: String, seriesKey: String = "", relatedUrls: List<String> = emptyList()): HistoryItem? {
        val key = seriesKey.ifBlank { SeriesKeys.infer(url) }
        val related = (relatedUrls + url).map { SeriesKeys.normalizeUrl(it) }.toSet()
        return list().firstOrNull { item ->
            ResumePolicy.normalize(item.url) == ResumePolicy.normalize(url) ||
                (key.isNotBlank() && item.seriesKey == key) ||
                item.relatedUrls.any { SeriesKeys.normalizeUrl(it) in related } ||
                SeriesKeys.normalizeUrl(item.url) in related
        }
    }

    @Synchronized
    fun updateProgress(url: String, positionMs: Long, durationMs: Long) {
        persist(HistoryIndex.updateProgress(list(), url, positionMs, durationMs))
    }

    @Synchronized
    fun delete(url: String): Boolean {
        val current = list()
        val next = HistoryIndex.delete(current, url)
        val changed = next.size != current.size
        if (changed) persist(next)
        return changed
    }

    @Synchronized
    fun clear() {
        persist(emptyList())
    }

    private fun readRaw(): List<HistoryItem> {
        val raw = persistence.load()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val related = ArrayList<String>()
                    val relatedArray = obj.optJSONArray("relatedUrls")
                    if (relatedArray != null) {
                        for (j in 0 until relatedArray.length()) {
                            val value = relatedArray.optString(j)
                            if (value.isNotBlank()) related.add(value)
                        }
                    }
                    add(
                        HistoryItem(
                            title = obj.optString("title"),
                            url = obj.optString("url"),
                            playedAt = obj.optLong("playedAt"),
                            positionMs = obj.optLong("positionMs"),
                            durationMs = obj.optLong("durationMs"),
                            seriesKey = obj.optString("seriesKey"),
                            episodeLabel = obj.optString("episodeLabel"),
                            relatedUrls = related,
                            customTitle = obj.optBoolean("customTitle")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun persist(items: List<HistoryItem>) {
        cachedItems = items
        val array = JSONArray()
        items.forEach { item ->
            val related = JSONArray()
            item.relatedUrls.forEach { related.put(it) }
            array.put(
                JSONObject()
                    .put("title", item.title)
                    .put("url", item.url)
                    .put("playedAt", item.playedAt)
                    .put("positionMs", item.positionMs)
                    .put("durationMs", item.durationMs)
                    .put("seriesKey", item.seriesKey)
                    .put("episodeLabel", item.episodeLabel)
                    .put("relatedUrls", related)
                    .put("customTitle", item.customTitle)
            )
        }
        persistence.save(array.toString())
    }
}
