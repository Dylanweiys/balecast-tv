package com.balecast.tv.sniff

data class CapturedHeaders(
    val referer: String? = null,
    val origin: String? = null,
    val userAgent: String? = null,
    val cookie: String? = null
)

data class StreamCandidate(
    val url: String,
    val kind: StreamKind,
    val headers: CapturedHeaders = CapturedHeaders()
)

sealed class SnifferDecision {
    data object Continue : SnifferDecision()
    data class Play(val candidate: StreamCandidate) : SnifferDecision()
    data object Timeout : SnifferDecision()
    data object Ignored : SnifferDecision()
}

class SnifferEngine(
    private val mp4GraceMs: Long = 1_500L,
    private val timeoutMs: Long = 25_000L
) {
    private var startedAt: Long = 0L
    private var pendingProgressive: StreamCandidate? = null
    private var pendingAt: Long = 0L
    private var finished: Boolean = false
    private val seen = LinkedHashSet<String>()

    @Synchronized
    fun start(nowMs: Long) {
        startedAt = nowMs
        pendingProgressive = null
        pendingAt = 0L
        finished = false
        seen.clear()
    }

    @Synchronized
    fun isFinished(): Boolean = finished

    @Synchronized
    fun pendingCandidate(): StreamCandidate? = pendingProgressive

    @Synchronized
    fun onResource(
        url: String,
        mimeType: String?,
        nowMs: Long,
        headers: CapturedHeaders = CapturedHeaders(),
        contentLength: Long? = null
    ): SnifferDecision {
        if (finished) return SnifferDecision.Ignored
        if (nowMs - startedAt >= timeoutMs) {
            return finishTimeoutOrPending()
        }
        val trimmed = url.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("blob:") || trimmed.startsWith("data:")) {
            return SnifferDecision.Continue
        }
        if (!seen.add(trimmed)) {
            return maybeFlushPending(nowMs)
        }
        if (AdFilter.shouldReject(trimmed, contentLength)) {
            return maybeFlushPending(nowMs)
        }
        val kind = StreamClassifier.classify(trimmed, mimeType)
        return when (kind) {
            StreamKind.HLS -> finishPlay(StreamCandidate(trimmed, StreamKind.HLS, headers))
            StreamKind.DASH -> finishPlay(StreamCandidate(trimmed, StreamKind.DASH, headers))
            StreamKind.PROGRESSIVE -> {
                if (pendingProgressive == null) {
                    pendingProgressive = StreamCandidate(trimmed, StreamKind.PROGRESSIVE, headers)
                    pendingAt = nowMs
                }
                maybeFlushPending(nowMs)
            }
            StreamKind.UNKNOWN -> maybeFlushPending(nowMs)
        }
    }

    @Synchronized
    fun onTick(nowMs: Long): SnifferDecision {
        if (finished) return SnifferDecision.Ignored
        if (nowMs - startedAt >= timeoutMs) {
            return finishTimeoutOrPending()
        }
        return maybeFlushPending(nowMs)
    }

    private fun maybeFlushPending(nowMs: Long): SnifferDecision {
        val pending = pendingProgressive ?: return SnifferDecision.Continue
        return if (nowMs - pendingAt >= mp4GraceMs) {
            finishPlay(pending)
        } else {
            SnifferDecision.Continue
        }
    }

    private fun finishTimeoutOrPending(): SnifferDecision {
        val pending = pendingProgressive
        return if (pending != null) {
            finishPlay(pending)
        } else {
            finished = true
            SnifferDecision.Timeout
        }
    }

    private fun finishPlay(candidate: StreamCandidate): SnifferDecision {
        finished = true
        return SnifferDecision.Play(candidate)
    }
}
