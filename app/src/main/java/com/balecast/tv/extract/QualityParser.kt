package com.balecast.tv.extract

data class QualityInfo(
    val width: Int = 0,
    val height: Int = 0,
    val bandwidth: Int = 0,
    val label: String = "",
    val measured: Boolean = false
) {
    companion object {
        fun labelOf(height: Int): String = labelOf(0, height)

        fun labelOf(width: Int, height: Int): String {
            return when (QualityTier.of(width, height)) {
                QualityTier.ABOVE_1080 -> if (width >= 3800 || height >= 2000) "4K" else "1440p"
                QualityTier.P1080 -> "1080p"
                QualityTier.P720 -> "720p"
                QualityTier.BELOW_720 -> if (height > 0) "${height}p" else if (width > 0) "${width}w" else ""
                QualityTier.UNKNOWN -> ""
            }
        }

        fun fromHints(height: Int, bandwidth: Int = 0): QualityInfo {
            val width = estimatedWidth(height)
            return QualityInfo(width, height, bandwidth, labelOf(width, height), measured = false)
        }

        fun estimatedWidth(height: Int): Int {
            return when {
                height >= 2000 -> 3840
                height >= 1400 -> 2560
                height >= 1000 -> 1920
                height >= 680 -> 1280
                height > 0 -> (height * 16) / 9
                else -> 0
            }
        }
    }
}

enum class QualityTier {
    P1080,
    ABOVE_1080,
    P720,
    BELOW_720,
    UNKNOWN;

    companion object {
        fun of(width: Int, height: Int): QualityTier {
            if (width <= 0 && height <= 0) return UNKNOWN
            if (width >= 2400 || height >= 1400) return ABOVE_1080
            if (width >= 1800 || height >= 1000) return P1080
            if (width >= 1200 || height >= 680) return P720
            return BELOW_720
        }
    }
}

object QualityParser {
    private val streamInf = Regex(
        """#EXT-X-STREAM-INF:([^\r\n]*)""",
        RegexOption.IGNORE_CASE
    )
    private val resolution = Regex("""RESOLUTION\s*=\s*(\d+)\s*x\s*(\d+)""", RegexOption.IGNORE_CASE)
    private val bandwidth = Regex("""(?:AVERAGE-)?BANDWIDTH\s*=\s*(\d+)""", RegexOption.IGNORE_CASE)
    private val hint2160 = Regex("""(?:^|[^0-9a-z])(2160p?|4k|uhd)(?:[^0-9a-z]|$)""", RegexOption.IGNORE_CASE)
    private val hint1440 = Regex("""(?:^|[^0-9a-z])(1440p?|2k)(?:[^0-9a-z]|$)""", RegexOption.IGNORE_CASE)
    private val hint1080 = Regex("""(?:^|[^0-9a-z])(1080p?|2000k)(?:[^0-9a-z]|$)""", RegexOption.IGNORE_CASE)
    private val hint720 = Regex("""(?:^|[^0-9a-z])(720p?|1000k)(?:[^0-9a-z]|$)""", RegexOption.IGNORE_CASE)
    private val hint480 = Regex("""(?:^|[^0-9a-z])(480p?|600k)(?:[^0-9a-z]|$)""", RegexOption.IGNORE_CASE)
    private val hint360 = Regex("""(?:^|[^0-9a-z])(360p?)(?:[^0-9a-z]|$)""", RegexOption.IGNORE_CASE)
    private val pathBandwidth = Regex("""(\d{3,5})k""", RegexOption.IGNORE_CASE)

    fun parse(playlistOrUrl: String, streamUrl: String = ""): QualityInfo {
        val variants = parseVariants(playlistOrUrl, streamUrl)
        if (variants.isNotEmpty()) {
            return variants.maxWith(variantComparator)
        }
        val dims = dimensionsFromResolution(playlistOrUrl)
        val hintHeight = heightFromHints("$playlistOrUrl $streamUrl")
        val height = maxOf(dims.second, hintHeight)
        val width = if (dims.first > 0 && dims.second >= hintHeight) dims.first else QualityInfo.estimatedWidth(height)
        val bw = bandwidthFrom(playlistOrUrl).takeIf { it > 0 } ?: bandwidthFromHints("$playlistOrUrl $streamUrl")
        return QualityInfo(width, height, bw, QualityInfo.labelOf(width, height), measured = false)
    }

    fun parseVariants(playlist: String, playlistUrl: String = ""): List<QualityInfo> {
        if (!playlist.contains("#EXT-X-STREAM-INF", ignoreCase = true)) return emptyList()
        val lines = playlist.lines()
        val result = ArrayList<QualityInfo>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            val match = streamInf.find(line)
            if (match != null) {
                val attrs = match.groupValues[1]
                var uri = ""
                var j = i + 1
                while (j < lines.size) {
                    val next = lines[j].trim()
                    if (next.isNotEmpty() && !next.startsWith("#")) {
                        uri = next
                        break
                    }
                    j++
                }
                val resolved = resolveUri(playlistUrl, uri)
                val dims = dimensionsFromResolution(attrs)
                val hintHeight = heightFromHints("$attrs $uri $resolved")
                val height = maxOf(dims.second, hintHeight)
                val width = if (dims.first > 0 && dims.second >= hintHeight) dims.first else QualityInfo.estimatedWidth(height)
                val bw = bandwidthFrom(attrs).takeIf { it > 0 } ?: bandwidthFromHints("$uri $resolved")
                result.add(QualityInfo(width, height, bw, QualityInfo.labelOf(width, height), measured = false))
                i = if (uri.isNotEmpty()) j else i
            }
            i++
        }
        return result
    }

    fun heightFromHints(text: String): Int {
        val value = text.lowercase()
        return when {
            hint2160.containsMatchIn(value) -> 2160
            hint1440.containsMatchIn(value) -> 1440
            hint1080.containsMatchIn(value) -> 1080
            hint720.containsMatchIn(value) -> 720
            hint480.containsMatchIn(value) -> 480
            hint360.containsMatchIn(value) -> 360
            else -> 0
        }
    }

    fun heightFromResolution(text: String): Int = dimensionsFromResolution(text).second

    fun dimensionsFromResolution(text: String): Pair<Int, Int> {
        val match = resolution.find(text) ?: return 0 to 0
        val width = match.groupValues[1].toIntOrNull() ?: 0
        val height = match.groupValues[2].toIntOrNull() ?: 0
        return width to height
    }

    fun resolveUri(base: String, uri: String): String {
        if (uri.isBlank() || base.isBlank()) return uri
        if (uri.startsWith("http://", true) || uri.startsWith("https://", true)) return uri
        return try {
            java.net.URI(base).resolve(uri).toString()
        } catch (_: Exception) {
            uri
        }
    }

    private fun bandwidthFrom(text: String): Int {
        return bandwidth.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    }

    private fun bandwidthFromHints(text: String): Int {
        val match = pathBandwidth.find(text) ?: return 0
        val kbps = match.groupValues[1].toIntOrNull() ?: return 0
        return kbps * 1000
    }

    private val variantComparator = Comparator<QualityInfo> { left, right ->
        SourceRanker.compareQuality(left.width, left.height, left.bandwidth, right.width, right.height, right.bandwidth)
    }
}
