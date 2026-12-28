package com.balecast.tv.player

import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.balecast.tv.R
import com.balecast.tv.server.SourceItem

class SourceAdapter(
    private val onSelect: (SourceItem) -> Unit
) : RecyclerView.Adapter<SourceAdapter.Holder>() {
    private val items = mutableListOf<SourceItem>()

    fun submit(next: List<SourceItem>) {
        items.clear()
        items.addAll(next)
        notifyDataSetChanged()
    }

    fun currentIndex(): Int = items.indexOfFirst { it.current }.coerceAtLeast(0)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_source, parent, false) as TextView
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        val badge = when {
            !item.playable -> "不可用"
            item.width > 0 || item.height > 0 -> com.balecast.tv.extract.QualityInfo.labelOf(item.width, item.height)
                .ifBlank { item.quality.ifBlank { "可播放" } }
            item.quality.isNotBlank() -> item.quality
            else -> "可播放"
        }
        holder.label.text = "${item.name.ifBlank { "线路" }} · $badge"
        holder.label.isSelected = item.current
        holder.label.alpha = if (item.playable || item.current) 1f else 0.55f
        holder.label.setOnClickListener { if (item.playable || item.current) onSelect(item) }
        holder.label.setOnKeyListener { _, keyCode, event ->
            if (event.action == android.view.KeyEvent.ACTION_DOWN &&
                (keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER || keyCode == android.view.KeyEvent.KEYCODE_ENTER)
            ) {
                if (item.playable || item.current) onSelect(item)
                true
            } else {
                false
            }
        }
    }

    override fun getItemCount(): Int = items.size

    class Holder(val label: TextView) : RecyclerView.ViewHolder(label)
}
