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
    data class Probe(val candidates: List<StreamCandidate>) : SnifferDecision()
    data class Play(val candidate: StreamCandidate) : SnifferDecision()
    data object Timeout : SnifferDecision()
    data object Ignored : SnifferDecision()
}

class SnifferEngine(
    private val timeoutMs: Long = 25_000L,
    private val settleMs: Long = 700L,
    private val batchSettleMs: Long = 280L,
    private val maxCollectMs: Long = 1_200L
) {
    private var startedAt: Long = 0L
    private var firstCandidateAt: Long = 0L
    private var lastCandidateAt: Long = 0L
    private var finished: Boolean = false
    private var probing: Boolean = false
    private var sawBatch: Boolean = false
    private val seen = LinkedHashSet<String>()
    private val pool = LinkedHashMap<String, StreamCandidate>()
    private val failed = LinkedHashSet<String>()

    @Synchronized
    fun start(nowMs: Long) {
        startedAt = nowMs
        firstCandidateAt = 0L
        lastCandidateAt = 0L
        finished = false
        probing = false
        sawBatch = false
        seen.clear()
        pool.clear()
        failed.clear()
    }

    @Synchronized
    fun isFinished(): Boolean = finished

    @Synchronized
    fun pendingCandidates(): List<StreamCandidate> = unfailed()

    @Synchronized
    fun onResource(
        url: String,
        mimeType: String?,
        nowMs: Long,
        headers: CapturedHeaders = CapturedHeaders(),
        contentLength: Long? = null
    ): SnifferDecision {
        if (finished) return SnifferDecision.Ignored
        if (timedOut(nowMs) && !probing) return timeoutOrProbe()
        addCandidate(url, mimeType, nowMs, headers, contentLength)
        return maybeProbe(nowMs)
    }

    @Synchronized
    fun onBatch(
        urls: List<String>,
        nowMs: Long,
        headers: CapturedHeaders = CapturedHeaders()
    ): SnifferDecision {
        if (finished) return SnifferDecision.Ignored
        if (timedOut(nowMs) && !probing) return timeoutOrProbe()
        var added = 0
        urls.forEach { url ->
            if (addCandidate(url, mimeType = null, nowMs, headers, contentLength = null)) added++
        }
        if (urls.size >= 2 || added >= 2) sawBatch = true
        return maybeProbe(nowMs)
    }

    @Synchronized
    fun onTick(nowMs: Long): SnifferDecision {
        if (finished) return SnifferDecision.Ignored
        if (timedOut(nowMs) && !probing) return timeoutOrProbe()
        return maybeProbe(nowMs)
    }

    @Synchronized
    fun markProbing() {
        probing = true
    }

    @Synchronized
    fun onProbeFailed(urls: Collection<String>, nowMs: Long): SnifferDecision {
        probing = false
        urls.forEach { failed.add(it) }
        if (timedOut(nowMs)) return timeoutOrProbe()
        val remaining = unfailed()
        if (remaining.isNotEmpty()) {
            lastCandidateAt = nowMs
            if (firstCandidateAt == 0L) firstCandidateAt = nowMs
        }
        return maybeProbe(nowMs)
    }

    @Synchronized
    fun onProbeSucceeded() {
        probing = false
        finished = true
    }

    private fun addCandidate(
        url: String,
        mimeType: String?,
        nowMs: Long,
        headers: CapturedHeaders,
        contentLength: Long?
    ): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("blob:") || trimmed.startsWith("data:")) {
            return false
        }
        if (!seen.add(trimmed)) return false
        if (AdFilter.shouldReject(trimmed, contentLength) ||
            StreamUrlExtractor.isObviousNonStream(trimmed) ||
            StreamClassifier.isDecoyMedia(trimmed)
        ) {
            return false
        }
        val kind = StreamClassifier.classify(trimmed, mimeType)
        if (kind == StreamKind.UNKNOWN) return false
        pool[trimmed] = StreamCandidate(trimmed, kind, headers)
        if (firstCandidateAt == 0L) firstCandidateAt = nowMs
        lastCandidateAt = nowMs
        return true
    }

    private fun maybeProbe(nowMs: Long): SnifferDecision {
        if (probing) return SnifferDecision.Continue
        val pending = unfailed()
        if (pending.isEmpty()) return SnifferDecision.Continue
        val wait = if (sawBatch || pending.size >= 2) batchSettleMs else settleMs
        val settled = nowMs - lastCandidateAt >= wait
        val collectedLongEnough = firstCandidateAt > 0L && nowMs - firstCandidateAt >= maxCollectMs
        return if (settled || collectedLongEnough) {
            probing = true
            SnifferDecision.Probe(pending)
        } else {
            SnifferDecision.Continue
        }
    }

    private fun timeoutOrProbe(): SnifferDecision {
        val pending = unfailed()
        return if (pending.isNotEmpty()) {
            probing = true
            SnifferDecision.Probe(pending)
        } else {
            finished = true
            SnifferDecision.Timeout
        }
    }

    private fun unfailed(): List<StreamCandidate> {
        return pool.values.filter { it.url !in failed }
    }

    private fun timedOut(nowMs: Long): Boolean = nowMs - startedAt >= timeoutMs
}
