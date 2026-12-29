package com.balecast.tv.player

enum class PlayerInputLayer {
    ERROR,
    DRAWER,
    LOADING,
    PLAYBACK
}

data class PlayerInputContext(
    val layer: PlayerInputLayer,
    val hudVisible: Boolean,
    val focusedPill: Boolean
)

sealed class PlayerInputResult {
    data object Finish : PlayerInputResult()
    data object HideDrawers : PlayerInputResult()
    data object PlayPause : PlayerInputResult()
    data object Play : PlayerInputResult()
    data object Pause : PlayerInputResult()
    data object SeekBack : PlayerInputResult()
    data object SeekForward : PlayerInputResult()
    data object RevealHudOnSeekBar : PlayerInputResult()
    data object FocusHudControls : PlayerInputResult()
    data object FocusSeekBar : PlayerInputResult()
    data object Super : PlayerInputResult()
    data object Consume : PlayerInputResult()
}

object PlayerInputHandler {
    const val KEYCODE_DPAD_UP = 19
    const val KEYCODE_DPAD_DOWN = 20
    const val KEYCODE_DPAD_LEFT = 21
    const val KEYCODE_DPAD_RIGHT = 22
    const val KEYCODE_DPAD_CENTER = 23
    const val KEYCODE_BACK = 4
    const val KEYCODE_ENTER = 66
    const val KEYCODE_MENU = 82
    const val KEYCODE_MEDIA_PLAY_PAUSE = 85
    const val KEYCODE_MEDIA_STOP = 86
    const val KEYCODE_MEDIA_REWIND = 89
    const val KEYCODE_MEDIA_FAST_FORWARD = 90
    const val KEYCODE_MEDIA_PLAY = 126
    const val KEYCODE_MEDIA_PAUSE = 127
    const val KEYCODE_BUTTON_A = 96

    fun route(keyCode: Int, actionDown: Boolean, context: PlayerInputContext): PlayerInputResult {
        if (!actionDown) return PlayerInputResult.Super
        when (context.layer) {
            PlayerInputLayer.ERROR -> {
                return if (keyCode == KEYCODE_BACK) PlayerInputResult.Finish else PlayerInputResult.Super
            }
            PlayerInputLayer.DRAWER -> {
                return if (keyCode == KEYCODE_BACK) PlayerInputResult.HideDrawers else PlayerInputResult.Super
            }
            PlayerInputLayer.LOADING -> {
                return if (keyCode == KEYCODE_BACK) PlayerInputResult.Finish else PlayerInputResult.Consume
            }
            PlayerInputLayer.PLAYBACK -> Unit
        }
        return when (keyCode) {
            KEYCODE_DPAD_CENTER,
            KEYCODE_ENTER,
            KEYCODE_MEDIA_PLAY_PAUSE,
            KEYCODE_BUTTON_A -> {
                if (context.focusedPill) PlayerInputResult.Super else PlayerInputResult.PlayPause
            }
            KEYCODE_MEDIA_PLAY -> PlayerInputResult.Play
            KEYCODE_MEDIA_PAUSE -> PlayerInputResult.Pause
            KEYCODE_DPAD_LEFT,
            KEYCODE_MEDIA_REWIND -> {
                if (context.focusedPill) PlayerInputResult.Super else PlayerInputResult.SeekBack
            }
            KEYCODE_DPAD_RIGHT,
            KEYCODE_MEDIA_FAST_FORWARD -> {
                if (context.focusedPill) PlayerInputResult.Super else PlayerInputResult.SeekForward
            }
            KEYCODE_BACK,
            KEYCODE_MEDIA_STOP -> PlayerInputResult.Finish
            KEYCODE_DPAD_DOWN -> {
                if (!context.hudVisible) PlayerInputResult.RevealHudOnSeekBar
                else if (!context.focusedPill) PlayerInputResult.FocusHudControls
                else PlayerInputResult.Consume
            }
            KEYCODE_DPAD_UP -> {
                if (!context.hudVisible) PlayerInputResult.RevealHudOnSeekBar
                else if (context.focusedPill) PlayerInputResult.FocusSeekBar
                else PlayerInputResult.Consume
            }
            KEYCODE_MENU -> PlayerInputResult.RevealHudOnSeekBar
            else -> PlayerInputResult.Super
        }
    }
}
