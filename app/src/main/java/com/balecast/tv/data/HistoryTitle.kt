package com.balecast.tv.data

import com.balecast.tv.sniff.StreamClassifier
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

object HistoryTitle {
    fun resolve(webpageTitle: String?, url: String): String {
        return resolve(null, webpageTitle, url)
    }

    fun resolve(customTitle: String?, webpageTitle: String?, url: String): String {
        val custom = customTitle?.trim().orEmpty()
        if (custom.isNotBlank()) return custom
        val cleaned = webpageTitle?.trim().orEmpty()
        if (cleaned.isNotBlank() && !looksLikeUrl(cleaned, url)) return cleaned
        return fromUrl(url)
    }

    fun isBetter(candidate: String, current: String, url: String): Boolean {
        val next = candidate.trim()
        val prev = current.trim()
        if (next.isBlank()) return false
        if (prev.isBlank()) return true
        val nextIsUrl = looksLikeUrl(next, url)
        val prevIsUrl = looksLikeUrl(prev, url)
        if (!nextIsUrl && prevIsUrl) return true
        if (nextIsUrl && !prevIsUrl) return false
        return next != prev && next.length >= prev.length
    }

    fun fromUrl(url: String): String {
        val bvid = BV_ID.find(url)?.value
        if (!bvid.isNullOrBlank()) return "Bilibili $bvid"
        val ep = EP_ID.find(url)?.groupValues?.getOrNull(1)
        if (!ep.isNullOrBlank()) return "Bilibili ep$ep"
        val ss = SEASON_ID.find(url)?.groupValues?.getOrNull(1)
        if (!ss.isNullOrBlank()) return "Bilibili ss$ss"
        val segment = lastPathSegment(url)
        if (segment.isNotBlank() && !segment.equals("video", true) && !segment.equals("play", true)) {
            return segment
        }
        return StreamClassifier.hostOf(url).ifBlank { url }
    }

    fun looksLikeUrl(title: String, url: String): Boolean {
        val value = title.trim()
        if (value.isBlank()) return true
        if (value.equals(url, ignoreCase = true)) return true
        if (value.startsWith("http://", true) || value.startsWith("https://", true)) return true
        val host = StreamClassifier.hostOf(url)
        return host.isNotBlank() && value.equals(host, ignoreCase = true)
    }

    private val BV_ID = Regex("""BV[0-9A-Za-z]+""", RegexOption.IGNORE_CASE)
    private val EP_ID = Regex("""/bangumi/play/ep(\d+)""", RegexOption.IGNORE_CASE)
    private val SEASON_ID = Regex("""/bangumi/play/ss(\d+)""", RegexOption.IGNORE_CASE)

    private fun lastPathSegment(url: String): String {
        return try {
            val path = URI(url).path.orEmpty().trim('/')
            val raw = path.substringAfterLast('/')
            URLDecoder.decode(raw, StandardCharsets.UTF_8.name()).replace('-', ' ').replace('_', ' ').trim()
        } catch (_: Exception) {
            ""
        }
    }
}
