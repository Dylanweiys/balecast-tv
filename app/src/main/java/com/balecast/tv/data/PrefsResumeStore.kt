package com.balecast.tv.data

import android.content.Context
import org.json.JSONObject

class PrefsResumeStore(context: Context) : ResumeStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val memory = MemoryResumeStore()

    init {
        memory.replaceAll(readPersisted())
    }

    @Synchronized
    override fun get(url: String): ResumeRecord? = memory.get(url)

    @Synchronized
    override fun save(url: String, positionMs: Long, durationMs: Long, nowMs: Long) {
        memory.save(url, positionMs, durationMs, nowMs)
        persist()
    }

    @Synchronized
    override fun clear(url: String) {
        memory.clear(url)
        persist()
    }

    @Synchronized
    override fun clearAll() {
        memory.clearAll()
        persist()
    }

    private fun persist() {
        val root = JSONObject()
        memory.all().forEach { record ->
            root.put(
                ResumePolicy.normalize(record.url),
                JSONObject()
                    .put("url", record.url)
                    .put("positionMs", record.positionMs)
                    .put("durationMs", record.durationMs)
                    .put("updatedAt", record.updatedAt)
            )
        }
        prefs.edit().putString(KEY, root.toString()).apply()
    }

    private fun readPersisted(): List<ResumeRecord> {
        val raw = prefs.getString(KEY, "{}") ?: "{}"
        return try {
            val root = JSONObject(raw)
            buildList {
                val keys = root.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val obj = root.getJSONObject(key)
                    add(
                        ResumeRecord(
                            url = obj.optString("url", key),
                            positionMs = obj.optLong("positionMs"),
                            durationMs = obj.optLong("durationMs"),
                            updatedAt = obj.optLong("updatedAt")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    companion object {
        private const val PREFS = "balecast_resume"
        private const val KEY = "items"
    }
}
