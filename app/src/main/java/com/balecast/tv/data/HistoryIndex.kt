package com.balecast.tv.data

import com.balecast.tv.extract.SeriesKeys
import com.balecast.tv.server.HistoryItem

data class HistoryWrite(
    val title: String,
    val url: String,
    val seriesKey: String = "",
    val seriesTitle: String = "",
    val episodeLabel: String = "",
    val relatedUrls: List<String> = emptyList(),
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playedAt: Long = System.currentTimeMillis(),
    val customTitle: Boolean = false
)

object HistoryIndex {
    const val MAX = 20

    fun migrate(items: List<HistoryItem>): List<HistoryItem> {
        val keyed = items.map { item ->
            val key = item.seriesKey.ifBlank { SeriesKeys.infer(item.url) }
            item.copy(
                seriesKey = key,
                episodeLabel = EpisodeLabel.heal(item.episodeLabel, item.url)
            )
        }
        val groups = LinkedHashMap<String, MutableList<HistoryItem>>()
        keyed.forEach { item ->
            val key = item.seriesKey.ifBlank { SeriesKeys.infer(item.url) }
            groups.getOrPut(key) { mutableListOf() }.add(item)
        }
        return groups.values.map { group -> mergeGroup(group) }
            .sortedByDescending { it.playedAt }
            .take(MAX)
    }

    fun upsert(existing: List<HistoryItem>, write: HistoryWrite): List<HistoryItem> {
        val migrated = migrate(existing)
        val incomingKey = write.seriesKey.ifBlank { SeriesKeys.infer(write.url) }
        val related = relatedSet(write.url, write.relatedUrls)
        val match = migrated.firstOrNull { item -> matches(item, write.url, incomingKey, related) }
        val mergedRelated = LinkedHashSet<String>()
        match?.relatedUrls?.forEach { mergedRelated.add(it) }
        match?.url?.let { mergedRelated.add(it) }
        related.forEach { mergedRelated.add(it) }
        val customTitle = when {
            write.customTitle && write.title.trim().isNotBlank() -> true
            match?.customTitle == true -> true
            else -> false
        }
        val title = pickTitle(write, match, customTitle)
        val episodeLabel = EpisodeLabel.sanitize(
            write.episodeLabel.ifBlank { match?.episodeLabel.orEmpty() },
            write.url
        )
        val positionMs = if (write.positionMs > 0L) write.positionMs else match?.positionMs ?: 0L
        val durationMs = if (write.durationMs > 0L) write.durationMs else match?.durationMs ?: 0L
        val nextItem = HistoryItem(
            title = title,
            url = write.url,
            playedAt = write.playedAt,
            positionMs = positionMs,
            durationMs = durationMs,
            seriesKey = incomingKey.ifBlank { match?.seriesKey.orEmpty() },
            episodeLabel = episodeLabel,
            relatedUrls = mergedRelated.filter { it.isNotBlank() }.distinct(),
            customTitle = customTitle
        )
        val next = ArrayList<HistoryItem>()
        next.add(nextItem)
        migrated.forEach { item ->
            if (match != null && sameEntry(item, match)) return@forEach
            if (matches(item, write.url, incomingKey, related)) return@forEach
            if (next.size < MAX) next.add(item)
        }
        return next
    }

    fun updateTitle(
        items: List<HistoryItem>,
        url: String,
        title: String,
        seriesTitle: String = "",
        episodeLabel: String = "",
        customTitle: Boolean = false
    ): List<HistoryItem> {
        if (title.isBlank() && seriesTitle.isBlank()) return items
        val key = SeriesKeys.infer(url)
        val related = setOf(SeriesKeys.normalizeUrl(url))
        return migrate(items).map { item ->
            if (!matches(item, url, key, related)) {
                item
            } else if (item.customTitle && !customTitle) {
                item.copy(episodeLabel = EpisodeLabel.sanitize(episodeLabel.ifBlank { item.episodeLabel }, item.url))
            } else {
                val nextCustom = customTitle || item.customTitle
                val nextLabel = EpisodeLabel.sanitize(episodeLabel.ifBlank { item.episodeLabel }, item.url)
                val nextTitle = pickTitle(
                    HistoryWrite(
                        title = title,
                        url = url,
                        seriesTitle = seriesTitle,
                        episodeLabel = nextLabel,
                        customTitle = nextCustom
                    ),
                    item,
                    nextCustom
                )
                item.copy(
                    title = nextTitle,
                    episodeLabel = nextLabel,
                    customTitle = nextCustom
                )
            }
        }
    }

    fun updateProgress(items: List<HistoryItem>, url: String, positionMs: Long, durationMs: Long): List<HistoryItem> {
        val key = SeriesKeys.infer(url)
        val related = setOf(SeriesKeys.normalizeUrl(url))
        return items.map { item ->
            if (matches(item, url, key, related)) {
                item.copy(
                    url = url.ifBlank { item.url },
                    positionMs = positionMs,
                    durationMs = durationMs
                )
            } else {
                item
            }
        }
    }

    fun delete(items: List<HistoryItem>, url: String): List<HistoryItem> {
        val migrated = migrate(items)
        val target = migrated.firstOrNull { item ->
            matches(item, url, SeriesKeys.infer(url), setOf(SeriesKeys.normalizeUrl(url)))
        } ?: return migrated.filter { ResumePolicy.normalize(it.url) != ResumePolicy.normalize(url) }
        return migrated.filterNot { sameEntry(it, target) }
    }

    private fun mergeGroup(group: List<HistoryItem>): HistoryItem {
        val newest = group.maxBy { it.playedAt }
        val custom = group.filter { it.customTitle && it.title.isNotBlank() }.maxByOrNull { it.playedAt }
        val title = if (custom != null) {
            custom.title
        } else {
            group.fold(newest.title) { best, item ->
                pickBetterTitle(item.title, best, newest.url, newest.episodeLabel)
            }
        }
        val related = LinkedHashSet<String>()
        group.forEach { item ->
            related.add(item.url)
            related.addAll(item.relatedUrls)
        }
        return newest.copy(
            title = title,
            seriesKey = newest.seriesKey.ifBlank { SeriesKeys.infer(newest.url) },
            relatedUrls = related.filter { it.isNotBlank() }.distinct(),
            customTitle = custom != null
        )
    }

    private fun matches(item: HistoryItem, url: String, seriesKey: String, related: Set<String>): Boolean {
        if (ResumePolicy.normalize(item.url) == ResumePolicy.normalize(url)) return true
        val itemKey = item.seriesKey.ifBlank { SeriesKeys.infer(item.url) }
        if (seriesKey.isNotBlank() && itemKey == seriesKey) return true
        val itemUrls = relatedSet(item.url, item.relatedUrls)
        return itemUrls.any { it in related }
    }

    private fun relatedSet(url: String, relatedUrls: List<String>): Set<String> {
        val out = LinkedHashSet<String>()
        if (url.isNotBlank()) out.add(SeriesKeys.normalizeUrl(url))
        relatedUrls.forEach { if (it.isNotBlank()) out.add(SeriesKeys.normalizeUrl(it)) }
        return out
    }

    private fun sameEntry(left: HistoryItem, right: HistoryItem): Boolean {
        if (left.seriesKey.isNotBlank() && left.seriesKey == right.seriesKey) return true
        return ResumePolicy.normalize(left.url) == ResumePolicy.normalize(right.url)
    }

    private fun pickTitle(write: HistoryWrite, previous: HistoryItem?, customTitle: Boolean): String {
        val incoming = write.title.trim()
        if (write.customTitle && incoming.isNotBlank()) return incoming
        if (customTitle && previous?.customTitle == true && previous.title.isNotBlank()) return previous.title
        val episode = write.episodeLabel.trim()
        val series = write.seriesTitle.trim()
        val previousTitle = previous?.title.orEmpty()
        val candidate = when {
            series.isNotBlank() && series != episode -> series
            incoming.isNotBlank() && incoming != episode -> incoming
            previousTitle.isNotBlank() -> previousTitle
            else -> HistoryTitle.resolve(incoming.ifBlank { series }, write.url)
        }
        return pickBetterTitle(candidate, previousTitle, write.url, episode)
    }

    private fun pickBetterTitle(candidate: String, current: String, url: String, episodeLabel: String): String {
        val next = candidate.trim()
        val prev = current.trim()
        if (next.isBlank()) return prev.ifBlank { HistoryTitle.fromUrl(url) }
        if (prev.isBlank()) return next
        if (episodeLabel.isNotBlank() && next == episodeLabel && prev != episodeLabel) return prev
        if (HistoryTitle.looksLikeUrl(next, url) && !HistoryTitle.looksLikeUrl(prev, url)) return prev
        if (!HistoryTitle.looksLikeUrl(next, url) && HistoryTitle.looksLikeUrl(prev, url)) return next
        return if (HistoryTitle.isBetter(next, prev, url)) next else prev
    }
}
