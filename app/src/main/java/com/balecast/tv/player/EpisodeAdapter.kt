package com.balecast.tv.player

import android.view.LayoutInflater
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
        items.clear()
        items.addAll(next)
        notifyDataSetChanged()
    }

    fun currentIndex(): Int = items.indexOfFirst { it.current }.coerceAtLeast(0)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_episode, parent, false) as TextView
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        holder.label.text = item.title.ifBlank { (position + 1).toString().padStart(2, '0') }
        holder.label.isSelected = item.current
        holder.label.setOnClickListener { onSelect(item) }
        holder.label.setOnKeyListener { _, keyCode, event ->
            if (event.action == android.view.KeyEvent.ACTION_DOWN &&
                (keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER || keyCode == android.view.KeyEvent.KEYCODE_ENTER)
            ) {
                onSelect(item)
                true
            } else {
                false
            }
        }
    }

    override fun getItemCount(): Int = items.size

    class Holder(val label: TextView) : RecyclerView.ViewHolder(label)
}
