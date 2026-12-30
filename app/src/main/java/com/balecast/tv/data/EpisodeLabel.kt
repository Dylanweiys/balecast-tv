package com.balecast.tv.data

import com.balecast.tv.extract.EpisodePlaylist
import com.balecast.tv.server.EpisodeItem

object EpisodeLabel {
    private val pureDigits = Regex("""^\d+$""")

    fun fromEpisodes(episodes: List<EpisodeItem>, currentIndex: Int = -1): String {
        if (episodes.size <= 1) return ""
        val current = episodes.firstOrNull { it.current }
            ?: episodes.getOrNull(currentIndex)
        return current?.title?.trim().orEmpty()
    }

    fun fromPlaylist(playlist: EpisodePlaylist): String {
        return fromEpisodes(playlist.episodes, playlist.currentEpisodeIndex)
    }

    fun sanitize(label: String): String {
        val trimmed = label.trim()
        if (trimmed.isBlank() || isCorruptVideoId(trimmed)) return ""
        return trimmed
    }

    fun heal(label: String): String = sanitize(label)

    fun isCorruptVideoId(label: String): Boolean {
        val trimmed = label.trim()
        return pureDigits.matches(trimmed) && trimmed.length >= 5
    }
}
