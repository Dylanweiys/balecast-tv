package com.balecast.tv.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackLaunchGuardTest {
    @Test
    fun skipsSecondPlayerLaunchWhenPlayerAlreadyRunning() {
        assertFalse(PlaybackLaunchGuard.shouldStartPlayerActivity(playerRunning = true))
        assertTrue(PlaybackLaunchGuard.shouldStartPlayerActivity(playerRunning = false))
    }

    @Test
    fun skipsRedundantNewIntentWhenSameStreamIsAlreadyLive() {
        assertFalse(
            PlaybackLaunchGuard.shouldRestartPlayback(
                playerLive = true,
                activeStreamUrl = "https://cdn.example.com/index.m3u8",
                activePageUrl = "https://play.example.com/watch/1",
                incomingStreamUrl = "https://cdn.example.com/index.m3u8",
                incomingPageUrl = "https://play.example.com/watch/1"
            )
        )
        assertTrue(
            PlaybackLaunchGuard.shouldRestartPlayback(
                playerLive = true,
                activeStreamUrl = "https://cdn.example.com/index.m3u8",
                activePageUrl = "https://play.example.com/watch/1",
                incomingStreamUrl = "https://cdn.example.com/other.m3u8",
                incomingPageUrl = "https://play.example.com/watch/1"
            )
        )
        assertTrue(
            PlaybackLaunchGuard.shouldRestartPlayback(
                playerLive = false,
                activeStreamUrl = "https://cdn.example.com/index.m3u8",
                activePageUrl = "https://play.example.com/watch/1",
                incomingStreamUrl = "https://cdn.example.com/index.m3u8",
                incomingPageUrl = "https://play.example.com/watch/1"
            )
        )
        assertTrue(
            PlaybackLaunchGuard.shouldRestartPlayback(
                playerLive = true,
                activeStreamUrl = "",
                activePageUrl = "https://play.example.com/watch/1",
                incomingStreamUrl = "",
                incomingPageUrl = "https://play.example.com/watch/1"
            )
        )
    }
}
