package com.balecast.tv.player

import org.junit.Assert.assertEquals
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

    @Test
    fun bufferingSpinnerWaitsForDelayAndStaysExclusiveWithPauseBadge() {
        assertEquals(250L, PlayerPausePolicy.BUFFERING_SPINNER_DELAY_MS)
        assertTrue(PlayerPausePolicy.shouldArmBufferingSpinner(buffering = true, loading = false, error = false))
        assertFalse(
            PlayerPausePolicy.shouldShowBufferingSpinner(
                buffering = true,
                loading = false,
                error = false,
                delayElapsed = false
            )
        )
        assertTrue(
            PlayerPausePolicy.shouldShowBufferingSpinner(
                buffering = true,
                loading = false,
                error = false,
                delayElapsed = true
            )
        )
        assertFalse(
            PlayerPausePolicy.shouldShowBufferingSpinner(
                buffering = true,
                loading = true,
                error = false,
                delayElapsed = true
            )
        )
        assertFalse(
            PlayerPausePolicy.shouldShowPauseBadge(
                playWhenReady = false,
                buffering = true,
                loading = false,
                error = false
            )
        )
        assertFalse(
            PlayerPausePolicy.shouldShowBufferingSpinner(
                buffering = false,
                loading = false,
                error = false,
                delayElapsed = true
            )
        )
    }
}
