package com.balecast.tv.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerPausePolicyTest {
    @Test
    fun pauseBadgeShowsOnlyWhenUserPausedAndNotLoading() {
        assertTrue(
            PlayerPausePolicy.shouldShowPauseBadge(
                playWhenReady = false,
                buffering = false,
                loading = false,
                error = false
            )
        )
        assertFalse(
            PlayerPausePolicy.shouldShowPauseBadge(
                playWhenReady = true,
                buffering = false,
                loading = false,
                error = false
            )
        )
    }

    @Test
    fun seekBufferingNeverFlashesPauseBadgeWhilePlaybackContinues() {
        assertFalse(
            PlayerPausePolicy.shouldShowPauseBadge(
                playWhenReady = true,
                buffering = true,
                loading = false,
                error = false
            )
        )
        assertTrue(PlayerPausePolicy.playWhenReadyAfterSeek(true))
        assertFalse(PlayerPausePolicy.playWhenReadyAfterSeek(false))
    }
}
