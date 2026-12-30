package com.balecast.tv.player

import android.content.Context
import com.balecast.tv.R
import com.balecast.tv.extract.QualityInfo
import com.balecast.tv.extract.SourceRanker
import com.balecast.tv.server.SourceItem

object SourceLabels {
    private val genericName = Regex(
        """^(?:线路|默认线路|source|fuente|ソース|소스)\s*(\d+)?$""",
        RegexOption.IGNORE_CASE
    )

    fun displayName(context: Context, rawName: String, index: Int): String {
        val trimmed = rawName.trim()
        val match = genericName.matchEntire(trimmed)
        if (trimmed.isBlank() || match != null || trimmed == "默认线路") {
            val number = match?.groupValues?.getOrNull(1)?.toIntOrNull() ?: (index + 1)
            return context.getString(R.string.player_source_numbered, number)
        }
        return trimmed
    }

    fun resolvedQuality(source: SourceItem): String {
        if (source.width > 0 || source.height > 0) {
            val measured = QualityInfo.labelOf(source.width, source.height)
            if (measured.isNotBlank()) return measured
        }
        val quality = source.quality.trim()
        if (quality.isNotBlank() && quality != "不可用" && !SourceRanker.isPlaceholderQuality(quality)) {
            return quality
        }
        return ""
    }

    fun formatPill(name: String, quality: String): String {
        val cleanQuality = quality.trim()
        return if (cleanQuality.isBlank() || SourceRanker.isPlaceholderQuality(cleanQuality)) {
            name
        } else {
            "$name · $cleanQuality"
        }
    }

    fun qualityLabel(context: Context, source: SourceItem): String {
        if (!source.playable && !source.current) {
            return context.getString(R.string.source_unavailable)
        }
        return resolvedQuality(source)
    }

    fun pill(context: Context, source: SourceItem, index: Int): String {
        return formatPill(displayName(context, source.name, index), qualityLabel(context, source))
    }

    fun currentPill(context: Context, sources: List<SourceItem>, sourceName: String, resolution: String): String {
        val index = sources.indexOfFirst { it.current }.let { if (it >= 0) it else 0 }
        val current = sources.getOrNull(index)
        val name = displayName(context, current?.name ?: sourceName, index)
        val quality = when {
            resolution.isNotBlank() && !SourceRanker.isPlaceholderQuality(resolution) -> resolution
            current != null -> qualityLabel(context, current)
            else -> ""
        }
        return formatPill(name, quality)
    }
}
