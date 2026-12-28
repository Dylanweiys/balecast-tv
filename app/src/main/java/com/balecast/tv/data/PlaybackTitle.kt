package com.balecast.tv.data

import com.balecast.tv.server.HistoryItem

data class TitleDecision(
    val title: String,
    val customTitle: Boolean
)

object PlaybackTitle {
    fun decide(
        incomingTitle: String?,
        sessionCustomTitle: Boolean,
        sessionTitle: String,
        sessionSeriesTitle: String,
        continuingSeries: Boolean,
        history: HistoryItem?,
        url: String
    ): TitleDecision {
        val incoming = incomingTitle?.trim().orEmpty()
        if (incoming.isNotBlank()) {
            return TitleDecision(incoming, true)
        }
        if (continuingSeries && sessionCustomTitle && sessionTitle.isNotBlank()) {
            return TitleDecision(sessionTitle, true)
        }
        if (history?.customTitle == true && history.title.isNotBlank()) {
            return TitleDecision(history.title, true)
        }
        if (continuingSeries && sessionSeriesTitle.isNotBlank()) {
            return TitleDecision(sessionSeriesTitle, false)
        }
        if (continuingSeries && sessionTitle.isNotBlank() && !HistoryTitle.looksLikeUrl(sessionTitle, url)) {
            return TitleDecision(sessionTitle, false)
        }
        if (history != null && history.title.isNotBlank() && !HistoryTitle.looksLikeUrl(history.title, url)) {
            return TitleDecision(history.title, false)
        }
        return TitleDecision(HistoryTitle.fromUrl(url), false)
    }

    fun afterExtraction(
        customTitle: Boolean,
        currentTitle: String,
        seriesTitle: String?,
        pageTitle: String?,
        url: String
    ): String {
        if (customTitle && currentTitle.isNotBlank()) return currentTitle
        val extracted = seriesTitle?.trim().orEmpty().ifBlank { pageTitle?.trim().orEmpty() }
        if (extracted.isBlank()) return currentTitle.ifBlank { HistoryTitle.fromUrl(url) }
        return HistoryTitle.resolve(extracted, url)
    }
}
