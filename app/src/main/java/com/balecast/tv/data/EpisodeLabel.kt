package com.balecast.tv.data

import com.balecast.tv.extract.SeriesKeys

object EpisodeLabel {
    private val pureDigits = Regex("""^\d+$""")
    private val vodSlug = Regex("""(?:^|/)vod/(\d+)(?:\.html?)?$""", RegexOption.IGNORE_CASE)
    private val trailingDigits = Regex("""(\d+)(?:\.html?)?$""")

    fun sanitize(label: String, url: String = ""): String {
        val trimmed = label.trim()
        if (trimmed.isBlank()) return ""
        if (isCorruptVideoId(trimmed, url)) return inferFromUrl(url)
        return trimmed
    }

    fun heal(label: String, url: String): String {
        val trimmed = label.trim()
        if (trimmed.isBlank()) return ""
        if (!isCorruptVideoId(trimmed, url)) return trimmed
        return inferFromUrl(url)
    }

    fun inferFromUrl(url: String): String {
        val path = SeriesKeys.pathOf(url).ifBlank { url }
        if (vodSlug.containsMatchIn(path)) return ""
        val digits = trailingDigits.find(path)?.groupValues?.getOrNull(1).orEmpty()
        if (digits.isBlank() || digits.length >= 5) return ""
        return digits.trimStart('0').ifBlank { "0" }.let { number ->
            if (digits.length >= 2) digits else number
        }
    }

    fun isCorruptVideoId(label: String, url: String = ""): Boolean {
        val trimmed = label.trim()
        if (!pureDigits.matches(trimmed)) return false
        if (trimmed.length >= 5) return true
        val path = SeriesKeys.pathOf(url)
        return vodSlug.containsMatchIn(path) && path.contains(trimmed)
    }
}
