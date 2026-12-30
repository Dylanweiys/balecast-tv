package com.balecast.tv.player

object PlaybackLaunchGuard {
    fun shouldStartPlayerActivity(playerRunning: Boolean): Boolean = !playerRunning

    fun shouldRestartPlayback(
        playerLive: Boolean,
        activeStreamUrl: String,
        activePageUrl: String,
        incomingStreamUrl: String,
        incomingPageUrl: String
    ): Boolean {
        if (!playerLive) return true
        if (incomingStreamUrl.isBlank()) return true
        return incomingStreamUrl != activeStreamUrl || incomingPageUrl != activePageUrl
    }
}
