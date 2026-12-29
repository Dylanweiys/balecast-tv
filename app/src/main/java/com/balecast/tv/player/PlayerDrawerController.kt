package com.balecast.tv.player

import android.view.View
import androidx.recyclerview.widget.RecyclerView
import com.balecast.tv.BaleCastApp
import com.balecast.tv.server.SourceItem
import com.balecast.tv.server.StatusSnapshot

class PlayerDrawerController(
    private val episodeButton: View,
    private val sourceButton: View,
    private val episodeDrawer: View,
    private val sourceDrawer: View,
    private val episodeList: RecyclerView,
    private val sourceList: RecyclerView,
    private val hudProgress: View,
    private val episodeAdapter: EpisodeAdapter,
    private val sourceAdapter: SourceAdapter,
    private val hideError: () -> Unit,
    private val showHud: () -> Unit,
    private val hideHud: () -> Unit,
    private val pageUrl: () -> String
) {
    private var lastDrawerTrigger: View? = null

    fun sizeDrawers(heightPixels: Int) {
        episodeDrawer.layoutParams = episodeDrawer.layoutParams.apply {
            this.height = (heightPixels * 0.27f).toInt().coerceAtLeast(180)
        }
        sourceDrawer.layoutParams = sourceDrawer.layoutParams.apply {
            this.height = (heightPixels * 0.22f).toInt().coerceAtLeast(120)
        }
    }

    fun bindTriggers() {
        episodeButton.setOnClickListener {
            lastDrawerTrigger = episodeButton
            showEpisodeDrawer()
        }
        sourceButton.setOnClickListener {
            lastDrawerTrigger = sourceButton
            showSourceDrawer()
        }
    }

    fun showEpisodeDrawer() {
        val snapshot = BaleCastApp.instance.coordinator.status()
        if (snapshot.episodes.size <= 1) return
        lastDrawerTrigger = episodeButton
        hideError()
        episodeAdapter.submit(snapshot.episodes)
        episodeDrawer.visibility = View.VISIBLE
        sourceDrawer.visibility = View.GONE
        hideHud()
        val index = snapshot.currentEpisodeIndex.coerceAtLeast(0)
        episodeList.scrollToPosition(index)
        episodeList.post {
            episodeList.findViewHolderForAdapterPosition(index)?.itemView?.requestFocus()
                ?: episodeList.requestFocus()
        }
    }

    fun showSourceDrawer() {
        val snapshot = BaleCastApp.instance.coordinator.status()
        val sources = snapshot.sources.ifEmpty {
            listOf(
                SourceItem(
                    name = snapshot.sourceName,
                    url = pageUrl().ifBlank { snapshot.url },
                    quality = snapshot.resolution,
                    playable = true,
                    current = true
                )
            )
        }
        lastDrawerTrigger = sourceButton
        hideError()
        sourceAdapter.submit(sources)
        sourceDrawer.visibility = View.VISIBLE
        episodeDrawer.visibility = View.GONE
        hideHud()
        val sourceIndex = sourceAdapter.currentIndex()
        sourceList.scrollToPosition(sourceIndex)
        sourceList.post {
            sourceList.findViewHolderForAdapterPosition(sourceIndex)?.itemView?.requestFocus()
                ?: sourceList.requestFocus()
        }
    }

    fun hideDrawers() {
        episodeDrawer.visibility = View.GONE
        sourceDrawer.visibility = View.GONE
        showHud()
        restoreTriggerFocus()
    }

    fun hideDrawersWithoutFocus() {
        episodeDrawer.visibility = View.GONE
        sourceDrawer.visibility = View.GONE
    }

    fun drawerOpen(): Boolean {
        return episodeDrawer.visibility == View.VISIBLE || sourceDrawer.visibility == View.VISIBLE
    }

    fun refreshIfOpen() {
        if (episodeDrawer.visibility == View.VISIBLE) {
            episodeAdapter.notifyDataSetChanged()
        }
        if (sourceDrawer.visibility == View.VISIBLE) {
            sourceAdapter.notifyDataSetChanged()
        }
    }

    fun restoreTriggerFocus() {
        val trigger = lastDrawerTrigger
        if (trigger != null && trigger.visibility == View.VISIBLE) {
            trigger.post { trigger.requestFocus() }
        } else {
            hudProgress.post { hudProgress.requestFocus() }
        }
    }

    companion object {
        fun restoreTarget(triggerVisible: Boolean): String {
            return if (triggerVisible) "trigger" else "seekbar"
        }

        fun episodeButtonVisible(snapshot: StatusSnapshot): Boolean = snapshot.episodes.size > 1
    }
}
