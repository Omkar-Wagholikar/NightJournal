package com.example.nightjournal.ui.profile

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.nightjournal.R
import com.example.nightjournal.data.ActivityButton

class ActivityButtonAdapter(
    private val onEdit: (ActivityButton) -> Unit,
    private val onDelete: (ActivityButton) -> Unit
) : ListAdapter<ActivityButton, ActivityButtonAdapter.VH>(DIFF) {

    inner class VH(view: View) : RecyclerView.ViewHolder(view) {
        val tvLabel: TextView   = view.findViewById(R.id.tv_button_label)
        val btnEdit: ImageButton  = view.findViewById(R.id.btn_edit_button)
        val btnDelete: ImageButton = view.findViewById(R.id.btn_delete_button)
        val vColorDot: View     = view.findViewById(R.id.v_color_dot)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_activity_button_profile, parent, false)
        return VH(view)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val btn = getItem(position)
        holder.tvLabel.text = btn.displayLabel()

        val dotColor = runCatching { Color.parseColor(btn.color) }.getOrDefault(0xFF6366F1.toInt())
        holder.vColorDot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(dotColor)
        }

        holder.btnEdit.setOnClickListener { onEdit(btn) }
        holder.btnDelete.setOnClickListener { onDelete(btn) }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<ActivityButton>() {
            override fun areItemsTheSame(a: ActivityButton, b: ActivityButton) = a.id == b.id
            override fun areContentsTheSame(a: ActivityButton, b: ActivityButton) = a == b
        }
    }
}
