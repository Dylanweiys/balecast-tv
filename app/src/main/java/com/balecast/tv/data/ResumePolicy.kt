package com.balecast.tv.data

data class ResumeRecord(
    val url: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long
)

object ResumePolicy {
    const val MIN_STORE_MS = 5_000L
    const val END_REMAINING_MS = 15_000L
    const val END_PROGRESS = 0.96

    fun normalize(url: String): String {
        return url.trim().substringBefore('#').trimEnd('/').lowercase()
    }

    fun isFinished(positionMs: Long, durationMs: Long): Boolean {
        if (durationMs <= 0L) return false
        val remaining = durationMs - positionMs
        val progress = positionMs.toDouble() / durationMs.toDouble()
        return remaining < END_REMAINING_MS || progress >= END_PROGRESS
    }

    fun shouldStore(positionMs: Long, durationMs: Long): Boolean {
        if (positionMs < MIN_STORE_MS) return false
        if (isFinished(positionMs, durationMs)) return false
        return true
    }

    fun resumePosition(record: ResumeRecord?): Long? {
        if (record == null) return null
        if (!shouldStore(record.positionMs, record.durationMs)) return null
        return record.positionMs
    }
}

interface ResumeStore {
    fun get(url: String): ResumeRecord?
    fun save(url: String, positionMs: Long, durationMs: Long, nowMs: Long = System.currentTimeMillis())
    fun clear(url: String)
    fun clearAll()
}

class MemoryResumeStore : ResumeStore {
    private val records = LinkedHashMap<String, ResumeRecord>()

    @Synchronized
    override fun get(url: String): ResumeRecord? = records[ResumePolicy.normalize(url)]

    @Synchronized
    override fun save(url: String, positionMs: Long, durationMs: Long, nowMs: Long) {
        val key = ResumePolicy.normalize(url)
        if (key.isBlank()) return
        when {
            ResumePolicy.isFinished(positionMs, durationMs) -> records.remove(key)
            ResumePolicy.shouldStore(positionMs, durationMs) -> {
                records[key] = ResumeRecord(url.trim(), positionMs, durationMs, nowMs)
            }
            else -> Unit
        }
    }

    @Synchronized
    override fun clear(url: String) {
        records.remove(ResumePolicy.normalize(url))
    }

    @Synchronized
    override fun clearAll() {
        records.clear()
    }

    @Synchronized
    fun all(): List<ResumeRecord> = records.values.toList()

    @Synchronized
    fun replaceAll(items: List<ResumeRecord>) {
        records.clear()
        items.forEach { record ->
            if (ResumePolicy.resumePosition(record) != null) {
                records[ResumePolicy.normalize(record.url)] = record
            }
        }
    }
}

object HistoryOps {
    fun delete(items: List<com.balecast.tv.server.HistoryItem>, url: String): List<com.balecast.tv.server.HistoryItem> {
        return HistoryIndex.delete(items, url)
    }
}
