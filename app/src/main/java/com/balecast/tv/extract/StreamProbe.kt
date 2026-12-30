package com.balecast.tv.extract

import android.util.Log
import com.balecast.tv.net.ConscryptSupport
import com.balecast.tv.net.HttpClients
import com.balecast.tv.net.ResolveSession
import com.balecast.tv.net.TlsLog
import com.balecast.tv.sniff.StreamClassifier
import okhttp3.OkHttpClient
import okhttp3.Request
import java.nio.charset.StandardCharsets

data class ProbeResult(
    val playable: Boolean,
    val quality: QualityInfo = QualityInfo(),
    val detail: String = "",
    val body: String = ""
)

fun interface StreamProber {
    fun probe(streamUrl: String, referer: String): ProbeResult
}

interface HeaderAwareStreamProber {
    fun probeHeaders(streamUrl: String, headers: PlaybackHeaders): ProbeResult
}

fun StreamProber.probeWithHeaders(streamUrl: String, headers: PlaybackHeaders): ProbeResult {
    return if (this is HeaderAwareStreamProber) {
        probeHeaders(streamUrl, headers)
    } else {
        probe(streamUrl, headers.referer.ifBlank { streamUrl })
    }
}

class StreamProbe(
    client: OkHttpClient? = null
) : StreamProber, HeaderAwareStreamProber {
    private val client: OkHttpClient by lazy { client ?: HttpClients.probe() }
    override fun probe(streamUrl: String, referer: String): ProbeResult {
        return probeHeaders(streamUrl, PlaybackHeaders(referer = referer))
    }

    override fun probeHeaders(streamUrl: String, headers: PlaybackHeaders): ProbeResult {
        return probeHeaders(streamUrl, headers, rejectTinyProgressive = true)
    }

    fun probeHeaders(
        streamUrl: String,
        headers: PlaybackHeaders,
        rejectTinyProgressive: Boolean
    ): ProbeResult {
        val playlist = fetchBytes(streamUrl, headers, PLAYLIST_BYTES) ?: return ProbeResult(false, detail = "探测失败")
        val totalBytes = totalBytesOf(
            contentRange = playlist.contentRange,
            contentLength = playlist.contentLength,
            code = playlist.code,
            receivedBytes = playlist.bytes.size,
            requestedBytes = PLAYLIST_BYTES
        )
        val evaluated = evaluate(
            playlist.code,
            playlist.contentType,
            playlist.bodyText,
            streamUrl,
            totalBytes = totalBytes,
            rejectTinyProgressive = rejectTinyProgressive
        )
        if (!evaluated.playable) return evaluated
        // Startup uses playlist/header quality so playback can begin immediately.
        // Real dimensions are confirmed later from ExoPlayer's first decoded frame.
        return evaluated
    }

    private fun fetchBytes(url: String, headers: PlaybackHeaders, maxBytes: Int): FetchedBytes? {
        val ranged = fetchOnce(url, headers, maxBytes, ranged = true)
        if (ranged != null && (ranged.code == 200 || ranged.code == 206) && ranged.bytes.isNotEmpty()) {
            return ranged
        }
        return fetchOnce(url, headers, maxBytes, ranged = false) ?: ranged
    }

    private fun readLimited(input: java.io.InputStream?, maxBytes: Int): ByteArray {
        if (input == null) return ByteArray(0)
        val out = java.io.ByteArrayOutputStream(maxBytes.coerceAtMost(32 * 1024))
        val buf = ByteArray(16 * 1024)
        var remaining = maxBytes
        while (remaining > 0) {
            val read = input.read(buf, 0, minOf(buf.size, remaining))
            if (read <= 0) break
            out.write(buf, 0, read)
            remaining -= read
        }
        return out.toByteArray()
    }

    private fun probeReferer(url: String, referer: String): String {
        return com.balecast.tv.net.SiteHttpPolicies.probeReferer(url, referer)
    }

    private fun fetchOnce(url: String, headers: PlaybackHeaders, maxBytes: Int, ranged: Boolean): FetchedBytes? {
        val builder = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", headers.userAgent.ifBlank { HttpClients.CHROME_MOBILE_UA })
            .header("Accept", "*/*")
            .header("Referer", probeReferer(url, headers.referer))
        if (headers.origin.isNotBlank()) builder.header("Origin", headers.origin)
        if (headers.cookie.isNotBlank()) builder.header("Cookie", headers.cookie)
        com.balecast.tv.net.SiteHttpPolicies.apply(builder, url)
        if (ranged) builder.header("Range", "bytes=0-${maxBytes - 1}")
        return try {
            ResolveSession.execute(client, builder.build()).use { response ->
                val limited = readLimited(response.body?.byteStream(), maxBytes)
                Log.d(ConscryptSupport.TAG, "Probe HTTP ${response.code} $url")
                FetchedBytes(
                    code = response.code,
                    contentType = response.header("Content-Type"),
                    bytes = limited,
                    bodyText = if (maxBytes <= PLAYLIST_BYTES) String(limited, StandardCharsets.UTF_8) else "",
                    contentLength = response.header("Content-Length")?.toLongOrNull()
                        ?: response.body?.contentLength()?.takeIf { it >= 0L },
                    contentRange = response.header("Content-Range")
                )
            }
        } catch (e: Exception) {
            Log.e(ConscryptSupport.TAG, "Probe failure $url :: ${TlsLog.exceptionChain(e)}")
            null
        }
    }

    companion object {
        private const val PLAYLIST_BYTES = 128 * 1024
        const val MIN_FEATURE_BYTES = 1_048_576L
        private val streamInf = Regex("""#EXT-X-STREAM-INF:([^\r\n]*)""", RegexOption.IGNORE_CASE)
        private val contentRangeTotalPattern = Regex("""/(\d+)\s*$""")

        fun evaluate(
            code: Int,
            contentType: String?,
            body: String,
            streamUrl: String,
            totalBytes: Long? = null,
            rejectTinyProgressive: Boolean = true
        ): ProbeResult {
            if (code != 200 && code != 206) {
                return ProbeResult(false, detail = "HTTP $code")
            }
            val trimmed = body.trimStart()
            val mime = contentType.orEmpty().lowercase()
            val looksHtml = trimmed.startsWith("<") || mime.contains("text/html")
            val hls = trimmed.startsWith("#EXTM3U") || StreamClassifier.looksLikeHls(streamUrl) && trimmed.contains("#EXT")
            if (hls && trimmed.contains("#EXTM3U")) {
                val quality = QualityParser.parse(body, streamUrl)
                return ProbeResult(true, quality, "hls", body)
            }
            val dash = trimmed.contains("<MPD", ignoreCase = true) ||
                mime.contains("dash+xml") ||
                StreamClassifier.looksLikeDash(streamUrl)
            if (dash && (trimmed.contains("<MPD", ignoreCase = true) || mime.contains("dash") || StreamClassifier.looksLikeDash(streamUrl))) {
                val quality = QualityParser.parse(body, streamUrl)
                return ProbeResult(true, quality, "dash", body)
            }
            if (looksHtml) {
                return ProbeResult(false, detail = "返回了网页而不是视频流")
            }
            if (rejectTinyProgressive && isTinyProgressive(streamUrl, totalBytes, trimmed, mime)) {
                return ProbeResult(false, detail = "文件过小，疑似探测片")
            }
            val videoMime = mime.startsWith("video/") || mime.contains("mp4") || mime.contains("octet-stream")
            val progressive = StreamClassifier.looksLikeProgressive(streamUrl) || body.contains("ftyp")
            if (videoMime || progressive) {
                val quality = QualityParser.parse(streamUrl, streamUrl)
                return ProbeResult(true, quality, "video", body)
            }
            if (StreamClassifier.looksLikeHls(streamUrl) && trimmed.contains("#EXTM3U")) {
                val quality = QualityParser.parse(body, streamUrl)
                return ProbeResult(true, quality, "hls", body)
            }
            return ProbeResult(false, detail = "无法识别的播放内容")
        }

        fun bestVariantUri(playlist: String, playlistUrl: String): String? {
            val lines = playlist.lines()
            var bestUri: String? = null
            var bestQuality = QualityInfo()
            var i = 0
            while (i < lines.size) {
                val match = streamInf.find(lines[i].trim())
                if (match != null) {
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
                    if (uri.isNotBlank()) {
                        val resolved = QualityParser.resolveUri(playlistUrl, uri)
                        val quality = QualityParser.parse("${match.value}\n$uri", resolved)
                        if (bestUri == null || SourceRanker.compareQuality(
                                quality.width, quality.height, quality.bandwidth,
                                bestQuality.width, bestQuality.height, bestQuality.bandwidth
                            ) > 0
                        ) {
                            bestUri = resolved
                            bestQuality = quality
                        }
                    }
                    i = if (uri.isNotEmpty()) j else i
                }
                i++
            }
            return bestUri
        }

        fun totalBytesOf(
            contentRange: String?,
            contentLength: Long?,
            code: Int,
            receivedBytes: Int = 0,
            requestedBytes: Int = PLAYLIST_BYTES
        ): Long? {
            contentRangeTotal(contentRange)?.let { return it }
            if (code == 200 && contentLength != null && contentLength >= 0L) return contentLength
            if (code == 206 && contentLength != null && contentLength >= 0L) {
                if (contentLength >= MIN_FEATURE_BYTES) return contentLength
                if (receivedBytes in 1 until requestedBytes && contentLength == receivedBytes.toLong()) {
                    return contentLength
                }
            }
            if (code == 200 && receivedBytes > 0 && requestedBytes > 0 && receivedBytes < requestedBytes) {
                return receivedBytes.toLong()
            }
            return null
        }

        fun contentRangeTotal(contentRange: String?): Long? {
            val raw = contentRange?.trim().orEmpty()
            if (raw.isEmpty()) return null
            val match = contentRangeTotalPattern.find(raw) ?: return null
            return match.groupValues[1].toLongOrNull()
        }

        private fun isTinyProgressive(
            streamUrl: String,
            totalBytes: Long?,
            body: String,
            mime: String
        ): Boolean {
            if (totalBytes == null || totalBytes >= MIN_FEATURE_BYTES) return false
            if (StreamClassifier.looksLikeHls(streamUrl) || StreamClassifier.looksLikeDash(streamUrl)) return false
            val progressive = StreamClassifier.looksLikeProgressive(streamUrl) ||
                body.contains("ftyp") ||
                mime.startsWith("video/") ||
                mime.contains("mp4")
            return progressive
        }
    }
}

private data class FetchedBytes(
    val code: Int,
    val contentType: String?,
    val bytes: ByteArray,
    val bodyText: String,
    val contentLength: Long? = null,
    val contentRange: String? = null
)
