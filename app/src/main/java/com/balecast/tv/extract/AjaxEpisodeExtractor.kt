package com.balecast.tv.extract

import com.balecast.tv.server.EpisodeItem
import com.balecast.tv.sniff.AdFilter
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

object AjaxEpisodeExtractor {
    val EPISODE_QUERY_KEYS = listOf("id", "ep", "episode", "episodeId", "episodeKey", "vid")

    private val LIST_KEYS = listOf(
        "list", "episodes", "episodeList", "playList", "playlist", "items", "videos", "data"
    )
    private val LABEL_KEYS = listOf(
        "episodeTitle", "episodeName", "epName", "title", "name", "label", "serial", "episode", "num"
    )
    private val URL_KEYS = listOf("url", "href", "playUrl", "play_url", "link", "pageUrl")
    private val KEY_KEYS = listOf("episodeKey", "episodeId", "epKey", "epId", "vid", "key", "id")
    private val RELATED_META = listOf("poster", "cover", "score", "actor", "actors", "pic", "thumb", "thumbnail")
    private val COMMENT_META = listOf("comment", "content", "avatar", "nickname", "userName", "username")
    private val EPISODE_API_MARKERS = listOf("episode", "gather", "playlist", "series")
    private val ACTIVE_KEYS = listOf("episodeKey", "currentEpisodeKey", "episodeId", "currentEpisodeId")

    fun extract(
        payload: String,
        pageUrl: String,
        requestUrl: String = pageUrl,
        activeEpisodeKey: String = ""
    ): EpisodePlaylist {
        if (payload.isBlank() || AdFilter.isAdApiUrl(requestUrl)) return EpisodePlaylist()
        val root = parseRoot(payload) ?: return EpisodePlaylist()
        val arrays = ArrayList<JSONArray>()
        collectArrays(root, arrays, depth = 0)
        val candidates = ArrayList<List<EpisodeItem>>()
        arrays.forEach { array ->
            parseEpisodeArray(array, pageUrl, requestUrl)?.let { candidates.add(it) }
            mergeGroupedEpisodeArrays(array, pageUrl, requestUrl)?.let { candidates.add(it) }
        }
        val best = candidates.maxByOrNull { it.size } ?: return EpisodePlaylist()
        if (best.size < 2) return EpisodePlaylist()
        val currentKey = activeEpisodeKey.ifBlank { episodeKeyFromUrl(pageUrl) }
        val currentIndex = indexOfEpisode(best, pageUrl, currentKey)
        return EpisodePlaylist(
            episodes = best.mapIndexed { index, item -> item.copy(current = index == currentIndex) },
            currentEpisodeIndex = currentIndex
        )
    }

    fun activeKeyFromDetail(payload: String, requestUrl: String = ""): String {
        if (payload.isBlank() || AdFilter.isAdApiUrl(requestUrl)) return ""
        val root = parseRoot(payload) as? JSONObject ?: return ""
        readActiveKey(root)?.let { return it }
        root.optJSONObject("data")?.let { data ->
            readActiveKey(data)?.let { return it }
            data.optJSONObject("detailInfo")?.let { detail ->
                readActiveKey(detail)?.let { return it }
            }
        }
        root.optJSONObject("detailInfo")?.let { detail ->
            readActiveKey(detail)?.let { return it }
        }
        return ""
    }

    fun synthesizeEpisodeUrl(pageUrl: String, episodeKey: String): String {
        val key = episodeKey.trim()
        if (key.isBlank()) return pageUrl
        val trimmed = pageUrl.trim()
        val hash = trimmed.substringAfter('#', missingDelimiterValue = "").let { if (trimmed.contains('#')) "#$it" else "" }
        val withoutHash = trimmed.substringBefore('#')
        val path = withoutHash.substringBefore('?')
        val query = withoutHash.substringAfter('?', missingDelimiterValue = "")
        val params = parseQuery(query).toMutableList()
        val existingIndex = params.indexOfFirst { pair ->
            EPISODE_QUERY_KEYS.any { it.equals(pair.first, ignoreCase = true) }
        }
        if (existingIndex >= 0) {
            params[existingIndex] = params[existingIndex].first to key
        } else {
            params.add("id" to key)
        }
        val encoded = params.joinToString("&") { (name, value) ->
            "${encode(name)}=${encode(value)}"
        }
        return if (encoded.isBlank()) path + hash else "$path?$encoded$hash"
    }

    fun episodeKeyFromUrl(pageUrl: String): String {
        val query = pageUrl.substringBefore('#').substringAfter('?', missingDelimiterValue = "")
        if (query.isBlank()) return ""
        parseQuery(query).forEach { (name, value) ->
            if (EPISODE_QUERY_KEYS.any { it.equals(name, ignoreCase = true) } && value.isNotBlank()) {
                return value
            }
        }
        return ""
    }

    fun preferLarger(current: EpisodePlaylist, incoming: EpisodePlaylist): EpisodePlaylist {
        return if (incoming.episodes.size > current.episodes.size) incoming else current
    }

    fun stripEpisodeQuery(url: String): String {
        val trimmed = url.trim()
        val hash = if (trimmed.contains('#')) "#${trimmed.substringAfter('#')}" else ""
        val withoutHash = trimmed.substringBefore('#')
        val path = withoutHash.substringBefore('?')
        val query = withoutHash.substringAfter('?', missingDelimiterValue = "")
        if (query.isBlank()) return trimmed
        val kept = parseQuery(query).filterNot { (name, _) ->
            EPISODE_QUERY_KEYS.any { it.equals(name, ignoreCase = true) }
        }
        if (kept.isEmpty()) return path + hash
        val encoded = kept.joinToString("&") { (name, value) ->
            if (value.isBlank()) encode(name) else "${encode(name)}=${encode(value)}"
        }
        return "$path?$encoded$hash"
    }

    private fun parseEpisodeArray(array: JSONArray, pageUrl: String, requestUrl: String): List<EpisodeItem>? {
        if (array.length() < 2) return null
        val objects = ArrayList<JSONObject>()
        for (i in 0 until array.length()) {
            array.optJSONObject(i)?.let { objects.add(it) }
        }
        if (objects.size < 2) return null
        if (looksLikeComments(objects) || looksLikeRelated(objects) || looksLikeAds(objects, requestUrl)) return null
        val parsed = objects.mapNotNull { item -> parseEpisodeItem(item, pageUrl, requestUrl) }
        if (parsed.size < 2) return null
        if (parsed.size * 5 < objects.size * 4) return null
        val deduped = dedupeByUrl(parsed)
        if (deduped.size < 2) return null
        if (deduped.map { it.title }.distinct().size < 2) return null
        return deduped
    }

    private fun mergeGroupedEpisodeArrays(
        array: JSONArray,
        pageUrl: String,
        requestUrl: String
    ): List<EpisodeItem>? {
        val merged = ArrayList<EpisodeItem>()
        var groups = 0
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val child = childEpisodeArray(obj, pageUrl, requestUrl) ?: continue
            groups++
            merged.addAll(child)
        }
        if (groups < 2) return null
        val deduped = dedupeByUrl(merged)
        if (deduped.size < 2) return null
        if (deduped.map { it.title }.distinct().size < 2) return null
        return deduped
    }

    private fun childEpisodeArray(
        obj: JSONObject,
        pageUrl: String,
        requestUrl: String
    ): List<EpisodeItem>? {
        val arrays = ArrayList<JSONArray>()
        LIST_KEYS.forEach { key ->
            (obj.opt(key) as? JSONArray)?.let { arrays.add(it) }
        }
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key in LIST_KEYS) continue
            (obj.opt(key) as? JSONArray)?.let { arrays.add(it) }
        }
        return arrays.mapNotNull { parseEpisodeArray(it, pageUrl, requestUrl) }.maxByOrNull { it.size }
    }

    private fun dedupeByUrl(items: List<EpisodeItem>): List<EpisodeItem> {
        val seen = LinkedHashSet<String>()
        val result = ArrayList<EpisodeItem>()
        items.forEach { item ->
            val key = EpisodePlaylist.normalize(item.url)
            if (seen.add(key)) result.add(item)
        }
        return result
    }

    private fun parseEpisodeItem(item: JSONObject, pageUrl: String, requestUrl: String): EpisodeItem? {
        val label = labelOf(item) ?: return null
        val direct = urlOf(item, pageUrl)
        val key = episodeKeyOf(item, requestUrl)
        val url = when {
            !direct.isNullOrBlank() -> direct
            !key.isNullOrBlank() -> synthesizeEpisodeUrl(pageUrl, key)
            else -> return null
        }
        return EpisodeItem(title = label, url = url, current = false)
    }

    private fun labelOf(item: JSONObject): String? {
        LABEL_KEYS.forEach { key ->
            val value = scalar(item, key)?.trim().orEmpty()
            if (value.isNotBlank() && value.length <= 40) return value
        }
        return null
    }

    private fun urlOf(item: JSONObject, pageUrl: String): String? {
        URL_KEYS.forEach { key ->
            val raw = scalar(item, key)?.trim().orEmpty()
            if (raw.isBlank() || raw.startsWith("javascript:", ignoreCase = true)) return@forEach
            val resolved = absolutize(raw, pageUrl)
            if (resolved.startsWith("http://", true) || resolved.startsWith("https://", true)) return resolved
        }
        return null
    }

    private fun episodeKeyOf(item: JSONObject, requestUrl: String): String? {
        KEY_KEYS.forEach { key ->
            if (key == "id" && !allowsBareId(item, requestUrl)) return@forEach
            val value = scalar(item, key)?.trim().orEmpty()
            if (value.isNotBlank() && value.length <= 80) return value
        }
        return null
    }

    private fun allowsBareId(item: JSONObject, requestUrl: String): Boolean {
        if (!scalar(item, "episodeTitle").isNullOrBlank()) return true
        if (!scalar(item, "episodeName").isNullOrBlank()) return true
        if (!scalar(item, "mediaKey").isNullOrBlank()) return true
        val path = requestUrl.lowercase()
        return EPISODE_API_MARKERS.any { path.contains(it) }
    }

    private fun looksLikeComments(items: List<JSONObject>): Boolean {
        val hits = items.count { item ->
            COMMENT_META.any { key -> !scalar(item, key).isNullOrBlank() } &&
                scalar(item, "episodeKey").isNullOrBlank() &&
                scalar(item, "episodeTitle").isNullOrBlank()
        }
        return hits * 5 >= items.size * 4
    }

    private fun looksLikeRelated(items: List<JSONObject>): Boolean {
        val mediaKeys = items.mapNotNull { scalar(it, "mediaKey")?.takeIf { key -> key.isNotBlank() } }.toSet()
        if (mediaKeys.size > 1) return true
        val relatedHits = items.count { item ->
            RELATED_META.any { key -> item.has(key) && !item.isNull(key) } &&
                scalar(item, "episodeKey").isNullOrBlank() &&
                scalar(item, "episodeTitle").isNullOrBlank() &&
                scalar(item, "episodeId").isNullOrBlank()
        }
        return relatedHits * 5 >= items.size * 4
    }

    private fun looksLikeAds(items: List<JSONObject>, requestUrl: String): Boolean {
        if (AdFilter.isAdApiUrl(requestUrl)) return true
        return items.any { item ->
            URL_KEYS.any { key -> AdFilter.isAdApiUrl(scalar(item, key).orEmpty()) }
        }
    }

    private fun indexOfEpisode(episodes: List<EpisodeItem>, pageUrl: String, currentKey: String): Int {
        if (currentKey.isNotBlank()) {
            val synthesized = synthesizeEpisodeUrl(pageUrl, currentKey)
            val byKey = episodes.indexOfFirst { item ->
                EpisodePlaylist.sameUrl(item.url, synthesized) ||
                    episodeKeyFromUrl(item.url).equals(currentKey, ignoreCase = true) ||
                    item.url.contains(currentKey)
            }
            if (byKey >= 0) return byKey
        }
        val byUrl = episodes.indexOfFirst { EpisodePlaylist.sameUrl(it.url, pageUrl) }
        return if (byUrl >= 0) byUrl else 0
    }

    private fun collectArrays(node: Any?, into: MutableList<JSONArray>, depth: Int) {
        if (node == null || depth > 6) return
        when (node) {
            is JSONArray -> {
                into.add(node)
                for (i in 0 until node.length()) {
                    collectArrays(node.opt(i), into, depth + 1)
                }
            }
            is JSONObject -> {
                LIST_KEYS.forEach { key ->
                    if (node.has(key)) collectArrays(node.opt(key), into, depth + 1)
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    if (key in LIST_KEYS) continue
                    val value = node.opt(key)
                    if (value is JSONObject || value is JSONArray) collectArrays(value, into, depth + 1)
                }
            }
        }
    }

    private fun parseRoot(payload: String): Any? {
        val trimmed = payload.trim()
        return try {
            when {
                trimmed.startsWith("{") -> JSONObject(trimmed)
                trimmed.startsWith("[") -> JSONArray(trimmed)
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun readActiveKey(obj: JSONObject): String? {
        ACTIVE_KEYS.forEach { key ->
            val value = scalar(obj, key)?.trim().orEmpty()
            if (value.isNotBlank()) return value
        }
        return null
    }

    private fun scalar(obj: JSONObject, key: String): String? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val value = obj.opt(key) ?: return null
        return when (value) {
            is String -> value
            is Number -> value.toString()
            else -> null
        }
    }

    private fun absolutize(raw: String, pageUrl: String): String {
        if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) return raw
        return try {
            URI(pageUrl).resolve(raw).toString()
        } catch (_: Exception) {
            raw
        }
    }

    private fun parseQuery(query: String): List<Pair<String, String>> {
        if (query.isBlank()) return emptyList()
        return query.split('&').mapNotNull { part ->
            if (part.isBlank()) return@mapNotNull null
            val name = decode(part.substringBefore('='))
            val value = if (part.contains('=')) decode(part.substringAfter('=')) else ""
            name to value
        }
    }

    private fun encode(value: String): String {
        return URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")
    }

    private fun decode(value: String): String {
        return try {
            URLDecoder.decode(value, StandardCharsets.UTF_8.name())
        } catch (_: Exception) {
            value
        }
    }
}
