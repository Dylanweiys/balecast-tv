package com.balecast.tv.sniff

class PageAdBlocklist {
    private val blocked = LinkedHashSet<String>()

    @Synchronized
    fun clear() {
        blocked.clear()
    }

    @Synchronized
    fun ingestAjax(payload: String, requestUrl: String): List<String> {
        if (AdFilter.isAdApiUrl(requestUrl)) {
            rememberFromPayload(payload, requestUrl)
            return emptyList()
        }
        return featureUrls(payload, requestUrl)
    }

    @Synchronized
    fun rememberFromPayload(payload: String, baseUrl: String) {
        mediaUrls(payload, baseUrl).forEach { remember(it) }
    }

    @Synchronized
    fun remember(url: String) {
        keysOf(url).forEach { blocked.add(it) }
    }

    @Synchronized
    fun isBlocked(url: String): Boolean {
        if (url.isBlank() || blocked.isEmpty()) return false
        return keysOf(url).any { it in blocked }
    }

    @Synchronized
    fun blockedUrls(): List<String> = blocked.toList()

    fun shouldIgnoreMedia(url: String): Boolean {
        return isBlocked(url) || AdFilter.isAdApiUrl(url) || AdFilter.shouldReject(url)
    }

    private fun featureUrls(payload: String, baseUrl: String): List<String> {
        return StreamUrlExtractor.extract(payload, baseUrl).filterNot { shouldIgnoreMedia(it) }
    }

    private fun mediaUrls(payload: String, baseUrl: String): List<String> {
        val found = LinkedHashSet<String>()
        val unescaped = payload.replace("\\/", "/")
        StreamUrlExtractor.extract(unescaped, baseUrl).forEach { found.add(it) }
        LOOSE_MEDIA.findAll(unescaped).forEach { match ->
            val raw = match.value.trimEnd('\\', '"', '\'', ',', ';', ')', ']', '}', '>')
            val resolved = resolve(raw, baseUrl) ?: return@forEach
            if (StreamClassifier.isDirectStream(resolved) || StreamClassifier.looksLikeProgressive(resolved) ||
                StreamClassifier.looksLikeHls(resolved) || StreamClassifier.looksLikeDash(resolved)
            ) {
                found.add(resolved)
            }
        }
        return found.toList()
    }

    private fun resolve(raw: String, baseUrl: String): String? {
        val value = raw.trim()
        if (value.isBlank()) return null
        if (StreamClassifier.isHttpUrl(value)) return value.substringBefore('#')
        if (baseUrl.isBlank()) return null
        return try {
            java.net.URI(baseUrl).resolve(value).toString().substringBefore('#')
        } catch (_: Exception) {
            null
        }
    }

    private fun keysOf(url: String): List<String> {
        val trimmed = url.trim().substringBefore('#')
        if (trimmed.isBlank()) return emptyList()
        val noQuery = trimmed.substringBefore('?').trimEnd('/')
        return listOf(trimmed.lowercase(), noQuery.lowercase()).distinct()
    }

    companion object {
        private val LOOSE_MEDIA = Regex(
            """https?:\\?/\\?/[^\s"'<>\\]+\.(?:m3u8|m3u|mpd|mp4|flv|mkv|webm|m4v|mov)(?:\?[^\s"'<>\\]*)?""",
            RegexOption.IGNORE_CASE
        )
    }
}
