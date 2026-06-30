package com.example.nightjournal.ui.stats

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.nightjournal.R
import com.example.nightjournal.data.ActivityButton

class ActivityButtonGridAdapter(
    private val onClick: (ActivityButton) -> Unit
) : ListAdapter<ActivityButton, ActivityButtonGridAdapter.VH>(DIFF) {

    private var selectedId: Long = -1L

    inner class VH(view: View) : RecyclerView.ViewHolder(view) {
        val tvEmoji: TextView  = view.findViewById(R.id.tv_grid_emoji)
        val tvLabel: TextView  = view.findViewById(R.id.tv_grid_label)
        val vBg: View          = view  // root LinearLayout IS the background surface
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_activity_button_grid, parent, false)
        return VH(view)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val btn = getItem(position)
        val isSelected = btn.id == selectedId

        val baseColor = runCatching { Color.parseColor(btn.color) }.getOrDefault(0xFF6366F1.toInt())
        val bgAlpha = if (isSelected) 220 else 60
        val bgColor = Color.argb(bgAlpha, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))

        holder.vBg.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = holder.itemView.context.resources.displayMetrics.density * 12
            setColor(bgColor)
            if (isSelected) setStroke(
                (2 * holder.itemView.context.resources.displayMetrics.density).toInt(),
                baseColor
            )
        }

        holder.tvEmoji.text = btn.emoji.ifBlank { "" }
        holder.tvEmoji.visibility = if (btn.emoji.isNotBlank()) View.VISIBLE else View.GONE
        holder.tvLabel.text = btn.label
        holder.tvLabel.setTextColor(if (isSelected) Color.WHITE else 0xFFC8C8E0.toInt())

        holder.itemView.setOnClickListener {
            val prev = selectedId
            selectedId = btn.id
            onClick(btn)
            val prevPos = currentList.indexOfFirst { it.id == prev }
            if (prevPos >= 0) notifyItemChanged(prevPos)
            notifyItemChanged(position)
        }
    }

    fun setSelected(id: Long) {
        val prev = selectedId
        selectedId = id
        val prevPos = currentList.indexOfFirst { it.id == prev }
        val newPos = currentList.indexOfFirst { it.id == id }
        if (prevPos >= 0) notifyItemChanged(prevPos)
        if (newPos >= 0) notifyItemChanged(newPos)
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<ActivityButton>() {
            override fun areItemsTheSame(a: ActivityButton, b: ActivityButton) = a.id == b.id
            override fun areContentsTheSame(a: ActivityButton, b: ActivityButton) = a == b
        }
    }
}
