package com.balecast.tv.sniff

object WebViewSniffGuard {
    fun headersOf(headers: Map<String, String>?): Map<String, String> {
        return headers ?: emptyMap()
    }

    fun urlOf(url: String?): String = url?.trim().orEmpty()

    fun isHttpOrHttps(url: String): Boolean {
        val lower = url.trim().lowercase()
        return lower.startsWith("http://") || lower.startsWith("https://")
    }

    fun isAllowedNavigation(url: String): Boolean {
        val lower = url.trim().lowercase()
        if (lower.startsWith("about:")) return true
        return isHttpOrHttps(lower)
    }

    fun shouldBlockNavigation(url: String): Boolean = !isAllowedNavigation(url)
}
