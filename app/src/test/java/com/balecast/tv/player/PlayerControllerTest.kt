package com.balecast.tv.player

import com.balecast.tv.extract.StreamProbe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerControllerTest {
    @Test
    fun dpadSeekAndHudRulesMatchV110() {
        val playback = PlayerInputContext(PlayerInputLayer.PLAYBACK, hudVisible = true, focusedPill = false)
        assertEquals(
            PlayerInputResult.PlayPause,
            PlayerInputHandler.route(PlayerInputHandler.KEYCODE_DPAD_CENTER, true, playback)
        )
        assertEquals(
            PlayerInputResult.SeekBack,
            PlayerInputHandler.route(PlayerInputHandler.KEYCODE_DPAD_LEFT, true, playback)
        )
        assertEquals(
            PlayerInputResult.SeekForward,
            PlayerInputHandler.route(PlayerInputHandler.KEYCODE_DPAD_RIGHT, true, playback)
        )
        assertEquals(
            PlayerInputResult.FocusHudControls,
            PlayerInputHandler.route(PlayerInputHandler.KEYCODE_DPAD_DOWN, true, playback)
        )
        val hidden = playback.copy(hudVisible = false)
        assertEquals(
            PlayerInputResult.RevealHudOnSeekBar,
            PlayerInputHandler.route(PlayerInputHandler.KEYCODE_DPAD_UP, true, hidden)
        )
        val pill = playback.copy(focusedPill = true)
        assertEquals(
            PlayerInputResult.Super,
            PlayerInputHandler.route(PlayerInputHandler.KEYCODE_DPAD_CENTER, true, pill)
        )
        assertEquals(
            PlayerInputResult.FocusSeekBar,
            PlayerInputHandler.route(PlayerInputHandler.KEYCODE_DPAD_UP, true, pill)
        )
    }

    @Test
    fun drawerBackRestoresTriggerAndErrorBackFinishes() {
        assertEquals(
            PlayerInputResult.HideDrawers,
            PlayerInputHandler.route(
                PlayerInputHandler.KEYCODE_BACK,
                true,
                PlayerInputContext(PlayerInputLayer.DRAWER, hudVisible = false, focusedPill = false)
            )
        )
        assertEquals("trigger", PlayerDrawerController.restoreTarget(true))
        assertEquals("seekbar", PlayerDrawerController.restoreTarget(false))
        assertEquals(
            PlayerInputResult.Finish,
            PlayerInputHandler.route(
                PlayerInputHandler.KEYCODE_BACK,
                true,
                PlayerInputContext(PlayerInputLayer.ERROR, hudVisible = false, focusedPill = false)
            )
        )
        assertEquals(500, PlayerHudController.progressOf(30_000L, 60_000L))
        assertTrue(PlayerHudController.timeLabel(65_000L, 125_000L).contains("/"))
    }

    @Test
    fun dashAndHlsMimeTypesAreRecognized() {
        assertEquals(
            "application/dash+xml",
            PlayerMediaItems.mimeTypeOf("https://cdn.example.com/manifest.mpd")
        )
        assertEquals(
            "application/x-mpegURL",
            PlayerMediaItems.mimeTypeOf("https://cdn.example.com/index.m3u8")
        )
        assertEquals(
            "application/x-mpegURL",
            PlayerMediaItems.mimeTypeOf("http://127.0.0.1:8080/proxy/m3u8?id=abc")
        )
        assertEquals(
            StreamProbe.evaluate(
                200,
                "application/dash+xml",
                """<?xml version="1.0"?><MPD></MPD>""",
                "https://cdn.example.com/manifest.mpd"
            ).playable,
            true
        )
    }
}
