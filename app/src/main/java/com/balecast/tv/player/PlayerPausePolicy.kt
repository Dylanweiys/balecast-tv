package com.balecast.tv.player

object PlayerPausePolicy {
    const val BUFFERING_SPINNER_DELAY_MS = 250L

    fun shouldShowPauseBadge(
        playWhenReady: Boolean,
        buffering: Boolean,
        loading: Boolean,
        error: Boolean
    ): Boolean {
        if (loading || error || buffering) return false
        return !playWhenReady
    }

    fun shouldArmBufferingSpinner(
        buffering: Boolean,
        loading: Boolean,
        error: Boolean
    ): Boolean {
        return buffering && !loading && !error
    }

    fun shouldShowBufferingSpinner(
        buffering: Boolean,
        loading: Boolean,
        error: Boolean,
        delayElapsed: Boolean
    ): Boolean {
        return delayElapsed && shouldArmBufferingSpinner(buffering, loading, error)
    }

    fun playWhenReadyAfterSeek(playWhenReady: Boolean): Boolean = playWhenReady
}
