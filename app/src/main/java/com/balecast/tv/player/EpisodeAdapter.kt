package com.balecast.tv.player

import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.balecast.tv.R
import com.balecast.tv.server.EpisodeItem

class EpisodeAdapter(
    private val onSelect: (EpisodeItem) -> Unit
) : RecyclerView.Adapter<EpisodeAdapter.Holder>() {
    private val items = mutableListOf<EpisodeItem>()

    fun submit(next: List<EpisodeItem>) {
        if (items == next) return
        items.clear()
        items.addAll(next)
        notifyDataSetChanged()
    }

    fun currentIndex(): Int = items.indexOfFirst { it.current }.coerceAtLeast(0)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_episode, parent, false)
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        holder.label.text = item.title.ifBlank { (position + 1).toString() }
        holder.itemView.isSelected = item.current
        holder.playing.visibility = if (item.current) View.VISIBLE else View.GONE
        holder.label.setTextColor(
            holder.itemView.context.getColor(if (item.current) R.color.accent else R.color.text_primary)
        )
        holder.itemView.setOnClickListener { onSelect(item) }
        holder.itemView.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN &&
                (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER)
            ) {
                onSelect(item)
                true
            } else {
                false
            }
        }
    }

    override fun getItemCount(): Int = items.size

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val label: TextView = view.findViewById(R.id.episodeLabel)
        val playing: View = view.findViewById(R.id.episodePlaying)
    }
}
