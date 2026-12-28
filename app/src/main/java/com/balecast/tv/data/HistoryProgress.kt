package com.balecast.tv.data

import java.util.Locale

object HistoryProgress {
    fun formatTime(ms: Long): String {
        val total = (ms / 1000L).coerceAtLeast(0L)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%02d:%02d", m, s)
    }

    fun formatProgress(positionMs: Long, durationMs: Long): String? {
        if (positionMs < ResumePolicy.MIN_STORE_MS) return null
        if (ResumePolicy.isFinished(positionMs, durationMs)) return null
        return if (durationMs > 0L) {
            "${formatTime(positionMs)} / ${formatTime(durationMs)}"
        } else {
            formatTime(positionMs)
        }
    }

    fun subtitle(
        episodeLabel: String,
        positionMs: Long,
        durationMs: Long,
        finishedLabel: String
    ): String? {
        val label = episodeLabel.trim()
        val finished = durationMs > 0L && ResumePolicy.isFinished(positionMs, durationMs)
        val progress = when {
            finished -> finishedLabel
            else -> formatProgress(positionMs, durationMs)
        }
        return when {
            label.isNotBlank() && !progress.isNullOrBlank() -> "$label · $progress"
            label.isNotBlank() -> label
            !progress.isNullOrBlank() -> progress
            else -> null
        }
    }
}
