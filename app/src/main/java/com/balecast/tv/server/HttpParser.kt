package com.balecast.tv.server

import java.net.URLDecoder
import java.nio.charset.StandardCharsets

object HttpParser {
    private val jsonField = Regex(""""([^"]+)"\s*:\s*("((?:\\.|[^"\\])*)"|true|false|null|-?\d+(?:\.\d+)?)""")

    fun decode(value: String): String {
        return try {
            URLDecoder.decode(value, StandardCharsets.UTF_8.name())
        } catch (_: Exception) {
            value
        }
    }

    fun parseQuery(rawQuery: String): Map<String, String> {
        if (rawQuery.isBlank()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        rawQuery.split('&').forEach { pair ->
            if (pair.isBlank()) return@forEach
            val idx = pair.indexOf('=')
            if (idx < 0) {
                result[decode(pair)] = ""
            } else {
                val key = decode(pair.substring(0, idx))
                val value = decode(pair.substring(idx + 1))
                result[key] = value
            }
        }
        return result
    }

    fun splitPathAndQuery(rawTarget: String): Pair<String, Map<String, String>> {
        val target = rawTarget.ifBlank { "/" }
        val q = target.indexOf('?')
        return if (q < 0) {
            normalizePath(target) to emptyMap()
        } else {
            normalizePath(target.substring(0, q)) to parseQuery(target.substring(q + 1))
        }
    }

    fun parseHeaders(lines: List<String>): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        lines.forEach { line ->
            val idx = line.indexOf(':')
            if (idx > 0) {
                val name = line.substring(0, idx).trim().lowercase()
                val value = line.substring(idx + 1).trim()
                headers[name] = value
            }
        }
        return headers
    }

    fun parseFormOrJson(body: String, contentType: String?): Map<String, String> {
        val type = contentType?.lowercase().orEmpty()
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return emptyMap()
        if (type.contains("application/json") || trimmed.startsWith("{")) {
            return parseJsonObject(trimmed)
        }
        return parseQuery(trimmed)
    }

    fun parseJsonObject(json: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        val body = json.trim().removePrefix("{").removeSuffix("}")
        if (body.isBlank()) return result
        jsonField.findAll(body).forEach { match ->
            val key = match.groupValues[1]
            val raw = match.groupValues[2]
            val value = if (raw.startsWith("\"")) {
                unescapeJson(match.groupValues[3])
            } else {
                raw
            }
            result[key] = value
        }
        return result
    }

    fun jsonEscape(value: String): String {
        val sb = StringBuilder()
        value.forEach { ch ->
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append("\\u%04x".format(ch.code))
                } else {
                    sb.append(ch)
                }
            }
        }
        return sb.toString()
    }

    private fun unescapeJson(value: String): String {
        return value
            .replace("\\\"", "\"")
            .replace("\\n", "\n")
            .replace("\\r", "\r")
            .replace("\\t", "\t")
            .replace("\\\\", "\\")
    }

    private fun normalizePath(path: String): String {
        if (path.isBlank()) return "/"
        return if (path.startsWith("/")) path else "/$path"
    }
}
