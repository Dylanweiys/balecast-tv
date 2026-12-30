package com.balecast.tv.data

import android.content.Context

class PrefsStreamCacheStore(context: Context) : StreamCacheStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val memory = MemoryStreamCacheStore()

    init {
        val raw = prefs.getString(KEY, "{}") ?: "{}"
        val decoded = StreamCacheCodec.decode(raw)
        memory.replaceAll(decoded)
        if (decoded.isEmpty() && raw.isNotBlank() && raw != "{}") {
            persist()
        }
    }

    @Synchronized
    override fun get(pageUrl: String): StreamCacheRecord? = memory.get(pageUrl)

    @Synchronized
    override fun save(record: StreamCacheRecord) {
        memory.save(record)
        persist()
    }

    @Synchronized
    override fun clear(pageUrl: String) {
        memory.clear(pageUrl)
        persist()
    }

    @Synchronized
    override fun clearAll() {
        memory.clearAll()
        persist()
    }

    private fun persist() {
        prefs.edit().putString(KEY, StreamCacheCodec.encode(memory.all())).apply()
    }

    companion object {
        private const val PREFS = "balecast_stream_cache"
        private const val KEY = "items"
    }
}
