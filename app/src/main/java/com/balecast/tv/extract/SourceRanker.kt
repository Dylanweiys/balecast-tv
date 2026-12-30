package com.balecast.tv.extract

import com.balecast.tv.server.SourceItem

object SourceRanker {
    const val TIER_1080 = 1
    const val TIER_ABOVE_1080 = 2
    const val TIER_720 = 3
    const val TIER_OTHER = 4
    const val TIER_UNPLAYABLE = 5

    fun tier(playable: Boolean, height: Int): Int = tier(playable, 0, height)

    fun tier(playable: Boolean, width: Int, height: Int): Int {
        if (!playable) return TIER_UNPLAYABLE
        return when (QualityTier.of(width, height)) {
            QualityTier.P1080 -> TIER_1080
            QualityTier.ABOVE_1080 -> TIER_ABOVE_1080
            QualityTier.P720 -> TIER_720
            QualityTier.BELOW_720, QualityTier.UNKNOWN -> TIER_OTHER
        }
    }

    fun tier(source: SourceItem): Int = tier(source.playable, source.width, source.height)

    fun compareQuality(
        leftWidth: Int,
        leftHeight: Int,
        leftBandwidth: Int,
        rightWidth: Int,
        rightHeight: Int,
        rightBandwidth: Int
    ): Int {
        val leftTier = tier(true, leftWidth, leftHeight)
        val rightTier = tier(true, rightWidth, rightHeight)
        if (leftTier != rightTier) return rightTier - leftTier
        if (leftTier == TIER_ABOVE_1080) {
            val leftPixels = leftWidth * leftHeight
            val rightPixels = rightWidth * rightHeight
            if (leftPixels != rightPixels) return leftPixels - rightPixels
        }
        if (leftBandwidth != rightBandwidth) return leftBandwidth - rightBandwidth
        return (leftWidth * leftHeight) - (rightWidth * rightHeight)
    }

    fun compareQuality(leftHeight: Int, leftBandwidth: Int, rightHeight: Int, rightBandwidth: Int): Int {
        return compareQuality(
            QualityInfo.estimatedWidth(leftHeight),
            leftHeight,
            leftBandwidth,
            QualityInfo.estimatedWidth(rightHeight),
            rightHeight,
            rightBandwidth
        )
    }

    fun compare(left: SourceItem, right: SourceItem): Int {
        val leftTier = tier(left)
        val rightTier = tier(right)
        if (leftTier != rightTier) return rightTier - leftTier
        if (!left.playable && !right.playable) {
            return originalBias(left, right)
        }
        if (leftTier == TIER_ABOVE_1080) {
            val leftPixels = left.width * left.height
            val rightPixels = right.width * right.height
            if (leftPixels != rightPixels) return leftPixels - rightPixels
        }
        if (left.bandwidth != right.bandwidth) return left.bandwidth - right.bandwidth
        if (left.height != right.height) return left.height - right.height
        return originalBias(left, right)
    }

    fun ranked(sources: List<SourceItem>): List<SourceItem> {
        return sources.sortedWith { a, b -> -compare(a, b) }
    }

    fun selectBest(sources: List<SourceItem>): SourceItem? {
        return ranked(sources).firstOrNull { it.playable }
    }

    fun displayQuality(source: SourceItem): String {
        if (!source.playable) return source.quality.ifBlank { "不可用" }
        if (source.width > 0 || source.height > 0) {
            val label = QualityInfo.labelOf(source.width, source.height)
            if (label.isNotBlank()) return label
        }
        val quality = source.quality.trim()
        return if (isPlaceholderQuality(quality)) "" else quality
    }

    fun isPlaceholderQuality(quality: String): Boolean {
        val value = quality.trim()
        if (value.isBlank()) return true
        return value.equals("可播放", ignoreCase = true) ||
            value.equals("Playable", ignoreCase = true) ||
            value.equals("再生可能", ignoreCase = true) ||
            value.equals("재생 가능", ignoreCase = true) ||
            value.equals("Reproducible", ignoreCase = true)
    }

    fun playableVisible(sources: List<SourceItem>): List<SourceItem> {
        return ranked(sources.filter { it.playable }).map { source ->
            source.copy(quality = displayQuality(source))
        }
    }

    private fun originalBias(left: SourceItem, right: SourceItem): Int {
        return when {
            left.original && !right.original -> 1
            right.original && !left.original -> -1
            else -> 0
        }
    }
}
