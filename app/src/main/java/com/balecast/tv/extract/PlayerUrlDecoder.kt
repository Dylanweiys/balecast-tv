package com.balecast.tv.extract

import java.net.URLDecoder
import java.nio.charset.StandardCharsets

object PlayerUrlDecoder {
    private val whitespace = Regex("\\s")

    fun unescape(value: String): String {
        return value
            .replace("\\/", "/")
            .replace("\\u002F", "/", ignoreCase = true)
            .replace("\\u002f", "/")
            .replace("&amp;", "&")
    }

    fun decodePlayerUrl(raw: String, encrypt: Int): String {
        var value = unescape(raw.trim())
        if (value.isEmpty()) return value
        value = when (encrypt) {
            1 -> jsUnescape(value)
            2 -> {
                val decoded = decodeBase64(value)
                if (decoded != null) jsUnescape(decoded) else jsUnescape(value)
            }
            else -> value
        }
        return unescape(value).trim()
    }

    fun jsUnescape(value: String): String {
        if (value.isEmpty() || !value.contains('%')) return urlDecode(value)
        val withUnicode = UNICODE_ESCAPE.replace(value) { match ->
            match.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: match.value
        }
        return urlDecode(withUnicode)
    }

    fun urlDecode(value: String): String {
        return try {
            URLDecoder.decode(value, StandardCharsets.UTF_8.name())
        } catch (_: Exception) {
            value
        }
    }

    fun decodeBase64(value: String): String? {
        val normalized = value.replace(whitespace, "")
        return try {
            val bytes = try {
                java.util.Base64.getDecoder().decode(normalized)
            } catch (_: Throwable) {
                java.util.Base64.getMimeDecoder().decode(normalized)
            }
            String(bytes, StandardCharsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    fun absolutize(url: String, pageUrl: String): String {
        if (url.startsWith("http://", true) || url.startsWith("https://", true) || pageUrl.isBlank()) {
            return url
        }
        return try {
            java.net.URI(pageUrl).resolve(url).toString()
        } catch (_: Exception) {
            url
        }
    }

    private val UNICODE_ESCAPE = Regex("%u([0-9a-fA-F]{4})")
}
