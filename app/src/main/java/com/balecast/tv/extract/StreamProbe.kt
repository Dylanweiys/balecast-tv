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

class StreamProbe(
    client: OkHttpClient? = null,
    private val dimensionReader: DimensionReader = MediaExtractorDimensionReader()
) : StreamProber {
    private val client: OkHttpClient by lazy { client ?: HttpClients.probe() }
    override fun probe(streamUrl: String, referer: String): ProbeResult {
        val playlist = fetchBytes(streamUrl, referer, PLAYLIST_BYTES) ?: return ProbeResult(false, detail = "探测失败")
        val evaluated = evaluate(playlist.code, playlist.contentType, playlist.bodyText, streamUrl)
        if (!evaluated.playable) return evaluated
        // Startup uses playlist/header quality so playback can begin immediately.
        // Real dimensions are confirmed later from ExoPlayer's first decoded frame.
        return evaluated
    }

    private fun measureRealQuality(
        streamUrl: String,
        referer: String,
        first: FetchedBytes,
        fallback: QualityInfo
    ): QualityInfo {
        return try {
            val sample = when {
                first.bodyText.trimStart().contains("#EXTM3U") -> fetchHlsSample(streamUrl, referer, first.bodyText)
                else -> fetchBytes(streamUrl, referer, SAMPLE_BYTES)?.bytes ?: first.bytes
            } ?: return fallback
            val dims = dimensionReader.read(sample) ?: return fallback
            QualityInfo(
                width = dims.first,
                height = dims.second,
                bandwidth = fallback.bandwidth,
                label = QualityInfo.labelOf(dims.first, dims.second),
                measured = true
            )
        } catch (e: Exception) {
            Log.d(ConscryptSupport.TAG, "Real dimension probe fallback $streamUrl :: ${e.javaClass.simpleName}")
            fallback
        }
    }

    private fun fetchHlsSample(streamUrl: String, referer: String, playlist: String): ByteArray? {
        var mediaUrl = streamUrl
        var mediaText = playlist
        if (playlist.contains("#EXT-X-STREAM-INF", ignoreCase = true)) {
            val variant = bestVariantUri(playlist, streamUrl) ?: return null
            val media = fetchBytes(variant, referer, PLAYLIST_BYTES) ?: return null
            if (media.code != 200 && media.code != 206) return null
            mediaUrl = variant
            mediaText = media.bodyText
        }
        val initUri = mapUri(mediaText)?.let { QualityParser.resolveUri(mediaUrl, it) }
        val segmentUri = firstSegmentUri(mediaText)?.let { QualityParser.resolveUri(mediaUrl, it) } ?: return null
        val hasInit = !initUri.isNullOrBlank()
        val segmentBudget = if (hasInit) SAMPLE_BYTES - INIT_BYTES else SAMPLE_BYTES
        val segment = fetchBytes(segmentUri, referer, segmentBudget) ?: return null
        if (segment.code != 200 && segment.code != 206) return null
        if (!hasInit) return segment.bytes
        val init = fetchBytes(initUri!!, referer, INIT_BYTES)
        return if (init != null && (init.code == 200 || init.code == 206)) init.bytes + segment.bytes else segment.bytes
    }

    private fun fetchBytes(url: String, referer: String, maxBytes: Int): FetchedBytes? {
        val ranged = fetchOnce(url, referer, maxBytes, ranged = true)
        if (ranged != null && (ranged.code == 200 || ranged.code == 206) && ranged.bytes.isNotEmpty()) {
            return ranged
        }
        return fetchOnce(url, referer, maxBytes, ranged = false) ?: ranged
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

    private fun fetchOnce(url: String, referer: String, maxBytes: Int, ranged: Boolean): FetchedBytes? {
        val builder = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", HttpClients.CHROME_MOBILE_UA)
            .header("Accept", "*/*")
            .header("Referer", probeReferer(url, referer))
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
                    bodyText = if (maxBytes <= PLAYLIST_BYTES) String(limited, StandardCharsets.UTF_8) else ""
                )
            }
        } catch (e: Exception) {
            Log.e(ConscryptSupport.TAG, "Probe failure $url :: ${TlsLog.exceptionChain(e)}")
            null
        }
    }

    companion object {
        private const val PLAYLIST_BYTES = 128 * 1024
        private const val SAMPLE_BYTES = 384 * 1024
        private const val INIT_BYTES = 128 * 1024
        private val streamInf = Regex("""#EXT-X-STREAM-INF:([^\r\n]*)""", RegexOption.IGNORE_CASE)
        private val mapUri = Regex("""#EXT-X-MAP:[^\r\n]*URI="([^"]+)"""", RegexOption.IGNORE_CASE)

        fun evaluate(code: Int, contentType: String?, body: String, streamUrl: String): ProbeResult {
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
            if (looksHtml) {
                return ProbeResult(false, detail = "返回了网页而不是视频流")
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

        fun firstSegmentUri(playlist: String): String? {
            playlist.lineSequence().forEach { raw ->
                val line = raw.trim()
                if (line.isNotEmpty() && !line.startsWith("#")) return line
            }
            return null
        }

        fun mapUri(playlist: String): String? = mapUri.find(playlist)?.groupValues?.getOrNull(1)
    }
}

private data class FetchedBytes(
    val code: Int,
    val contentType: String?,
    val bytes: ByteArray,
    val bodyText: String
)
