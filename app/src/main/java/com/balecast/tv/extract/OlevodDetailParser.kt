package com.balecast.tv.extract

import com.balecast.tv.server.EpisodeItem
import com.balecast.tv.server.SourceItem
import org.json.JSONArray
import org.json.JSONObject

data class OlevodEpisodeStreams(
    val index: Int,
    val title: String,
    val streams: List<Pair<String, String>>
)

data class OlevodDetail(
    val vodId: String,
    val title: String,
    val episodes: List<OlevodEpisodeStreams>
)

object OlevodDetailParser {
    fun parse(raw: String): OlevodDetail? {
        return try {
            val root = JSONObject(raw)
            if (root.optInt("code", -1) != 0) return null
            val data = root.optJSONObject("data") ?: return null
            val vodId = data.opt("id")?.toString().orEmpty()
            val title = data.optString("name").ifBlank { data.optString("title") }
            val urls = data.optJSONArray("urls") ?: JSONArray()
            val episodes = ArrayList<OlevodEpisodeStreams>()
            for (i in 0 until urls.length()) {
                val item = urls.optJSONObject(i) ?: continue
                val index = item.optInt("index", i + 1)
                val epTitle = item.optString("title").ifBlank { index.toString() }
                val streams = ArrayList<Pair<String, String>>()
                val primary = item.optString("url").trim()
                if (primary.isNotBlank()) streams.add("默认" to primary)
                val vip = item.optJSONArray("vip_urls")
                if (vip != null) {
                    for (j in 0 until vip.length()) {
                        val vipItem = vip.optJSONObject(j) ?: continue
                        val vipUrl = vipItem.optString("url").trim()
                        if (vipUrl.isBlank()) continue
                        val label = vipItem.optString("title").ifBlank { "线路${j + 2}" }
                        if (streams.none { it.second == vipUrl }) {
                            streams.add(label to vipUrl)
                        }
                    }
                }
                if (streams.isNotEmpty()) {
                    episodes.add(OlevodEpisodeStreams(index, epTitle, streams))
                }
            }
            if (vodId.isBlank() || episodes.isEmpty()) null
            else OlevodDetail(vodId, title, episodes)
        } catch (_: Exception) {
            null
        }
    }

    fun playlist(detail: OlevodDetail, target: OlevodTarget): EpisodePlaylist {
        val episodes = detail.episodes.map { episode ->
            EpisodeItem(
                title = episode.title,
                url = OlevodUrls.episodeUrl(target.host, target.typeId, detail.vodId, episode.index),
                current = false
            )
        }
        val current = detail.episodes.indexOfFirst { episode ->
            target.episodeIndex != null && episode.index == target.episodeIndex
        }.let { if (it >= 0) it else 0 }
        return EpisodePlaylist(
            episodes = episodes.mapIndexed { index, item -> item.copy(current = index == current) },
            currentEpisodeIndex = current
        )
    }

    fun sourceItems(streams: List<Pair<String, String>>, pageUrl: String): List<SourceItem> {
        return streams.mapIndexed { index, (_, streamUrl) ->
            SourceItem(
                name = if (index == 0) "线路1" else "线路${index + 1}",
                url = pageUrl,
                quality = "",
                playable = false,
                current = index == 0,
                streamUrl = streamUrl,
                original = index == 0
            )
        }
    }
}
