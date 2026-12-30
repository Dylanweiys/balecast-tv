package com.balecast.tv.extract

import com.balecast.tv.sniff.StreamClassifier
import java.net.URI
import java.util.Locale

data class M3u8FilterResult(
    val playlist: String,
    val adsRemoved: Boolean,
    val rewritten: Boolean
)

object M3u8AdFilter {
    const val MAX_AD_BLOCK_SECONDS = 35.0
    private val tagUri = Regex("""URI="([^"]+)"""", RegexOption.IGNORE_CASE)

    fun filter(playlist: String, playlistUrl: String): M3u8FilterResult {
        val trimmed = playlist.trimStart()
        if (!trimmed.startsWith("#EXTM3U")) {
            return M3u8FilterResult(playlist, adsRemoved = false, rewritten = false)
        }
        if (isMasterPlaylist(playlist)) {
            val rewritten = rewriteUris(playlist, playlistUrl)
            return M3u8FilterResult(rewritten, adsRemoved = false, rewritten = rewritten != playlist)
        }
        val rewritten = rewriteUris(playlist, playlistUrl)
        if (!playlist.contains("#EXT-X-DISCONTINUITY")) {
            return M3u8FilterResult(rewritten, adsRemoved = false, rewritten = rewritten != playlist)
        }
        val groups = splitGroups(rewritten)
        if (groups.size < 2) {
            return M3u8FilterResult(rewritten, adsRemoved = false, rewritten = rewritten != playlist)
        }
        val adIndexes = identifyAdGroups(groups)
        if (adIndexes.isEmpty()) {
            return M3u8FilterResult(rewritten, adsRemoved = false, rewritten = rewritten != playlist)
        }
        val kept = groups.filterIndexed { index, _ -> index !in adIndexes }
        if (kept.isEmpty() || kept.all { it.segments.isEmpty() }) {
            return M3u8FilterResult(rewritten, adsRemoved = false, rewritten = rewritten != playlist)
        }
        val originalDuration = groups.sumOf { it.duration }
        val keptDuration = kept.sumOf { it.duration }
        if (originalDuration > 0.0 && keptDuration < originalDuration * 0.5) {
            return M3u8FilterResult(rewritten, adsRemoved = false, rewritten = rewritten != playlist)
        }
        val cleaned = render(kept, rewritten)
        return M3u8FilterResult(cleaned, adsRemoved = true, rewritten = true)
    }

    fun isMasterPlaylist(playlist: String): Boolean {
        return playlist.contains("#EXT-X-STREAM-INF", ignoreCase = true)
    }

    private fun identifyAdGroups(groups: List<SegmentGroup>): Set<Int> {
        val durations = groups.map { it.duration }
        val majorityHost = majorityKey(groups.map { it.primaryHost to it.duration })
        val majorityPrefix = majorityKey(groups.map { it.primaryPrefix to it.duration })
        val ads = LinkedHashSet<Int>()
        groups.forEachIndexed { index, group ->
            if (group.duration <= 0.0 || group.duration >= MAX_AD_BLOCK_SECONDS) return@forEachIndexed
            val hostMinority = group.primaryHost.isNotBlank() &&
                majorityHost.isNotBlank() &&
                group.primaryHost != majorityHost
            val prefixMinority = group.primaryPrefix.isNotBlank() &&
                majorityPrefix.isNotBlank() &&
                group.primaryPrefix != majorityPrefix
            if (!hostMinority && !prefixMinority) return@forEachIndexed
            val isolatedShort = isSurroundedByContent(index, groups)
            val differentFromNeighbors = neighborsDiffer(index, groups)
            if (isolatedShort || differentFromNeighbors || isEdgeAd(index, groups)) {
                ads.add(index)
            }
        }
        if (ads.isEmpty()) return emptySet()
        val remainingHosts = groups.filterIndexed { index, _ -> index !in ads }.map { it.primaryHost }.filter { it.isNotBlank() }.toSet()
        if (remainingHosts.size > 1 && ads.size >= groups.size - 1) return emptySet()
        val keptDuration = durations.filterIndexed { index, _ -> index !in ads }.sum()
        val removedDuration = durations.filterIndexed { index, _ -> index in ads }.sum()
        if (keptDuration <= removedDuration) return emptySet()
        return ads
    }

    private fun isSurroundedByContent(index: Int, groups: List<SegmentGroup>): Boolean {
        if (index <= 0 || index >= groups.lastIndex) return false
        return groups[index - 1].duration >= MAX_AD_BLOCK_SECONDS / 2 &&
            groups[index + 1].duration >= MAX_AD_BLOCK_SECONDS / 2
    }

    private fun isEdgeAd(index: Int, groups: List<SegmentGroup>): Boolean {
        return index == 0 || index == groups.lastIndex
    }

    private fun neighborsDiffer(index: Int, groups: List<SegmentGroup>): Boolean {
        val current = groups[index]
        val prev = groups.getOrNull(index - 1)
        val next = groups.getOrNull(index + 1)
        val prevDiff = prev != null && (prev.primaryHost != current.primaryHost || prev.primaryPrefix != current.primaryPrefix)
        val nextDiff = next != null && (next.primaryHost != current.primaryHost || next.primaryPrefix != current.primaryPrefix)
        return prevDiff || nextDiff
    }

    private fun majorityKey(pairs: List<Pair<String, Double>>): String {
        return pairs.filter { it.first.isNotBlank() }
            .groupBy { it.first }
            .maxByOrNull { entry -> entry.value.sumOf { it.second } }
            ?.key
            .orEmpty()
    }

    private fun splitGroups(playlist: String): List<SegmentGroup> {
        val groups = ArrayList<SegmentGroup>()
        var current = SegmentGroup()
        var pendingDuration = 0.0
        playlist.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.startsWith("#EXT-X-DISCONTINUITY") && !line.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE")) {
                if (current.segments.isNotEmpty() || current.headerLines.isNotEmpty()) {
                    groups.add(current)
                }
                current = SegmentGroup()
                pendingDuration = 0.0
                return@forEach
            }
            if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                pendingDuration = line.substringAfter(':').substringBefore(',').toDoubleOrNull() ?: 0.0
                current.pendingTags.add(raw)
                return@forEach
            }
            if (line.isNotEmpty() && !line.startsWith("#")) {
                current.segments.add(MediaSegment(line, pendingDuration, current.pendingTags.toList()))
                current.pendingTags.clear()
                pendingDuration = 0.0
                return@forEach
            }
            if (current.segments.isEmpty()) {
                current.headerLines.add(raw)
            } else {
                current.pendingTags.add(raw)
            }
        }
        if (current.segments.isNotEmpty() || current.headerLines.isNotEmpty()) {
            groups.add(current)
        }
        return groups.filter { it.segments.isNotEmpty() }
    }

    private fun render(groups: List<SegmentGroup>, original: String): String {
        val header = original.lineSequence()
            .takeWhile { line ->
                val trimmed = line.trim()
                trimmed.isEmpty() ||
                    (trimmed.startsWith("#") &&
                        !trimmed.startsWith("#EXTINF", true) &&
                        !trimmed.startsWith("#EXT-X-DISCONTINUITY"))
            }
            .filterNot { it.trim().startsWith("#EXT-X-DISCONTINUITY") }
            .toList()
        return buildString {
            header.forEach { append(it).append('\n') }
            groups.forEachIndexed { index, group ->
                if (index > 0) append("#EXT-X-DISCONTINUITY\n")
                group.segments.forEach { segment ->
                    segment.tags.forEach { append(it).append('\n') }
                    append(segment.uri).append('\n')
                }
            }
            if (original.contains("#EXT-X-ENDLIST")) append("#EXT-X-ENDLIST\n")
        }
    }

    fun rewriteUris(playlist: String, playlistUrl: String): String {
        return playlist.lineSequence().joinToString("\n") { raw ->
            val line = raw.trim()
            when {
                line.startsWith("#EXT-X-KEY", true) || line.startsWith("#EXT-X-MAP", true) ||
                    line.startsWith("#EXT-X-MEDIA", true) -> rewriteTagUri(raw, playlistUrl)
                line.isNotEmpty() && !line.startsWith("#") -> absolutize(line, playlistUrl)
                else -> raw
            }
        }.let { text -> if (playlist.endsWith("\n")) "$text\n" else text }
    }

    private fun rewriteTagUri(line: String, playlistUrl: String): String {
        return tagUri.replace(line) { match ->
            """URI="${absolutize(match.groupValues[1], playlistUrl)}""""
        }
    }

    fun absolutize(uri: String, playlistUrl: String): String {
        val trimmed = uri.trim()
        if (StreamClassifier.isHttpUrl(trimmed) || playlistUrl.isBlank()) return trimmed
        return try {
            URI(playlistUrl).resolve(trimmed).toString()
        } catch (_: Exception) {
            trimmed
        }
    }

    private class SegmentGroup(
        val headerLines: MutableList<String> = mutableListOf(),
        val pendingTags: MutableList<String> = mutableListOf(),
        val segments: MutableList<MediaSegment> = mutableListOf()
    ) {
        val duration: Double get() = segments.sumOf { it.duration }
        val primaryHost: String
            get() = segments.map { StreamClassifier.hostOf(it.uri) }
                .filter { it.isNotBlank() }
                .groupingBy { it }
                .eachCount()
                .maxByOrNull { it.value }
                ?.key
                .orEmpty()
        val primaryPrefix: String
            get() = segments.map { pathPrefix(it.uri) }
                .filter { it.isNotBlank() }
                .groupingBy { it }
                .eachCount()
                .maxByOrNull { it.value }
                ?.key
                .orEmpty()
    }

    private data class MediaSegment(
        val uri: String,
        val duration: Double,
        val tags: List<String>
    )

    private fun pathPrefix(url: String): String {
        return try {
            val path = URI(url).path.orEmpty().lowercase(Locale.US)
            val parts = path.split('/').filter { it.isNotBlank() }
            val dirs = if (parts.isNotEmpty()) parts.dropLast(1) else emptyList()
            dirs.take(2).joinToString("/")
        } catch (_: Exception) {
            ""
        }
    }
}
