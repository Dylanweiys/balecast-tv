package com.balecast.tv.player

object PlayerPausePolicy {
    fun shouldShowPauseBadge(
        playWhenReady: Boolean,
        buffering: Boolean,
        loading: Boolean,
        error: Boolean
    ): Boolean {
        if (loading || error || buffering) return false
        return !playWhenReady
    }

    fun playWhenReadyAfterSeek(playWhenReady: Boolean): Boolean = playWhenReady
}
