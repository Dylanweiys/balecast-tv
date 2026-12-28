package com.balecast.tv

import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.balecast.tv.data.HistoryProgress
import com.balecast.tv.data.HistoryTitle
import com.balecast.tv.server.HistoryItem

class HistoryAdapter(
    private val finishedLabel: String,
    private val onPlay: (HistoryItem) -> Unit,
    private val onDelete: (HistoryItem, Int) -> Unit,
    private val onMoveFocus: (fromPosition: Int, toDelete: Boolean, direction: Int) -> Boolean
) : RecyclerView.Adapter<HistoryAdapter.Holder>() {
    private val items = mutableListOf<HistoryItem>()

    init {
        setHasStableIds(true)
    }

    fun submit(next: List<HistoryItem>) {
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = items.size
            override fun getNewListSize(): Int = next.size
            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                return items[oldItemPosition].seriesKey.ifBlank { items[oldItemPosition].url } ==
                    next[newItemPosition].seriesKey.ifBlank { next[newItemPosition].url }
            }
            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                return items[oldItemPosition] == next[newItemPosition]
            }
        })
        items.clear()
        items.addAll(next)
        diff.dispatchUpdatesTo(this)
    }

    override fun getItemId(position: Int): Long {
        val item = items[position]
        return (item.seriesKey.ifBlank { item.url }).hashCode().toLong()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_history, parent, false)
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        holder.title.text = item.title.ifBlank { HistoryTitle.fromUrl(item.url) }
        val subtitle = HistoryProgress.subtitle(
            item.episodeLabel,
            item.positionMs,
            item.durationMs,
            finishedLabel
        )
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
                if (!fromDelete) holder.delete.requestFocus()
                true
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
        val progress: TextView = view.findViewById(R.id.historyProgress)
        val delete: ImageButton = view.findViewById(R.id.historyDelete)
    }
}
