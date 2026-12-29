package com.balecast.tv.player

import android.os.Handler
import android.view.View
import android.widget.SeekBar
import android.widget.TextView
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.balecast.tv.R
import com.balecast.tv.data.HistoryProgress
import com.balecast.tv.server.StatusSnapshot

class PlayerHudController(
    private val main: Handler,
    private val hud: View,
    private val hudTitle: TextView,
    private val hudProgress: SeekBar,
    private val hudTime: TextView,
    private val pauseBadge: View,
    private val bufferingSpinner: View,
    private val episodeButton: View,
    private val sourceButton: View,
    private val sourceButtonLabel: TextView,
    private val loadingOverlay: View,
    private val errorOverlay: View,
    private val playerToast: TextView,
    private val playerProvider: () -> ExoPlayer?,
    private val drawerOpen: () -> Boolean
) {
    private var lastHudTime: String = ""
    private var lastHudProgress = -1
    private var lastSourceLabel: String = ""
    private var lastTitleLabel: String = ""
    private var bufferingSpinnerArmed = false

    private val hideHud = Runnable {
        if (playerProvider()?.isPlaying == true && !drawerOpen() && errorOverlay.visibility != View.VISIBLE) {
            hud.visibility = View.GONE
        }
    }
    private val hideToastRunnable = Runnable { hideToast() }
    private val showBufferingSpinner = Runnable {
        val exo = playerProvider()
        val show = exo != null && PlayerPausePolicy.shouldShowBufferingSpinner(
            buffering = exo.playbackState == Player.STATE_BUFFERING,
            loading = loadingOverlay.visibility == View.VISIBLE,
            error = errorOverlay.visibility == View.VISIBLE,
            delayElapsed = true
        )
        bufferingSpinner.visibility = if (show) View.VISIBLE else View.GONE
        if (!show) bufferingSpinnerArmed = false
        if (show) pauseBadge.visibility = View.GONE
    }

    fun bindSeekBar() {
        hudProgress.isEnabled = true
        hudProgress.isFocusable = true
        hudProgress.setOnTouchListener { _, _ -> true }
    }

    fun updateHud() {
        val exo = playerProvider() ?: return
        val duration = exo.duration
        val position = exo.currentPosition.coerceAtLeast(0L)
        val progress = progressOf(position, duration)
        val time = timeLabel(position, duration)
        if (progress != lastHudProgress) {
            hudProgress.progress = progress
            lastHudProgress = progress
        }
        if (time != lastHudTime) {
            hudTime.text = time
            lastHudTime = time
        }
    }

    fun showHud() {
        hud.visibility = View.VISIBLE
        main.removeCallbacks(hideHud)
        if (playerProvider()?.isPlaying == true) {
            main.postDelayed(hideHud, 4000L)
        }
    }

    fun revealHudOnSeekBar() {
        showHud()
        hudProgress.requestFocus()
    }

    fun keepHudVisible() {
        hud.visibility = View.VISIBLE
        main.removeCallbacks(hideHud)
    }

    fun hideHudNow() {
        hud.visibility = View.GONE
    }

    fun hudVisible(): Boolean = hud.visibility == View.VISIBLE

    fun refreshQualityHud(snapshot: StatusSnapshot, context: android.content.Context) {
        val label = SourceLabels.currentPill(context, snapshot.sources, snapshot.sourceName, snapshot.resolution)
        if (label != lastSourceLabel) {
            sourceButtonLabel.text = label
            lastSourceLabel = label
        }
        sourceButton.visibility = View.VISIBLE
    }

    fun bindTitle(titleText: String, snapshot: StatusSnapshot, nowPlaying: String) {
        val episode = snapshot.episodes.firstOrNull { it.current }?.title.orEmpty()
        val base = titleText.ifBlank { snapshot.title }.ifBlank { nowPlaying }
        val label = if (episode.isNotBlank() && !base.contains(episode)) "$base · $episode" else base
        if (label != lastTitleLabel) {
            hudTitle.text = label
            lastTitleLabel = label
        }
    }

    fun focusHudControls() {
        showHud()
        if (episodeButton.visibility == View.VISIBLE) {
            episodeButton.requestFocus()
        } else {
            sourceButton.requestFocus()
        }
    }

    fun showToast(message: String) {
        playerToast.text = message
        playerToast.visibility = View.VISIBLE
        main.removeCallbacks(hideToastRunnable)
        main.postDelayed(hideToastRunnable, 2200L)
    }

    fun hideToast() {
        playerToast.visibility = View.GONE
    }

    fun updatePauseUi() {
        val exo = playerProvider()
        val paused = exo != null && PlayerPausePolicy.shouldShowPauseBadge(
            playWhenReady = exo.playWhenReady,
            buffering = exo.playbackState == Player.STATE_BUFFERING,
            loading = loadingOverlay.visibility == View.VISIBLE,
            error = errorOverlay.visibility == View.VISIBLE
        )
        pauseBadge.visibility = if (paused) View.VISIBLE else View.GONE
        if (paused) {
            hud.visibility = View.VISIBLE
            main.removeCallbacks(hideHud)
        }
        updateBufferingUi()
    }

    fun updateBufferingUi() {
        val exo = playerProvider()
        val arm = exo != null && PlayerPausePolicy.shouldArmBufferingSpinner(
            buffering = exo.playbackState == Player.STATE_BUFFERING,
            loading = loadingOverlay.visibility == View.VISIBLE,
            error = errorOverlay.visibility == View.VISIBLE
        )
        if (!arm) {
            hideBufferingSpinner()
            return
        }
        if (bufferingSpinner.visibility == View.VISIBLE) {
            pauseBadge.visibility = View.GONE
            return
        }
        if (!bufferingSpinnerArmed) {
            bufferingSpinnerArmed = true
            main.postDelayed(showBufferingSpinner, PlayerPausePolicy.BUFFERING_SPINNER_DELAY_MS)
        }
    }

    fun hideBufferingSpinner() {
        main.removeCallbacks(showBufferingSpinner)
        bufferingSpinnerArmed = false
        bufferingSpinner.visibility = View.GONE
    }

    fun hidePauseBadge() {
        pauseBadge.visibility = View.GONE
    }

    fun release() {
        main.removeCallbacks(hideHud)
        main.removeCallbacks(hideToastRunnable)
        hideBufferingSpinner()
    }

    companion object {
        fun progressOf(position: Long, duration: Long): Int {
            return if (duration > 0) ((position * 1000L) / duration).toInt().coerceIn(0, 1000) else 0
        }

        fun timeLabel(position: Long, duration: Long): String {
            return if (duration > 0) {
                "${HistoryProgress.formatTime(position)} / ${HistoryProgress.formatTime(duration)}"
            } else {
                HistoryProgress.formatTime(position)
            }
        }
    }
}
