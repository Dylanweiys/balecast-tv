package com.balecast.tv

import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.balecast.tv.data.ResumePolicy
import com.balecast.tv.server.HistoryItem
import java.util.Locale

class HistoryAdapter(
    private val onPlay: (HistoryItem) -> Unit,
    private val onDelete: (HistoryItem, Int) -> Unit,
    private val onMoveFocus: (fromPosition: Int, toDelete: Boolean, direction: Int) -> Boolean
) : RecyclerView.Adapter<HistoryAdapter.Holder>() {
    private val items = mutableListOf<HistoryItem>()

    fun submit(next: List<HistoryItem>) {
        items.clear()
        items.addAll(next)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_history, parent, false)
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        holder.title.text = item.title.ifBlank { com.balecast.tv.data.HistoryTitle.fromUrl(item.url) }
        holder.url.visibility = View.GONE
        val subtitle = formatSubtitle(item.episodeLabel, item.positionMs, item.durationMs)
        if (subtitle != null) {
            holder.progress.visibility = View.VISIBLE
            holder.progress.text = subtitle
        } else {
            holder.progress.visibility = View.GONE
        }
        holder.body.setOnClickListener { onPlay(item) }
        holder.delete.setOnClickListener {
            val index = holder.bindingAdapterPosition
            if (index != RecyclerView.NO_POSITION) onDelete(items[index], index)
        }
        holder.body.setOnKeyListener { _, keyCode, event ->
            handleRowKey(holder, keyCode, event, fromDelete = false)
        }
        holder.delete.setOnKeyListener { _, keyCode, event ->
            handleRowKey(holder, keyCode, event, fromDelete = true)
        }
    }

    private fun handleRowKey(holder: Holder, keyCode: Int, event: KeyEvent, fromDelete: Boolean): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false
        val index = holder.bindingAdapterPosition
        if (index == RecyclerView.NO_POSITION) return false
        val item = items[index]
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (fromDelete) onDelete(item, index) else onPlay(item)
                true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (!fromDelete) {
                    holder.delete.requestFocus()
                    true
                } else {
                    true
                }
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (fromDelete) {
                    holder.body.requestFocus()
                    true
                } else {
                    false
                }
            }
            KeyEvent.KEYCODE_DPAD_UP -> onMoveFocus(index, fromDelete, -1)
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (index + 1 >= itemCount) false else onMoveFocus(index, fromDelete, 1)
            }
            else -> false
        }
    }

    override fun getItemCount(): Int = items.size

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val body: View = view.findViewById(R.id.historyBody)
        val title: TextView = view.findViewById(R.id.historyTitle)
        val url: TextView = view.findViewById(R.id.historyUrl)
        val progress: TextView = view.findViewById(R.id.historyProgress)
        val delete: Button = view.findViewById(R.id.historyDelete)
    }

    companion object {
        fun formatProgress(positionMs: Long, durationMs: Long): String? {
            if (positionMs < ResumePolicy.MIN_STORE_MS) return null
            if (ResumePolicy.isFinished(positionMs, durationMs)) return null
            return if (durationMs > 0L) {
                "${formatTime(positionMs)} / ${formatTime(durationMs)}"
            } else {
                formatTime(positionMs)
            }
        }

        fun formatSubtitle(episodeLabel: String, positionMs: Long, durationMs: Long): String? {
            val progress = formatProgress(positionMs, durationMs)
            val label = episodeLabel.trim()
            return when {
                label.isNotBlank() && progress != null -> "看到 $label · $progress"
                label.isNotBlank() -> "看到 $label"
                progress != null -> "已看 $progress"
                else -> null
            }
        }

        fun formatTime(ms: Long): String {
            val total = (ms / 1000L).coerceAtLeast(0L)
            val h = total / 3600
            val m = (total % 3600) / 60
            val s = total % 60
            return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
            else String.format(Locale.US, "%02d:%02d", m, s)
        }
    }
}
